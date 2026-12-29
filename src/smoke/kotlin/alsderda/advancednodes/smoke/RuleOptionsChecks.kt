package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.CraftMode
import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.card.TransferType
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.smoke.TestTanks.count
import alsderda.advancednodes.smoke.TestTanks.put
import damien.nodeworks.block.entity.ExportChestBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.StorageCard
import damien.nodeworks.card.TransferCard
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.script.RuleOptions
import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.NbtOps
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.material.Fluid
import net.minecraft.world.level.material.Fluids

/** Exceptions, conditions, ignored data and kept amounts in the rules of cards and chests, in a running network. */
internal object RuleOptionsChecks {
    private const val SWORD = "minecraft:iron_sword"
    private val KINDS = listOf("plain", "worn", "enchanted", "named")

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        saved(level)
        val net = LiveNetwork(server, level, origin)
        net.build()
        storageCard(net)
        plainCard(net)
        keepBesideExceptions(net)
        exportChest(net)
        advancedCard(net)
        slowSource(net)
        crafting(net)
        fluids(net)
        net.clear()
    }

    private fun swords(level: ServerLevel): List<ItemStack> {
        val sharpness = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS)
        return listOf(
            ItemStack(Items.IRON_SWORD),
            ItemStack(Items.IRON_SWORD).also { it.damageValue = 5 },
            ItemStack(Items.IRON_SWORD).also { it.enchant(sharpness, 1) },
            ItemStack(Items.IRON_SWORD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("Bob")) },
        )
    }

    private fun entry(rule: String, amount: Int = 1) = RuleOptions.split(rule).let { (options, rest) -> TransferSettings.Entry(rest, amount, options) }

    private fun saved(level: ServerLevel) {
        val settings = TransferSettings(TransferMode.STOCK, entries = listOf(
            entry("\$keep=64:minecraft:coal", 5), entry("\$not:\$only=damage,name:#minecraft:swords"),
            TransferSettings.Entry(ItemStackTemplate.fromNonEmptyStack(swords(level)[1]), 3, options = RuleOptions.split("\$ignore=damage:").first),
        )).sane()
        val ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess())
        TransferSettings.STREAM_CODEC.encode(buf, settings)
        check("the options of a rule survive saving and sending", TransferSettings.STREAM_CODEC.decode(buf) == settings &&
            TransferSettings.CODEC.parse(ops, TransferSettings.CODEC.encodeStart(ops, settings).getOrThrow()).getOrThrow() == settings) { settings }
    }

    private fun kindsIn(container: Container, level: ServerLevel): Set<String> = swords(level).withIndex()
        .filter { (_, sword) -> (0 until container.containerSize).any { ItemStack.isSameItemSameComponents(container.getItem(it), sword) } }
        .map { KINDS[it.index] }.toSet()

    private fun Container.fill(stacks: List<ItemStack>) = stacks.forEachIndexed { i, it -> setItem(i, it.copy()) }

    private fun card(net: LiveNetwork, stack: ItemStack) = net.node.setStack(Direction.UP, 0, stack)

    private fun reset(net: LiveNetwork) {
        card(net, ItemStack.EMPTY)
        storageRules(net)
        net.target.clearContent()
        net.storage.clearContent()
        net.run(2)
        net.recount()
    }

    private fun storageRules(net: LiveNetwork, vararg rules: String, deny: Boolean = false) =
        (net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity).setStack(Direction.UP, 0, FluidChecks.storageCard(*rules, deny = deny))

    private fun plain(mode: TransferCard.Companion.Mode, vararg rules: String) = ItemStack(ModItems.TRANSFER_CARD).also {
        TransferCard.setMode(it, mode)
        TransferCard.setTickInterval(it, 5)
        TransferCard.setFilterRules(it, rules.toList())
    }

    private fun advanced(mode: TransferMode, vararg entries: TransferSettings.Entry, craft: CraftMode = CraftMode.NEVER, types: Set<TransferType> = TransferSettings.DEFAULT_TYPES) =
        TransferChecks.card(TransferSettings(mode, craft, interval = 5, entries = entries.toList(), types = types))

    /** Rules, and the swords they let through. */
    private fun cases(level: ServerLevel): List<Pair<List<String>, Set<String>>> {
        val all = KINDS.toSet()
        return listOf(
            listOf(SWORD) to all,
            listOf("$SWORD[]") to setOf("plain"),
            listOf("$SWORD[damage=0]") to setOf("plain"),
            listOf("\$ignore=damage:$SWORD[]") to setOf("plain", "worn"),
            listOf("\$ignore=damage,enchantments,name:$SWORD[]") to all,
            listOf("\$ignore=damage:\$item:$SWORD[]") to setOf("plain", "worn"),
            listOf("\$only=enchantments:#minecraft:swords") to setOf("enchanted"),
            listOf("\$never=damage,name:#minecraft:swords") to setOf("plain", "enchanted"),
            listOf(SWORD, "\$not:\$only=damage:*") to all - "worn",
            listOf("#minecraft:swords", "\$not:$SWORD[]") to all - "plain",
            listOf("\$not:$SWORD") to emptySet(),
        )
    }

    private fun storageCard(net: LiveNetwork) {
        val level = net.level
        for ((rules, wanted) in cases(level) + (listOf("\$not:\$only=damage:*") to KINDS.toSet() - "worn")) {
            reset(net)
            storageRules(net, *rules.toTypedArray())
            net.target.fill(swords(level))
            card(net, advanced(TransferMode.EXTRACT))
            net.run(30)
            check("a Storage Card with $rules takes $wanted", kindsIn(net.storage, level) == wanted) { kindsIn(net.storage, level) }
        }
    }

    private fun plainCard(net: LiveNetwork) {
        val level = net.level
        for ((rules, wanted) in cases(level)) {
            reset(net)
            net.storage.fill(swords(level))
            net.recount()
            card(net, plain(TransferCard.Companion.Mode.EXPORT, *rules.toTypedArray()))
            net.run(60)
            check("a Transfer Card with $rules exports $wanted", kindsIn(net.target, level) == wanted) { kindsIn(net.target, level) }
        }
        reset(net)
        net.target.fill(swords(level))
        card(net, plain(TransferCard.Companion.Mode.IMPORT, "\$not:\$only=damage:*"))
        net.run(60)
        check("a Transfer Card that only leaves something out imports the rest", kindsIn(net.storage, level) == KINDS.toSet() - "worn") { kindsIn(net.storage, level) }

        for ((name, rules, wanted) in listOf(
            Triple("an item", listOf("\$keep=100:minecraft:coal"), 60 to 0),
            Triple("all a tag matches", listOf("\$keep=100:#minecraft:coals"), 100 to 0),
        )) {
            reset(net)
            net.storage.setItem(0, ItemStack(Items.COAL, 64))
            net.storage.setItem(1, ItemStack(Items.COAL, 64))
            net.storage.setItem(2, ItemStack(Items.COAL, 32))
            if (name != "an item") net.storage.setItem(3, ItemStack(Items.CHARCOAL, 40))
            net.recount()
            card(net, plain(TransferCard.Companion.Mode.EXPORT, *rules.toTypedArray()))
            net.run(120)
            val moved = net.target.count(Items.COAL) + net.target.count(Items.CHARCOAL)
            check("a Transfer Card keeps $name in storage", moved == wanted.first) { moved }
        }
        net.storage.setItem(10, ItemStack(Items.COAL, 10))
        check("and goes on when there is more", net.runUntil(100) { net.target.count(Items.COAL) + net.target.count(Items.CHARCOAL) == 110 }) { net.target.count(Items.COAL) }
    }

    private fun keepBesideExceptions(net: LiveNetwork) {
        for ((name, make) in listOf<Pair<String, () -> ItemStack>>(
            "a Transfer Card" to { plain(TransferCard.Companion.Mode.EXPORT, "\$keep=64:minecraft:*", "\$not:minecraft:dirt") },
            "an Advanced Transfer Card" to { advanced(TransferMode.INSERT, entry("\$keep=64:minecraft:*"), entry("\$not:minecraft:dirt")) },
        )) {
            reset(net)
            net.storage.setItem(0, ItemStack(Items.DIRT, 64))
            net.storage.setItem(1, ItemStack(Items.COAL, 64))
            net.storage.setItem(2, ItemStack(Items.COAL, 10))
            net.recount()
            card(net, make())
            net.run(100)
            check("$name doesn't count what is left out as kept", net.target.count(Items.COAL) == 10 && net.target.count(Items.DIRT) == 0) { net.target.count(Items.COAL) }
        }
    }

    private fun exportChest(net: LiveNetwork) {
        val level = net.level
        fun chest() = level.getBlockEntity(net.freePos) as ExportChestBlockEntity
        SmokeScenarios.place(level, net.freePos, ModBlocks.EXPORT_CHEST.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        for ((rules, wanted) in cases(level)) {
            reset(net)
            chest().filterRules = emptyList()
            chest().clearContent()
            net.storage.fill(swords(level))
            net.recount()
            chest().tickInterval = 5
            chest().filterRules = rules
            net.run(60)
            check("an Export Chest with $rules gets $wanted", kindsIn(chest(), level) == wanted) { kindsIn(chest(), level) }
        }
        reset(net)
        chest().filterRules = emptyList()
        chest().clearContent()
        net.storage.setItem(0, ItemStack(Items.COAL, 64))
        net.storage.setItem(1, ItemStack(Items.COAL, 36))
        net.recount()
        chest().filterRules = listOf("\$keep=70:minecraft:coal")
        net.run(100)
        check("an Export Chest keeps its amount in storage", chest().count(Items.COAL) == 30 && net.storage.count(Items.COAL) == 70) { "${chest().count(Items.COAL)} and ${net.storage.count(Items.COAL)}" }
        net.storage.setItem(5, ItemStack(Items.COAL, 20))
        check("and takes what comes on top", net.runUntil(120) { chest().count(Items.COAL) == 50 } && net.storage.count(Items.COAL) == 70) { chest().count(Items.COAL) }
        // Route the network over the chest so the face against it can hold a card instead of a pipe.
        SmokeScenarios.place(level, net.origin.above(), ModBlocks.NODE.defaultBlockState())
        SmokeScenarios.place(level, net.freePos.above(), ModBlocks.NODE.defaultBlockState())
        val above = level.getBlockEntity(net.freePos.above()) as NodeBlockEntity
        above.toggleForcedPipeBlock(Direction.DOWN)
        above.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        net.run(5)
        net.recount()
        val cards = NetworkDiscovery.discoverNetwork(level, net.origin).storageCards
        check("both storages are connected", cards.size == 2) { cards }
        net.storage.setItem(6, ItemStack(Items.COAL, 10))
        net.run(120)
        check("a Storage Card facing the Export Chest doesn't count its buffer as kept",
            chest().count(Items.COAL) == 60 && net.storage.count(Items.COAL) == 70) { chest().count(Items.COAL) }
        level.removeBlock(net.freePos.above(), false)
        level.removeBlock(net.origin.above(), false)
        level.removeBlock(net.freePos, false)
    }

    private fun slowSource(net: LiveNetwork) {
        reset(net)
        val below = net.nodePos.below()
        val slow = TestInventories.place(net.level, below, TestInventories.Inventory(slowMillis = 15, gives = false, slots = 1500))
        slow.put(0, Items.COAL, 1)
        net.node.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD).also { StorageCard.setPriority(it, 99) })
        NodeConnectionHelper.propagateNetworkId(net.level, net.origin)
        net.storage.setItem(0, ItemStack(Items.COAL, 64))
        net.recount()
        card(net, advanced(TransferMode.INSERT, TransferSettings.Entry(ItemStackTemplate(Items.COAL), 1, options = RuleOptions(keep = 60))))
        val moved = net.runUntil(100) { net.target.count(Items.COAL) == 5 }
        check("Keep reaches the next storage after a slow refusal", moved && slow.asked) { net.target.count(Items.COAL) }
        card(net, ItemStack.EMPTY)
        net.node.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        net.level.removeBlock(below, false)
    }

    private fun advancedCard(net: LiveNetwork) {
        val level = net.level
        for (mode in listOf(TransferMode.INSERT, TransferMode.STOCK)) for ((rules, wanted) in cases(level)) {
            reset(net)
            net.storage.fill(swords(level))
            net.recount()
            card(net, advanced(mode, *rules.map { entry(it, 10) }.toTypedArray()))
            net.run(60)
            check("an Advanced Transfer Card, $mode with $rules moves $wanted", kindsIn(net.target, level) == wanted) { kindsIn(net.target, level) }
        }
        for ((rules, wanted) in cases(level).dropLast(1) + (listOf("\$not:\$only=damage:*") to KINDS.toSet() - "worn")) {
            reset(net)
            net.target.fill(swords(level))
            card(net, advanced(TransferMode.EXTRACT, *rules.map { entry(it) }.toTypedArray()))
            net.run(40)
            check("an Advanced Transfer Card extracts $wanted with $rules", kindsIn(net.storage, level) == wanted) { kindsIn(net.storage, level) }
        }

        fun coal(mode: TransferMode, vararg entries: TransferSettings.Entry): Pair<Int, Int> {
            reset(net)
            net.storage.setItem(0, ItemStack(Items.COAL, 64))
            net.storage.setItem(1, ItemStack(Items.COAL, 36))
            net.storage.setItem(2, ItemStack(Items.CHARCOAL, 50))
            net.recount()
            card(net, advanced(mode, *entries))
            net.run(100)
            return net.target.count(Items.COAL) to net.target.count(Items.CHARCOAL)
        }
        for (mode in listOf(TransferMode.INSERT, TransferMode.STOCK)) {
            val one = coal(mode, entry("\$keep=70:minecraft:coal", 60))
            check("$mode keeps an item's amount in storage", one == 30 to 0) { one }
            val tag = coal(mode, entry("\$keep=120:#minecraft:coals", 150))
            check("$mode keeps what a tag matches together", tag.first + tag.second == 30) { tag }
            val both = coal(mode, entry("\$keep=90:minecraft:coal", 64), entry("#minecraft:coals", 64))
            check("$mode leaves an item to the rule that keeps it", both.first == 10 && both.second == 50) { both }
        }
    }

    private fun crafting(net: LiveNetwork) {
        fun planks(craft: CraftMode, stored: Int, keep: Int, amount: Int, tag: Boolean = false): Triple<Int, Int, Int> {
            card(net, ItemStack.EMPTY)
            // The CPU goes on with an order after its card is gone, and the next card would take it over.
            check("the CPU is done with the last craft", net.runUntil(4000) { NetworkDiscovery.discoverNetwork(net.level, net.nodePos).cpus.none { it.isBusy } })
            reset(net)
            net.storage.setItem(0, ItemStack(Items.OAK_LOG, 64))
            if (stored > 0) net.storage.setItem(1, ItemStack(Items.OAK_PLANKS, stored))
            net.recount()
            val planks = TransferSettings.Entry(ItemStackTemplate(Items.OAK_PLANKS), amount, options = RuleOptions(keep = if (tag) 0 else keep))
            if (tag) net.target.setItem(0, ItemStack(Items.BIRCH_PLANKS))
            val rules = if (tag) arrayOf(planks, entry("\$keep=$keep:#minecraft:planks", 1)) else arrayOf(planks)
            card(net, advanced(TransferMode.STOCK, *rules, craft = craft))
            net.runUntil(if (craft == CraftMode.NEVER) 200 else 4000) { net.target.count(Items.OAK_PLANKS) >= amount }
            net.run(200)
            return Triple(net.target.count(Items.OAK_PLANKS), net.storage.count(Items.OAK_PLANKS), net.storage.count(Items.OAK_LOG))
        }
        val missing = planks(CraftMode.MISSING, 20, 20, 8)
        check("Craft missing makes new ones and keeps what is stored", missing.first == 8 && missing.second >= 20 && missing.third >= 60) { missing }
        val always = planks(CraftMode.ALWAYS, 20, 20, 8)
        check("so does Always craft", always.first == 8 && always.second >= 20 && always.third >= 60) { always }
        for (craft in listOf(CraftMode.MISSING, CraftMode.ALWAYS)) {
            card(net, ItemStack.EMPTY)
            net.runUntil(4000) { NetworkDiscovery.discoverNetwork(net.level, net.nodePos).cpus.none { it.isBusy } }
            reset(net)
            net.storage.setItem(0, ItemStack(Items.OAK_LOG, 64))
            net.recount()
            fun planks(options: String) = TransferSettings.Entry(ItemStackTemplate(Items.OAK_PLANKS), 4, options = RuleOptions.split(options).first)
            card(net, advanced(TransferMode.STOCK, planks("\$only=name:"), planks("\$never=name:"), craft = craft))
            check("$craft works for a rule beside one that doesn't want what is made", net.runUntil(4000) { net.target.count(Items.OAK_PLANKS) == 4 }) { net.target.count(Items.OAK_PLANKS) }
        }
        for (mode in listOf(CraftMode.MISSING, CraftMode.ALWAYS)) {
            val result = planks(mode, 24, 20, 8, tag = true)
            val expected = if (mode == CraftMode.MISSING) Triple(8, 20, 63) else Triple(8, 24, 62)
            check("$mode crafts oak planks with a reserve on the plank tag", result == expected) { result }
        }
        val never = planks(CraftMode.NEVER, 20, 20, 8)
        check("and without crafting nothing moves", never == Triple(0, 20, 64)) { never }
    }

    private fun fluids(net: LiveNetwork) {
        val water: Fluid = Fluids.WATER
        val lava: Fluid = Fluids.LAVA
        reset(net)
        val stored = TestTanks.place(net.level, net.storagePos)
        val tank = TestTanks.place(net.level, net.targetPos)
        NodeConnectionHelper.propagateNetworkId(net.level, net.origin)
        fun start(stack: ItemStack): Pair<Int, Int> {
            card(net, ItemStack.EMPTY)
            for (i in 0 until 2) tank.put(i, Fluids.EMPTY, 0)
            stored.put(0, water, 5000)
            stored.put(1, lava, 5000)
            net.run(25)
            card(net, stack)
            net.run(100)
            return tank.count(water) to tank.count(lava)
        }
        val fluidOnly = setOf(TransferType.FLUID)
        for ((name, make) in listOf<Pair<String, (List<String>) -> ItemStack>>(
            "a Transfer Card" to { rules -> plain(TransferCard.Companion.Mode.EXPORT, *rules.toTypedArray()) },
            "Insert" to { rules -> advanced(TransferMode.INSERT, *rules.map { entry(it) }.toTypedArray(), types = fluidOnly) },
            "Stock" to { rules -> advanced(TransferMode.STOCK, *rules.map { entry(it, 9000) }.toTypedArray(), types = fluidOnly) },
        )) {
            val kept = start(make(listOf("\$keep=3000:\$fluid:minecraft:water")))
            check("$name keeps a fluid's amount in storage", kept == 2000 to 0) { kept }
            val but = start(make(listOf("\$fluid:*", "\$not:\$fluid:minecraft:lava")))
            check("$name leaves a fluid out", but.first > 0 && but.second == 0) { but }
            val plain = start(make(listOf("\$fluid:minecraft:water[]")))
            check("$name moves a fluid without data", plain.first > 0 && plain.second == 0) { plain }

            // The tank it fills is in storage as well, so what is in there is not what it may take.
            val second = net.origin.east().below()
            TestTanks.extend(net.level, net.targetPos, second)
            val firstNode = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
            firstNode.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
            card(net, ItemStack.EMPTY)
            for (i in 0 until 2) tank.put(i, Fluids.EMPTY, 0)
            tank.put(0, water, 4000)
            stored.put(0, water, 2500)
            net.run(25)
            card(net, make(listOf("\$keep=3000:\$fluid:minecraft:water")))
            net.run(60)
            check("$name doesn't count what it fills as kept", stored.count(water) == 2500 && tank.count(water) == 4000) { "${stored.count(water)} and ${tank.count(water)}" }
            firstNode.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
            net.level.removeBlock(second, false)
        }
        SmokeScenarios.place(net.level, net.storagePos, Blocks.BARREL.defaultBlockState())
        SmokeScenarios.place(net.level, net.targetPos, Blocks.BARREL.defaultBlockState())
        net.run(5)
    }
}
