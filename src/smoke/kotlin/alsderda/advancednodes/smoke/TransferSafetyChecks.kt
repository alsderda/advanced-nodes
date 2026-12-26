package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.registry.AnBlocks
import damien.nodeworks.block.entity.ExportChestBlockEntity
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import net.minecraft.world.Container
import damien.nodeworks.card.StorageCard
import damien.nodeworks.card.TransferCard
import damien.nodeworks.registry.ModItems
import damien.nodeworks.script.ServerPolicy
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.NbtOps
import net.minecraft.nbt.TagParser
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.transfer.item.ItemResource
import net.neoforged.neoforge.transfer.item.ItemStacksResourceHandler
import net.neoforged.neoforge.transfer.transaction.TransactionContext

/** Blocks with inventories no vanilla block has: ones that are slow to ask, or only give out whole stacks. */
internal object TestInventories {
    private val BLOCK: Block = Blocks.LODESTONE
    private val inventories = HashMap<BlockPos, Inventory>()

    class Inventory(private val slowMillis: Long = 0L, private val takes: Boolean = true, private val wholeStacks: Boolean = false, private val gives: Boolean = true, slots: Int = 3) : ItemStacksResourceHandler(slots) {
        /** Whether anything was asked for. */
        var asked = false

        private fun think() {
            val until = System.nanoTime() + slowMillis * 1_000_000L
            while (System.nanoTime() < until) Thread.onSpinWait()
        }

        override fun insert(index: Int, resource: ItemResource, amount: Int, transaction: TransactionContext): Int {
            think()
            return if (takes) super.insert(index, resource, amount, transaction) else 0
        }

        override fun extract(index: Int, resource: ItemResource, amount: Int, transaction: TransactionContext): Int {
            think()
            asked = true
            return if (!gives || (wholeStacks && amount < getAmountAsInt(index))) 0 else super.extract(index, resource, amount, transaction)
        }

        fun put(index: Int, item: Item, amount: Int) = set(index, ItemResource.of(item), amount)

        fun count(item: Item) = (0 until size()).sumOf { if (getResource(it).item === item) getAmountAsInt(it) else 0 }
    }

    fun place(level: ServerLevel, pos: BlockPos, inventory: Inventory): Inventory {
        inventories[pos.immutable()] = inventory
        SmokeScenarios.place(level, pos, BLOCK.defaultBlockState())
        return inventory
    }

    fun register(event: RegisterCapabilitiesEvent) = event.registerBlock(Capabilities.Item.BLOCK, { _, pos, _, _, _ -> inventories[pos] }, BLOCK)
}

/** What both Transfer Cards must never do, whatever the blocks around them and the rules on them are like. */
internal object TransferSafetyChecks {
    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build(cpu = false)
        for ((kind, make) in listOf(" plain" to ::plain, "n advanced" to ::advanced)) {
            everyCardGetsATurn(net, kind, make)
            wholeStacks(net, kind, make)
            endlessPattern(net, kind, make)
        }
        besideExportChest(net)
        unknownItem(level)
        net.clear()
    }

    private fun plain(mode: TransferMode, interval: Int, rule: String) = ItemStack(ModItems.TRANSFER_CARD).also {
        TransferCard.setMode(it, if (mode == TransferMode.EXTRACT) TransferCard.Companion.Mode.IMPORT else TransferCard.Companion.Mode.EXPORT)
        TransferCard.setTickInterval(it, interval)
        TransferCard.setFilterRules(it, listOf(rule))
    }

    private fun advanced(mode: TransferMode, interval: Int, rule: String) =
        TransferChecks.card(TransferSettings(mode, interval = interval, entries = listOf(TransferSettings.Entry(rule, 1))))

    private fun reset(net: LiveNetwork) {
        for (side in Direction.entries) net.node.setStack(side, 0, ItemStack.EMPTY)
        net.target.clearContent()
        net.storage.clearContent()
        net.run(2)
    }

    /** Some blocks take all the time the network's cards have in a tick. */
    private fun everyCardGetsATurn(net: LiveNetwork, kind: String, make: (TransferMode, Int, String) -> ItemStack) {
        val slow = listOf(Direction.DOWN, Direction.NORTH)
        for (side in slow) TestInventories.place(net.level, net.nodePos.relative(side), TestInventories.Inventory(slowMillis = 4L, takes = false))
        for (interval in listOf(20, 1)) {
            reset(net)
            net.storage.setItem(0, ItemStack(Items.COAL, 1))
            net.storage.setItem(1, ItemStack(Items.COBBLESTONE, 64))
            // The sides are gone through in this order: down, up, north.
            for (side in slow) net.node.setStack(side, 0, make(TransferMode.INSERT, interval, "minecraft:coal"))
            net.node.setStack(Direction.UP, 0, make(TransferMode.INSERT, interval, "minecraft:cobblestone"))
            check("a$kind card gets its turn beside slow ones that run every $interval ticks", net.runUntil(100) { net.target.count(Items.COBBLESTONE) == 64 }) { net.target.count(Items.COBBLESTONE) }
        }
        reset(net)
        for (side in slow) net.level.removeBlock(net.nodePos.relative(side), false)
    }

    /** An Export Chest moves in the same time. */
    private fun besideExportChest(net: LiveNetwork) {
        reset(net)
        val level = net.level
        val slow = TestInventories.place(level, net.storagePos, TestInventories.Inventory(slowMillis = 3L))
        SmokeScenarios.place(level, net.freePos, ModBlocks.EXPORT_CHEST.defaultBlockState())
        // Placed anew, so that its card runs after the chest.
        level.removeBlock(net.nodePos, false)
        SmokeScenarios.place(level, net.nodePos, AnBlocks.ADVANCED_NODE.defaultBlockState())
        SmokeScenarios.place(level, net.nodePos.below(), Blocks.BARREL.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val chest = level.getBlockEntity(net.freePos) as ExportChestBlockEntity
        chest.tickInterval = 1
        chest.filterRules = listOf("minecraft:coal")
        net.node.setStack(Direction.UP, 0, plain(TransferMode.INSERT, 1, "minecraft:cobblestone"))
        net.node.setStack(Direction.DOWN, 0, advanced(TransferMode.INSERT, 1, "minecraft:dirt"))
        val below = level.getBlockEntity(net.nodePos.below()) as Container
        var fromChest = 0
        var toPlain = 0
        var toAdvanced = 0
        repeat(150) {
            slow.put(0, Items.COAL, 64)
            slow.put(1, Items.COBBLESTONE, 64)
            slow.put(2, Items.DIRT, 64)
            net.run(1)
            if (!chest.isEmpty) fromChest++
            if (!net.target.isEmpty) toPlain++
            if (!below.isEmpty) toAdvanced++
            chest.clearContent()
            net.target.clearContent()
            below.clearContent()
        }
        check("Export Chests and both Transfer Cards take turns", minOf(fromChest, toPlain, toAdvanced) >= 20) { "$fromChest, $toPlain, $toAdvanced" }
        SmokeScenarios.place(level, net.storagePos, Blocks.BARREL.defaultBlockState())
        reset(net)
        level.removeBlock(net.freePos, false)
        level.removeBlock(net.nodePos.below(), false)
    }

    private fun wholeStacks(net: LiveNetwork, kind: String, make: (TransferMode, Int, String) -> ItemStack) {
        val below = net.nodePos.below()
        // Into a block that gives what it got back, and into one that keeps it.
        reset(net)
        for (gives in listOf(true, false)) for (outOfStorage in listOf(true, false)) {
            val from = TestInventories.Inventory(wholeStacks = true)
            val to = TestInventories.Inventory(gives = gives)
            TestInventories.place(net.level, if (outOfStorage) net.storagePos else below, from)
            TestInventories.place(net.level, if (outOfStorage) below else net.storagePos, to)
            from.put(0, Items.COAL, 64)
            to.put(0, Items.COAL, 40)
            to.put(1, Items.DIRT, 64)
            to.put(2, Items.DIRT, 64)
            val way = "${if (outOfStorage) "out of" else "into"} storage" + if (gives) "" else ", into a block that keeps it"
            net.node.setStack(Direction.DOWN, 0, make(if (outOfStorage) TransferMode.INSERT else TransferMode.EXTRACT, 1, "minecraft:coal"))
            net.run(30)
            check("a$kind card doesn't multiply what is only given out whole, $way", from.asked && from.count(Items.COAL) + to.count(Items.COAL) == 104) { "${from.asked}, ${from.count(Items.COAL)} + ${to.count(Items.COAL)}" }
            from.put(1, Items.COAL, 24)
            check("a$kind card still moves a stack that fits, $way", net.runUntil(100) { to.count(Items.COAL) == 64 } && from.count(Items.COAL) == 64) { "${from.count(Items.COAL)} + ${to.count(Items.COAL)}" }
            net.node.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
            net.level.removeBlock(below, false)
            SmokeScenarios.place(net.level, net.storagePos, Blocks.BARREL.defaultBlockState())
        }
        reset(net)
    }

    /** One that tries the letters of an id in more ways than there is time for. */
    private fun endlessPattern(net: LiveNetwork, kind: String, make: (TransferMode, Int, String) -> ItemStack) {
        reset(net)
        val pattern = "/${".*".repeat(10)}!/"
        net.storage.setItem(0, ItemStack(Items.SMOOTH_SANDSTONE, 64))
        fun took(ticks: Int): Long = System.nanoTime().let { since -> net.run(ticks); (System.nanoTime() - since) / 1_000_000L }
        val usual = took(10)
        net.node.setStack(Direction.UP, 0, make(TransferMode.INSERT, 1, pattern))
        val slow = took(10)
        check("a pattern on a$kind card can't stop the server", slow < usual + 1000L) { "$slow ms instead of $usual" }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)

        // On the Storage Card it is asked about all that comes in.
        net.target.setItem(0, ItemStack(Items.SMOOTH_SANDSTONE, 64))
        val storageNode = net.level.getBlockEntity(net.origin.east()) as damien.nodeworks.block.entity.NodeBlockEntity
        val before = storageNode.getStack(Direction.UP, 0)
        storageNode.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD).also {
            StorageCard.setFilterMode(it, StorageCard.Companion.FilterMode.ALLOW)
            // Another one, as what a pattern matches is only looked at once.
            StorageCard.setFilterRules(it, listOf(pattern.replace("!", if (kind == " plain") "?!!" else "!?!")))
        })
        net.node.setStack(Direction.UP, 0, make(TransferMode.EXTRACT, 1, "minecraft:smooth_sandstone"))
        val into = took(10)
        check("nor can one on the Storage Card a$kind card moves into", into < usual + 1000L) { "$into ms instead of $usual" }
        storageNode.setStack(Direction.UP, 0, before)
        reset(net)
    }

    /** The mod a rule's item is from can be removed. */
    private fun unknownItem(level: ServerLevel) {
        val ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        val settings = TransferSettings(TransferMode.EXTRACT, interval = 7, entries = listOf(TransferSettings.Entry(ItemStackTemplate(Items.COAL), 1), TransferSettings.Entry("#minecraft:logs", 1)))
        val saved = ItemStack.CODEC.encodeStart(ops, TransferChecks.card(settings)).getOrThrow().toString()
        val card = ItemStack.CODEC.parse(ops, TagParser.parseCompoundFully(saved.replace("minecraft:coal", "gone:coal"))).resultOrPartial().orElse(ItemStack.EMPTY)
        check("a card keeps working by its other rules when an item is gone", card.item === AnItems.ADVANCED_TRANSFER_CARD &&
            TransferSettings.of(card).let { it.interval == 7 && it.mode == TransferMode.EXTRACT && it.entries.any { e -> e.rule == "#minecraft:logs" } }) { "$card ${TransferSettings.of(card)}" }
        val alone = ItemStack.CODEC.encodeStart(ops, TransferChecks.card(settings.copy(entries = settings.entries.take(1)))).getOrThrow().toString()
        val left = ItemStack.CODEC.parse(ops, TagParser.parseCompoundFully(alone.replace("minecraft:coal", "gone:coal"))).resultOrPartial().orElse(ItemStack.EMPTY)
        check("it never takes everything because the item of its only rule is gone", left.item === AnItems.ADVANCED_TRANSFER_CARD &&
            TransferSettings.of(left).entries.size == 1) { "$left ${TransferSettings.of(left)}" }
        // The item can still be there, and only its data be from the mod.
        val rules = TransferSettings.of(left).entries.map { it.rule } + "minecraft:coal[?]"
        check("what is left of such a rule matches nothing", rules.none { rule ->
            val matches = TransferSettings.Entry(rule, 1).matcher(level.registryAccess())
            BuiltInRegistries.ITEM.any { matches(ItemStack(it)) }
        }) { rules }
    }
}
