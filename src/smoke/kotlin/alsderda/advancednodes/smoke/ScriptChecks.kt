package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.CraftingCardSettings
import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.smoke.LiveNetwork.Companion.PLANKS
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.InstructionStorageBlockEntity
import damien.nodeworks.block.entity.NetworkControllerBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.block.entity.TerminalBlockEntity
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.card.StorageCard
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.TerminalOpenData
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.BufferKey
import damien.nodeworks.script.BufferSource
import damien.nodeworks.script.CardHandle
import damien.nodeworks.script.CraftTreeBuilder
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.ItemsHandle
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkRateLimits
import damien.nodeworks.script.ProcessingJob
import damien.nodeworks.script.RecipeIngredient
import damien.nodeworks.script.ResumeScheduler
import damien.nodeworks.script.ScriptEngine
import damien.nodeworks.script.ServerPolicy
import damien.nodeworks.script.api.LuaApiRegistry
import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.Holder
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.alchemy.Potion
import net.minecraft.world.item.alchemy.PotionContents
import net.minecraft.world.item.alchemy.Potions
import net.minecraft.world.item.component.Fireworks
import net.minecraft.world.item.component.ItemContainerContents
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import java.util.UUID
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.transfer.energy.SimpleEnergyHandler
import net.neoforged.neoforge.transfer.transaction.TransactionContext
import net.neoforged.neoforge.transfer.item.ItemStacksResourceHandler
import net.neoforged.neoforge.transfer.item.ItemResource
import net.neoforged.neoforge.items.IItemHandler
import damien.nodeworks.script.NetworkStorageHelper
import damien.nodeworks.platform.NeoForgeItemStorageHandle

/** Scripts moving items in a running network. */
internal object ScriptChecks {
    private const val STRENGTH = """minecraft:potion[minecraft:potion_contents={potion:"minecraft:strength"}]"""

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build()
        store(net, ItemStack(ModItems.STORAGE_CARD))
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("box")) })
        variants(net)
        refusedInsert(net)
        outOfPlenty(net)
        roomForInsert(net)
        craftedIntoCard(net)
        craftedOntoItsStack(net)
        withinStorage(net)
        fullTargets(net)
        roomBehindTwoCards(net)
        shapeless(net)
        spread(net)
        longTimeout(net)
        busyMachine(net)
        labels(net)
        plainLua(net)
        twoSides(net)
        energyBySide(net)
        oldCraft(net)
        pullInTime(net)
        net.clear()
    }

    private fun store(net: LiveNetwork, card: ItemStack) {
        card.set(DataComponents.CUSTOM_NAME, Component.literal("store"))
        (net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity).setStack(Direction.UP, 0, card)
    }

    /** What the script prints. */
    internal fun script(net: LiveNetwork, text: String): List<String> {
        // Independent cases run in one server tick and would share its limits.
        NetworkRateLimits.clearAll()
        val out = ArrayList<String>()
        val engine = ScriptEngine(net.level, net.nodePos, net.nodePos) { message, _ -> out += message }
        val before = ServerPolicy.current
        // A pause of the machine during one insert would have the next one refused.
        ServerPolicy.update(before.copy(maxItemMoveMsPerTickPerNetwork = 10_000))
        try {
            engine.start(mapOf("main" to text))
        } finally { ServerPolicy.update(before) }
        engine.stop()
        return out
    }

    private fun potion(kind: net.minecraft.core.Holder<net.minecraft.world.item.alchemy.Potion>) = PotionContents.createItemStack(Items.POTION, kind)
    private fun Container.holds(kind: net.minecraft.core.Holder<net.minecraft.world.item.alchemy.Potion>) =
        (0 until containerSize).sumOf { i -> getItem(i).takeIf { ItemStack.isSameItemSameComponents(it, potion(kind)) }?.count ?: 0 }

    private fun variants(net: LiveNetwork) {
        fun state(out: List<String>) = "healing ${net.target.holds(Potions.HEALING)} and ${net.storage.holds(Potions.HEALING)}, strength ${net.target.holds(Potions.STRENGTH)} and ${net.storage.holds(Potions.STRENGTH)}, printed $out"
        fun insert(call: String): List<String> {
            net.storage.clearContent()
            net.target.clearContent()
            for ((i, kind) in listOf(Potions.HEALING, Potions.STRENGTH, Potions.HEALING).withIndex()) net.target.setItem(i, potion(kind))
            return script(net, "local h = network:get('box'):find('$STRENGTH')\nprint($call)")
        }
        for (call in listOf("network:insert(h)", "network:tryInsert(h)", "network:get('store'):insert(h)", "network:get('store'):tryInsert(h)")) {
            val out = insert(call)
            check("$call moves the potion it was given", net.storage.holds(Potions.STRENGTH) == 1 && net.storage.holds(Potions.HEALING) == 0 && net.target.holds(Potions.HEALING) == 2) { state(out) }
        }
        val told = insert("#network:get('box'):findEach('$STRENGTH') .. ' of ' .. network:get('box'):count('$STRENGTH') .. ' of ' .. network:get('box'):count('minecraft:potion')")
        check("a card lists and counts only the potion asked for", told.last() == "\"1 of 1 of 3\"") { told }
        store(net, ItemStack(ModItems.STORAGE_CARD).also { StorageCard.setNbtFilter(it, StorageCard.Companion.NbtFilter.NO_DATA) })
        for (call in listOf("network:insert(h)", "network:get('store'):insert(h)", "network:get('store'):tryInsert(h)")) {
            val out = insert(call)
            check("$call keeps it out of a card for items without data", net.storage.isEmpty && net.target.holds(Potions.STRENGTH) == 1) { state(out) }
        }
        store(net, ItemStack(ModItems.STORAGE_CARD))
    }

    /** Holds as much FE as the number of the side it is seen from. */
    private val BATTERY = Blocks.SEA_LANTERN

    fun register(event: RegisterCapabilitiesEvent) =
        event.registerBlock(Capabilities.Energy.BLOCK, { _, _, _, _, side -> SimpleEnergyHandler(1000, 0, 0, side?.ordinal ?: 0) }, BATTERY)

    private fun energyBySide(net: LiveNetwork) {
        val level = net.level
        val beside = net.storagePos.west()
        level.removeBlock(net.storagePos, false)
        SmokeScenarios.place(level, net.storagePos, BATTERY.defaultBlockState())
        SmokeScenarios.place(level, beside, ModBlocks.NODE.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        fun card(name: String) = ItemStack(ModItems.OBSERVER_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal(name)) }
        val below = level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        below.setStack(Direction.UP, 1, card("below"))
        (level.getBlockEntity(beside) as NodeBlockEntity).setStack(Direction.EAST, 0, card("beside"))
        net.run(2)
        val out = script(net, "print(network:get('below'):energy().stored .. ' ' .. network:get('beside'):energy().stored)")
        check("two Observer Cards on one block each read their own side", out.last() == "\"${Direction.DOWN.ordinal} ${Direction.WEST.ordinal}\"") { out }
        below.setStack(Direction.UP, 1, ItemStack.EMPTY)
        for (pos in listOf(beside, net.storagePos)) level.removeBlock(pos, false)
        SmokeScenarios.place(level, net.storagePos, Blocks.BARREL.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        net.run(2)
    }

    /** A furnace with a Storage Card on its top, which shows what it smelts, and one on its side, which shows its fuel. */
    private fun twoSides(net: LiveNetwork) {
        val level = net.level
        val stores = level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        val card = stores.getStack(Direction.UP, 0).copy()
        stores.setStack(Direction.UP, 0, ItemStack.EMPTY)
        val furnace = net.origin.east().below()
        val beside = net.origin.east().south()
        SmokeScenarios.place(level, furnace, Blocks.FURNACE.defaultBlockState())
        for (pos in listOf(beside, beside.below())) SmokeScenarios.place(level, pos, ModBlocks.NODE.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        stores.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        (level.getBlockEntity(beside.below()) as NodeBlockEntity).setStack(Direction.NORTH, 0, ItemStack(ModItems.STORAGE_CARD))
        val inside = level.getBlockEntity(furnace) as Container
        inside.setItem(0, ItemStack(Items.STICK, 3))
        inside.setItem(1, ItemStack(Items.COAL, 8))
        net.run(2)
        val out = script(net, "print(network:count('minecraft:coal') .. ' ' .. network:find('minecraft:coal').count .. ' ' .. network:count('minecraft:stick') .. ' ' .. network:count('\$item:*'))")
        check("items count that only the second card of a furnace shows", out.last() == "\"8 8 3 11\"") { out }
        val all = script(net, "local h = network:find('\$item:*')\nprint(h.count, network:get('box'):insert(h))")
        check("what a script finds on two sides of a furnace moves as a whole", net.target.count(Items.STICK) == 3 && all.last().endsWith("true")) { "${net.target.count(Items.STICK)} moved, printed $all" }
        net.target.clearContent()
        inside.clearContent()

        inside.setItem(0, ItemStack(Items.STICK, 3))
        inside.setItem(1, ItemStack(Items.OAK_LOG, 8))
        net.recount()
        val network = NetworkDiscovery.discoverNetwork(level, net.nodePos)
        val cache = NetworkInventoryCache.getOrCreate(level, net.nodePos)
        fun counted(id: String) = cache.count(id) to cache.channelCount(DyeColor.WHITE, id)
        check("a terminal shows what both sides of a furnace show, once", counted("minecraft:oak_log") == 8L to 8L && counted("minecraft:stick") == 3L to 3L) {
            "logs ${counted("minecraft:oak_log")}, sticks ${counted("minecraft:stick")}"
        }
        val sticks = ItemStack(Items.STICK).componentsPatch
        for ((source, from) in mapOf("storage" to CraftTreeBuilder.StockSource.Storage, "what was seen" to CraftTreeBuilder.StockSource.WhereSeen(cache))) {
            val tree = CraftTreeBuilder.buildCraftTree("minecraft:oak_planks", 32, level, network, stock = from)
            check("a craft planned from $source finds its items on the second side of a furnace", tree.children.map { it.itemId to it.source } == listOf("minecraft:oak_log" to "storage")) { tree }
        }
        for ((item, n) in listOf(Items.OAK_LOG to 5, Items.STICK to 2)) {
            val id = BuiltInRegistries.ITEM.getKey(item).toString()
            val taken = NetworkStorageHelper.extractVariantAcrossNetwork(level, network, id, sticks, n.toLong()).sumOf { it.count }
            check("$n $id come out of whichever side shows them", taken == n) { taken }
        }
        check("what was taken is no longer counted", counted("minecraft:oak_log") == 3L to 3L && counted("minecraft:stick") == 1L to 1L) {
            "logs ${counted("minecraft:oak_log")}, sticks ${counted("minecraft:stick")}"
        }
        net.run(2)
        inside.setItem(0, ItemStack.EMPTY)
        inside.setItem(1, ItemStack(Items.COAL, 2))
        net.recount()
        check("nor what is gone from either side", counted("minecraft:oak_log") == 0L to 0L && counted("minecraft:stick") == 0L to 0L && counted("minecraft:coal") == 2L to 2L) { counted("minecraft:coal") }
        stores.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        net.recount()
        check("the side that is left still counts", counted("minecraft:coal") == 2L to 2L) { counted("minecraft:coal") }
        inside.clearContent()
        for (pos in listOf(beside.below(), beside, furnace)) level.removeBlock(pos, false)
        stores.setStack(Direction.DOWN, 0, ItemStack.EMPTY)

        val tank = TestTanks.place(level, net.targetPos)
        with(TestTanks) {
            tank.put(0, Fluids.WATER, 1000)
            tank.put(1, Fluids.LAVA, 700)
        }
        val fluid = script(net, "print(network:get('box'):find('\$fluid:*').count)")
        check("a card finds one fluid with its own amount", fluid.last() == "\"1000\"") { fluid }
        SmokeScenarios.place(level, net.targetPos, Blocks.BARREL.defaultBlockState())
        stores.setStack(Direction.UP, 0, card)
        net.run(2)
    }

    /** Such a craft can't be started any more, only what ends it is run. */
    private fun oldCraft(net: LiveNetwork) {
        val cpu = net.level.getBlockEntity(net.origin.east(4)) as CraftingCoreBlockEntity
        val end = CraftingCoreBlockEntity::class.java.getDeclaredMethod("flushBufferAndRelease", ServerLevel::class.java).apply { isAccessible = true }
        val named = ItemStack(Items.SHULKER_BOX).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("full")) }
        fun dropped() = net.level.getEntitiesOfClass(ItemEntity::class.java, AABB(cpu.blockPos).inflate(3.0))
        for (room in listOf(true, false)) {
            net.storage.clearContent()
            if (!room) for (i in 0 until net.storage.containerSize) net.storage.setItem(i, ItemStack(Items.STONE, 64))
            cpu.clearBuffer()
            cpu.addToBuffer(named.copy(), 1)
            end.invoke(cpu, net.level)
            val kept = if (room) listOf(net.storage.getItem(0)) else dropped().map { it.item }
            check("an old craft's items keep their data ${if (room) "in storage" else "when storage is full"}", cpu.bufferUsed == 0L && kept.any { ItemStack.isSameItemSameComponents(it, named) }) { "$kept" }
            dropped().forEach { it.discard() }
        }
        net.storage.clearContent()
    }

    /** An Export Chest whose time is up, in front of many slots with a little in each. */
    private fun pullInTime(net: LiveNetwork) {
        net.storage.clearContent()
        for (i in 0 until net.storage.containerSize) net.storage.setItem(i, ItemStack(Items.COBBLESTONE))
        val network = NetworkDiscovery.discoverNetwork(net.level, net.origin)
        val pulled = damien.nodeworks.platform.MoveDeadline.within(0L) {
            damien.nodeworks.script.NetworkTransfer.pull(net.level, network, null, listOf("*"), ChannelFilter.All, 576L, spill = {}, room = { 64 }, sink = { it.count })
        }
        check("a pull ends when its time is up", pulled in 1L..2L) { pulled }
        net.storage.clearContent()
    }

    /** Text and loops that need no knowledge of the network. */
    private fun plainLua(net: LiveNetwork) {
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.STRING, 5))
        net.storage.setItem(1, potion(Potions.HEALING))
        net.storage.setItem(2, potion(Potions.STRENGTH))
        val found = script(net, "print(network:find('minecraft:string').count, 'Status: OK')")
        check("a script finds string", found.any { "5" in it && "Status: OK" in it }) { found }
        val words = script(net, "for word in ('a b'):gmatch('%a+') do print(word) end\nfor _, c in next, network:channels() do print('channel ' .. c) end\nfor k, v in { x = 1 } do print(k, v) end")
        check("a script loops over an iterator and a table", words.any { "\"a\"" in it } && words.any { "\"b\"" in it } && words.any { "\"x\"" in it } && words.any { "channel white" in it }) { words }
        for (pool in listOf("network", "network:channel('white')")) {
            val variant = script(net, "print($pool:find('$STRENGTH').count)")
            check("$pool finds a potion behind another one", variant.last() == "\"1\"") { variant }
        }
        net.storage.clearContent()
    }

    /** Each of two items would fit, but not both. */
    private fun refusedInsert(net: LiveNetwork) {
        net.storage.clearContent()
        net.target.clearContent()
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 10))
        for (i in 1 until net.storage.containerSize - 1) net.storage.setItem(i, ItemStack(Items.STONE, 64))
        net.target.setItem(0, ItemStack(Items.DIRT, 64))
        net.target.setItem(1, ItemStack(Items.COBBLESTONE, 64))
        val out = script(net, "print(network:insert(network:get('box'):find('*')))")
        check("a refused insert puts back what it moved and nothing else", "false" in out && net.storage.count(Items.COBBLESTONE) == 10 && net.storage.count(Items.DIRT) == 0 &&
            net.target.count(Items.COBBLESTONE) == 64 && net.target.count(Items.DIRT) == 64) {
            "${net.storage.count(Items.COBBLESTONE)} cobblestone and ${net.storage.count(Items.DIRT)} dirt stored, ${net.target.count(Items.COBBLESTONE)} and ${net.target.count(Items.DIRT)} left, printed $out"
        }
        net.storage.clearContent()
        net.target.clearContent()

        // What a furnace made can be taken out of it, not put back.
        SmokeScenarios.place(net.level, net.storagePos, Blocks.FURNACE.defaultBlockState())
        net.storage.setItem(2, ItemStack(Items.IRON_INGOT, 20))
        for ((room, fits) in listOf(5 to false, 20 to true)) {
            net.target.setItem(0, ItemStack(Items.IRON_INGOT, 64 - room))
            val text = script(net, "print(network:get('box'):slots(1):insert(network:find('minecraft:iron_ingot')))")
            check("20 ingots from a furnace into a slot with room for $room", "$fits" in text && net.storage.count(Items.IRON_INGOT) == (if (fits) 0 else 20) &&
                net.target.count(Items.IRON_INGOT) == (if (fits) 64 else 64 - room)) { "${net.storage.count(Items.IRON_INGOT)} in the furnace, ${net.target.count(Items.IRON_INGOT)} in the slot, printed $text" }
        }
        SmokeScenarios.place(net.level, net.storagePos, Blocks.BARREL.defaultBlockState())
        net.target.clearContent()

        // From below it also shows its fuel, which it doesn't give out.
        SmokeScenarios.place(net.level, net.targetPos, Blocks.FURNACE.defaultBlockState())
        net.target.setItem(1, ItemStack(Items.COAL, 64))
        net.target.setItem(2, ItemStack(Items.COAL, 8))
        for (to in listOf("network", "network:get('store')")) for ((asked, fits) in listOf(16 to false, 8 to true)) {
            val text = script(net, "print($to:insert(network:get('box'):find('minecraft:coal'), $asked))")
            check("$asked coal from a furnace that gives out 8, to $to", "$fits" in text && net.storage.count(Items.COAL) == (if (fits) 8 else 0) &&
                net.target.getItem(1).count == 64 && net.target.getItem(2).count == (if (fits) 0 else 8)) { "${net.storage.count(Items.COAL)} stored, ${net.target.getItem(1)} and ${net.target.getItem(2)} in the furnace, printed $text" }
            if (fits) {
                net.storage.clearContent()
                net.target.setItem(2, ItemStack(Items.COAL, 8))
            }
        }
        SmokeScenarios.place(net.level, net.targetPos, Blocks.BARREL.defaultBlockState())
        net.target.clearContent()
    }

    /** One item out of a storage with a great many, which gives out a stack at a time. */
    private fun outOfPlenty(net: LiveNetwork) {
        var asked = 0
        val plenty = object : ItemStacksResourceHandler(1) {
            override fun getCapacity(index: Int, resource: ItemResource) = 1_000_000
            override fun extract(index: Int, resource: ItemResource, amount: Int, transaction: TransactionContext): Int {
                asked++
                return super.extract(index, resource, minOf(64, amount), transaction)
            }
        }
        plenty.set(0, ItemResource.of(Items.STICK), 1_000_000)
        val moved = NetworkStorageHelper.tryInsertItemsAcrossNetwork(net.level, NetworkDiscovery.discoverNetwork(net.level, net.origin), NeoForgeItemStorageHandle(IItemHandler.of(plenty), plenty), "minecraft:stick", 1L)
        check("an insert of one item doesn't ask for all there are", moved && asked < 10) { "$moved, asked $asked times" }
        net.storage.clearContent()
    }

    /** What counts as room for an insert that moves all or nothing. */
    private fun roomForInsert(net: LiveNetwork) {
        fun rockets(count: Int) = ItemStack(Items.FIREWORK_ROCKET, count).also { it.set(DataComponents.FIREWORKS, Fireworks(2, emptyList())) }
        val rest = net.storage.containerSize - 1
        net.storage.setItem(0, rockets(10))
        for (i in 1..rest) net.storage.setItem(i, ItemStack(Items.STONE, 64))
        net.target.setItem(0, rockets(5))
        var out = script(net, "print(network:insert(network:get('box'):find('minecraft:firework_rocket')))")
        check("items with data go onto their own stack in a full storage", "true" in out && net.storage.getItem(0).count == 15 && net.target.isEmpty) { "${net.storage.getItem(0)}, printed $out" }

        net.storage.clearContent()
        net.target.clearContent()
        store(net, FluidChecks.storageCard("minecraft:cobblestone"))
        net.target.setItem(0, ItemStack(Items.DIRT, 8))
        out = script(net, "print(network:insert(network:get('box'):find('minecraft:dirt')))")
        check("a card that keeps an item out has no room for it", "false" in out && out.any { "only 0 of 8 fit" in it } && net.target.count(Items.DIRT) == 8) { out }
        net.target.clearContent()

        val stored = TestTanks.place(net.level, net.storagePos)
        val source = TestTanks.place(net.level, net.targetPos)
        val node = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        store(net, ItemStack(ModItems.STORAGE_CARD))
        node.setStack(Direction.UP, 1, ItemStack(ModItems.STORAGE_CARD))
        with(TestTanks) {
            stored.put(0, Fluids.LAVA, TestTanks.CAPACITY)
            for ((room, fits) in listOf(500 to false, 1000 to true)) {
                stored.put(1, Fluids.WATER, TestTanks.CAPACITY - room)
                source.put(0, Fluids.WATER, 1000)
                out = script(net, "print(network:insert(network:get('box'):find('\$fluid:minecraft:water')))")
                check("1000 mB into a tank behind two cards with room for $room", "$fits" in out && source.count(Fluids.WATER) == (if (fits) 0 else 1000) &&
                    stored.count(Fluids.WATER) == TestTanks.CAPACITY - (if (fits) 0 else room)) { "${stored.count(Fluids.WATER)} stored, ${source.count(Fluids.WATER)} left, printed $out" }
            }
        }
        node.setStack(Direction.UP, 1, ItemStack.EMPTY)
        SmokeScenarios.place(net.level, net.storagePos, Blocks.BARREL.defaultBlockState())
        SmokeScenarios.place(net.level, net.targetPos, Blocks.BARREL.defaultBlockState())
        net.run(2)
    }

    /** What a script does with the items of a craft it handles. */
    private fun craftedIntoCard(net: LiveNetwork) {
        val level = net.level
        val cpu = level.getBlockEntity(net.origin.east(4)) as CraftingCoreBlockEntity
        fun insert(items: ItemsHandle, how: String): String {
            NetworkRateLimits.clearAll()
            val card = NetworkDiscovery.discoverNetwork(level, net.origin).storageCards.single()
            return CardHandle.create(card, level).method(how, ItemsHandle.toLuaTable(items)).tojstring()
        }
        val lava = FluidRules.resource(Fluids.LAVA)
        for ((rule, fits) in listOf("minecraft:cobblestone" to false, "minecraft:oak_planks" to true)) for (how in listOf("insert", "tryInsert")) {
            store(net, FluidChecks.storageCard(rule))
            net.storage.clearContent()
            cpu.clearBuffer()
            cpu.addToBuffer(ItemStack(PLANKS), 4)
            val out = insert(ItemsHandle("minecraft:oak_planks", "Oak Planks", 4, 64, false, "minecraft:oak_planks", { null }, level, BufferSource.ofItemId(cpu, "minecraft:oak_planks", 4)), how)
            check("$how of a craft's items into a card for $rule", net.storage.count(PLANKS) == (if (fits) 4 else 0) && cpu.bufferUsed == (if (fits) 0L else 4L)) { "$out, ${net.storage.count(PLANKS)}, ${cpu.bufferUsed}" }
        }
        val tank = TestTanks.place(level, net.storagePos)
        with(TestTanks) {
            for ((rule, fits) in listOf("\$fluid:minecraft:water" to false, "\$fluid:minecraft:lava" to true)) for (how in listOf("insert", "tryInsert")) {
                store(net, FluidChecks.storageCard(rule))
                tank.empty()
                cpu.clearBuffer()
                cpu.addToBuffer(lava.key, 1000)
                val out = insert(ItemsHandle.fromBuffer(lava, 1000, cpu, level), how)
                check("$how of a craft's lava into a card for $rule", tank.count(Fluids.LAVA) == (if (fits) 1000 else 0) && (cpu.bufferUsed == 0L) == fits) { "$out, ${tank.count(Fluids.LAVA)}, ${cpu.bufferUsed}" }
            }
        }
        cpu.clearBuffer()
        SmokeScenarios.place(level, net.storagePos, Blocks.BARREL.defaultBlockState())
        store(net, ItemStack(ModItems.STORAGE_CARD))
    }

    /** In a storage where only the stack of the same item with the same data has room left. */
    private fun craftedOntoItsStack(net: LiveNetwork) {
        val cpu = net.level.getBlockEntity(net.origin.east(4)) as CraftingCoreBlockEntity
        fun rockets(count: Int) = ItemStack(Items.FIREWORK_ROCKET, count).also { it.set(DataComponents.FIREWORKS, Fireworks(2, emptyList())) }
        net.storage.clearContent()
        net.storage.setItem(0, rockets(10))
        for (i in 1 until net.storage.containerSize) net.storage.setItem(i, ItemStack(Items.STONE, 64))
        cpu.clearBuffer()
        cpu.addToBuffer(rockets(1), 5)
        val card = NetworkDiscovery.discoverNetwork(net.level, net.origin).storageCards.single()
        val items = ItemsHandle("minecraft:firework_rocket", "Rocket", 5, 64, true, "minecraft:firework_rocket", { null }, net.level, BufferSource(cpu, BufferKey.of(rockets(1)), 5))
        NetworkRateLimits.clearAll()
        val out = CardHandle.create(card, net.level).method("insert", ItemsHandle.toLuaTable(items)).tojstring()
        check("a craft's items with data go onto their own stack in a full storage", net.storage.getItem(0).count == 15 && cpu.bufferUsed == 0L) { "$out, ${net.storage.getItem(0)}, ${cpu.bufferUsed} left" }
        cpu.clearBuffer()
        net.storage.clearContent()
    }

    /** Stockers and importers between parts of network storage, the target being the first to take from. */
    private fun withinStorage(net: LiveNetwork) {
        val box = net.node.getStack(Direction.UP, 0).copy()
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD).also {
            it.set(DataComponents.CUSTOM_NAME, Component.literal("fuel"))
            StorageCard.setPriority(it, 5)
            CardChannel.set(it, DyeColor.RED)
        })
        fun run(text: String, stored: Int, target: Int, done: () -> Boolean) {
            net.storage.clearContent()
            net.target.clearContent()
            if (stored > 0) net.storage.setItem(0, ItemStack(Items.COBBLESTONE, stored))
            if (target > 0) net.target.setItem(0, ItemStack(Items.COBBLESTONE, target))
            net.recount()
            val out = ArrayList<String>()
            val engine = ScriptEngine(net.level, net.nodePos, net.nodePos) { message, _ -> out += message }
            engine.start(mapOf("main" to text))
            repeat(60) { engine.tick(PlatformServices.modState.tickCount); net.run(1) }
            engine.stop()
            check(text, done()) { "${net.storage.count(Items.COBBLESTONE)} in storage, ${net.target.count(Items.COBBLESTONE)} in the target, printed $out" }
        }
        for (to in listOf("'fuel'", "network:channel('red')")) {
            run("stocker:from(network):to($to):keep(40):every(5):start()", 64, 30) { net.target.count(Items.COBBLESTONE) == 40 && net.storage.count(Items.COBBLESTONE) == 54 }
        }
        run("importer:from(network:channel('red')):to(network):every(5):start()", 0, 50) { net.target.isEmpty && net.storage.count(Items.COBBLESTONE) == 50 }
        run("importer:from(network):to(network:channel('red')):every(5):start()", 20, 50) { net.storage.isEmpty && net.target.count(Items.COBBLESTONE) == 70 }
        net.node.setStack(Direction.UP, 0, box)
        net.target.clearContent()
        net.run(2)
    }

    /** Stockers that craft for a target, or a network, with no room left. */
    private fun fullTargets(net: LiveNetwork) {
        val before = net.node.getStack(Direction.UP, 0).copy()
        val cpu = net.level.getBlockEntity(net.origin.east(4)) as CraftingCoreBlockEntity
        val planks = "minecraft:oak_planks"
        fun run(text: String, checks: (settle: (() -> Boolean) -> Unit, state: () -> String) -> Unit) {
            val out = ArrayList<String>()
            val engine = ScriptEngine(net.level, net.nodePos, net.nodePos) { message, _ -> out += message }
            net.recount()
            engine.start(mapOf("main" to text))
            checks({ done ->
                net.runUntil(5000) { engine.tick(PlatformServices.modState.tickCount); done() && cpu.scheduler.isIdle }
                // Long enough to start another craft, which then ends as well.
                repeat(60) { engine.tick(PlatformServices.modState.tickCount); net.run(1) }
                net.runUntil(3000) { cpu.scheduler.isIdle }
                repeat(60) { engine.tick(PlatformServices.modState.tickCount); net.run(1) }
            }) {
                fun of(box: Container) = "${box.count(Items.OAK_LOG)} logs and ${box.count(Items.OAK_PLANKS)} planks"
                "$text: ${of(net.storage)} in storage, ${of(net.target)} in the target, ${cpu.getBufferCount(planks)} planks in the CPU, printed $out"
            }
            engine.stop()
            net.runUntil(3000) { cpu.scheduler.isIdle }
        }
        fun fill(box: Container, item: Item) = repeat(box.containerSize) { box.setItem(it, ItemStack(item, 64)) }
        val io = ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("box")) }
        val red = ItemStack(ModItems.STORAGE_CARD).also { CardChannel.set(it, DyeColor.RED); StorageCard.setPriority(it, -5) }
        for ((card, to) in listOf(io to "'box'", red to "network:channel('red')")) for (how in listOf("ensure", "craft")) {
            net.node.setStack(Direction.UP, 0, card.copy())
            net.storage.clearContent()
            net.storage.setItem(0, ItemStack(Items.OAK_LOG, 64))
            fill(net.target, Items.STICK)
            net.run(2)
            run("stocker:$how('$planks'):to($to):keep(8):every(5):start()") { settle, state ->
                settle { net.storage.count(Items.OAK_PLANKS) >= 8 }
                check("a stocker crafts no more than once for a full target", net.storage.count(Items.OAK_LOG) == 62 && net.storage.count(Items.OAK_PLANKS) == 8) { state() }
                net.target.setItem(0, ItemStack.EMPTY)
                settle { net.target.count(Items.OAK_PLANKS) >= 8 }
                check("and fills it from that when there is room", net.storage.count(Items.OAK_LOG) == 62 && net.target.count(Items.OAK_PLANKS) == 8) { state() }
                net.target.removeItem(0, 4)
                settle { net.target.count(Items.OAK_PLANKS) >= 8 }
                check("then crafts again for what is used", net.storage.count(Items.OAK_LOG) == 61 && net.target.count(Items.OAK_PLANKS) == 8) { state() }
            }
        }
        // The target's card keeps planks out.
        net.node.setStack(Direction.UP, 0, FluidChecks.storageCard("minecraft:cobblestone").also { it.set(DataComponents.CUSTOM_NAME, Component.literal("box")) })
        net.target.clearContent()
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.OAK_LOG, 64))
        net.run(2)
        run("stocker:ensure('$planks'):to('box'):keep(8):every(5):start()") { settle, state ->
            settle { false }
            check("a stocker crafts no more than once for a target that keeps the item out", net.storage.count(Items.OAK_LOG) == 62 && net.storage.count(Items.OAK_PLANKS) == 8) { state() }
        }
        // One free slot in network storage, for a craft that needs three.
        net.node.setStack(Direction.UP, 0, io.copy())
        fill(net.storage, Items.STICK)
        for (slot in 0..2) net.storage.setItem(slot, ItemStack(Items.OAK_LOG, 64))
        net.storage.setItem(3, ItemStack.EMPTY)
        net.run(2)
        run("stocker:ensure('$planks'):to('box'):keep(160):every(5):start()") { settle, state ->
            settle { net.target.count(Items.OAK_PLANKS) >= 160 }
            check("after a craft that was too big, a stocker makes what fits at a time", net.target.count(Items.OAK_PLANKS) == 160 && net.storage.count(Items.OAK_LOG) == 192 - 64) { state() }
        }
        // After a batch without room, there is room for two but logs for only one.
        net.node.setStack(Direction.UP, 0, before)
        fill(net.storage, Items.STICK)
        net.storage.setItem(0, ItemStack(Items.OAK_LOG, 64))
        net.target.clearContent()
        net.run(2)
        run("stocker:ensure('$planks'):to(network):keep(240):batch(64):every(5):start()") { settle, state ->
            settle { false }
            net.storage.setItem(0, ItemStack(Items.OAK_LOG, 20))
            for (slot in 1..2) net.storage.setItem(slot, ItemStack.EMPTY)
            settle { net.storage.count(Items.OAK_PLANKS) >= 64 }
            check("a stocker still crafts batch by batch after one didn't fit", net.storage.count(Items.OAK_PLANKS) == 64 && net.storage.count(Items.OAK_LOG) == 4) { state() }
        }
        // Room for one batch, and logs for more.
        fill(net.storage, Items.STICK)
        net.storage.setItem(0, ItemStack(Items.OAK_LOG, 64))
        net.run(2)
        run("stocker:ensure('$planks'):to(network):keep(240):batch(64):every(5):start()") { settle, state ->
            settle { false }
            net.storage.setItem(1, ItemStack.EMPTY)
            settle { false }
            check("and only the batches there is room for", net.storage.count(Items.OAK_PLANKS) == 64 && net.storage.count(Items.OAK_LOG) == 32) { state() }
        }
        net.node.setStack(Direction.UP, 0, io.copy())
        // Nine at once don't add up to a slot.
        val sets = net.level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity
        sets.setItem(1, ItemStack(ModItems.INSTRUCTION_SET).also { InstructionSet.setRecipe(it, listOf("minecraft:iron_ingot") + List(8) { "" }, "minecraft:iron_nugget", outputCount = 9) })
        fill(net.storage, Items.STICK)
        net.storage.setItem(0, ItemStack(Items.IRON_INGOT, 64))
        net.storage.setItem(1, ItemStack.EMPTY)
        net.target.clearContent()
        net.run(25)
        run("stocker:ensure('minecraft:iron_nugget'):to('box'):keep(128):every(5):start()") { settle, state ->
            settle { net.target.count(Items.IRON_NUGGET) >= 128 }
            check("a stocker makes whole batches that fit", net.target.count(Items.IRON_NUGGET) == 128 && net.storage.count(Items.IRON_INGOT) == 64 - 15 - 7 - 1) { "${net.target.count(Items.IRON_NUGGET)} nuggets, ${net.storage.count(Items.IRON_INGOT)} ingots left, ${state()}" }
        }
        // Rockets that fly further carry data, which the script doesn't ask for.
        sets.setItem(1, ItemStack(ModItems.INSTRUCTION_SET).also {
            InstructionSet.setRecipe(it, listOf("minecraft:paper", "minecraft:gunpowder", "minecraft:gunpowder") + List(6) { "" }, "minecraft:firework_rocket", outputCount = 3)
        })
        fun rockets(box: Container) = "${box.count(Items.FIREWORK_ROCKET)} rockets and ${box.count(Items.PAPER)} paper"
        val dataOnly = ItemStack(ModItems.STORAGE_CARD).also { StorageCard.setNbtFilter(it, StorageCard.Companion.NbtFilter.HAS_DATA) }
        fun ingredients() {
            net.storage.setItem(0, ItemStack(Items.PAPER, 64))
            net.storage.setItem(1, ItemStack(Items.GUNPOWDER, 64))
        }
        net.node.setStack(Direction.UP, 0, dataOnly.copy().also { it.set(DataComponents.CUSTOM_NAME, Component.literal("box")); StorageCard.setPriority(it, -5) })
        net.storage.clearContent()
        ingredients()
        fill(net.target, Items.STICK)
        net.run(25)
        run("stocker:ensure('minecraft:firework_rocket'):to('box'):keep(3):every(5):start()") { settle, state ->
            settle { false }
            check("a full target counts what the recipe really makes", net.storage.count(Items.FIREWORK_ROCKET) == 3 && net.storage.count(Items.PAPER) == 63) { "${rockets(net.storage)}, ${state()}" }
        }
        net.node.setStack(Direction.UP, 0, before)
        val storesNode = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        val storeCard = storesNode.getStack(Direction.UP, 0).copy()
        storesNode.setStack(Direction.UP, 0, dataOnly)
        net.target.clearContent()
        fill(net.storage, Items.STICK)
        ingredients()
        net.run(25)
        run("stocker:ensure('minecraft:firework_rocket'):to(network):keep(3):every(5):start()") { settle, state ->
            settle { false }
            net.storage.setItem(5, ItemStack.EMPTY)
            settle { net.storage.count(Items.FIREWORK_ROCKET) >= 3 }
            check("and so does the wait for room", net.storage.count(Items.FIREWORK_ROCKET) == 3 && net.storage.count(Items.PAPER) == 62) { "${rockets(net.storage)}, ${state()}" }
        }
        storesNode.setStack(Direction.UP, 0, storeCard)
        net.node.setStack(Direction.UP, 0, io.copy())
        sets.setItem(1, ItemStack.EMPTY)
        // Room for one plank, and a craft makes four.
        fill(net.storage, Items.STICK)
        net.storage.setItem(0, ItemStack(Items.OAK_LOG, 64))
        net.storage.setItem(1, ItemStack(Items.OAK_PLANKS, 63))
        net.target.clearContent()
        net.run(25)
        run("stocker:ensure('$planks'):to(network):keep(64):every(5):start()") { settle, state ->
            settle { net.storage.count(Items.OAK_PLANKS) == 64 }
            repeat(2) {
                net.storage.removeItem(1, 1)
                settle { false }
            }
            check("and waits for room for one", net.storage.count(Items.OAK_LOG) == 63 && net.storage.count(Items.OAK_PLANKS) == 62) { state() }
        }
        // The target only takes planks without a name, and network storage has named ones.
        val plainOnly = ItemStack(ModItems.STORAGE_CARD).also {
            it.set(DataComponents.CUSTOM_NAME, Component.literal("box"))
            StorageCard.setNbtFilter(it, StorageCard.Companion.NbtFilter.NO_DATA)
            StorageCard.setPriority(it, -5)
        }
        net.node.setStack(Direction.UP, 0, plainOnly)
        net.target.clearContent()
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.OAK_LOG, 64))
        net.storage.setItem(1, ItemStack(Items.OAK_PLANKS, 8).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("named")) })
        net.run(2)
        run("stocker:ensure('$planks'):to('box'):keep(8):every(5):start()") { settle, state ->
            settle { net.target.count(Items.OAK_PLANKS) >= 8 }
            check("items the target's card keeps out don't stop a stocker from crafting", net.target.count(Items.OAK_PLANKS) == 8) { state() }
        }
        // The bottom of a furnace shows its fuel but doesn't give it out.
        net.node.setStack(Direction.UP, 0, io.copy())
        net.target.clearContent()
        val stores = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        val otherPos = net.origin.east().below()
        SmokeScenarios.place(net.level, otherPos, Blocks.BARREL.defaultBlockState())
        SmokeScenarios.place(net.level, net.storagePos, Blocks.FURNACE.defaultBlockState())
        stores.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        (net.level.getBlockEntity(otherPos) as Container).setItem(0, ItemStack(Items.OAK_LOG, 64))
        net.storage.setItem(1, ItemStack(Items.OAK_PLANKS, 16))
        net.run(25)
        run("stocker:ensure('$planks'):to('box'):keep(8):every(5):start()") { settle, state ->
            settle { net.target.count(Items.OAK_PLANKS) >= 8 }
            check("nor do items their block doesn't give out", net.target.count(Items.OAK_PLANKS) == 8 && net.storage.getItem(1).count == 16) { state() }
        }
        stores.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        net.level.removeBlock(otherPos, false)
        SmokeScenarios.place(net.level, net.storagePos, Blocks.BARREL.defaultBlockState())

        net.node.setStack(Direction.UP, 0, before)
        net.target.clearContent()
        repeat(net.storage.containerSize) { net.storage.setItem(it, ItemStack(Items.OAK_LOG)) }
        net.run(25)
        run("stocker:ensure('$planks'):to(network):keep(8):every(5):start()") { settle, state ->
            settle { net.storage.count(Items.OAK_PLANKS) >= 8 }
            check("a stocker crafts when only its ingredients fill the network", net.storage.count(Items.OAK_PLANKS) == 8) { state() }
        }
        fill(net.storage, Items.OAK_LOG)
        net.run(2)
        val logs = net.storage.count(Items.OAK_LOG)
        run("stocker:ensure('$planks'):to(network):keep(8):every(5):start()") { settle, state ->
            settle { false }
            check("one craft that finds no room is the last", logs - net.storage.count(Items.OAK_LOG) == 2) { state() }
            net.storage.setItem(0, ItemStack.EMPTY)
            settle { net.storage.count(Items.OAK_PLANKS) >= 8 }
            check("until there is some", net.storage.count(Items.OAK_PLANKS) == 8 && logs - net.storage.count(Items.OAK_LOG) == 64 + 2) { state() }
        }
        net.storage.clearContent()
    }

    /** Two cards on one block, the first of which keeps the item out. */
    private fun roomBehindTwoCards(net: LiveNetwork) {
        val node = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        node.setStack(Direction.UP, 0, FluidChecks.storageCard("minecraft:dirt").also { StorageCard.setPriority(it, 5) })
        node.setStack(Direction.UP, 1, ItemStack(ModItems.STORAGE_CARD))
        val cpu = net.level.getBlockEntity(net.origin.east(4)) as CraftingCoreBlockEntity
        val api = ProcessingStorageBlockEntity.ProcessingApiInfo("smoke", emptyList(), emptyList(), 0)
        val job = ProcessingJob(api, cpu, net.level, ResumeScheduler.scheduler, CraftingHelper.PendingHandlerJob())
        // Internal to Nodeworks, so its name is mangled.
        val room = ProcessingJob::class.java.declaredMethods.single { it.name.startsWith("roomInStorage") && it.parameterTypes[0] == ItemStack::class.java }
            .invoke(job, ItemStack(Items.COBBLESTONE), 32L)
        check("a block has room for an item one of its two cards takes", room == 32L) { room }
        node.setStack(Direction.UP, 1, ItemStack.EMPTY)
        store(net, ItemStack(ModItems.STORAGE_CARD))
    }

    /** `network:shapeless` with items that hold something, leave something over or find no room. */
    private fun shapeless(net: LiveNetwork) {
        val full = ItemStack(Items.SHULKER_BOX).also {
            it.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(listOf(ItemStack(Items.DIAMOND, 7))))
        }
        fun run(what: String, stored: List<ItemStack>, args: String, done: () -> Boolean) {
            net.storage.clearContent()
            stored.forEachIndexed { slot, stack -> net.storage.setItem(slot, stack.copy()) }
            net.recount()
            val out = ArrayList<String>()
            val engine = ScriptEngine(net.level, net.nodePos, net.nodePos) { message, _ -> out += message }
            engine.start(mapOf("main" to "print(network:shapeless($args))"))
            engine.stop()
            val left = (0 until net.storage.containerSize).map(net.storage::getItem).filter { !it.isEmpty && it.item != Items.BEDROCK }
            check("network:shapeless $what", done()) { "$left in storage, printed $out" }
        }
        val dye = "'minecraft:shulker_box', 1, 'minecraft:red_dye', 1"
        run("keeps what is in a shulker box it dyes", listOf(full, ItemStack(Items.RED_DYE)), dye) {
            val box = (0 until net.storage.containerSize).map(net.storage::getItem).singleOrNull { !it.isEmpty }
            box?.item == Items.RED_SHULKER_BOX && box.get(DataComponents.CONTAINER) == full.get(DataComponents.CONTAINER)
        }
        run("takes the empty shulker box first", listOf(full, ItemStack(Items.RED_DYE), ItemStack(Items.SHULKER_BOX)), dye) {
            net.storage.getItem(0).get(DataComponents.CONTAINER) == full.get(DataComponents.CONTAINER) && net.storage.count(Items.RED_SHULKER_BOX) == 1
        }
        run("keeps the bottles", listOf(ItemStack(Items.HONEY_BOTTLE, 4)), "'minecraft:honey_bottle', 4") {
            net.storage.count(Items.HONEY_BLOCK) == 1 && net.storage.count(Items.GLASS_BOTTLE) == 4
        }
        val planks = "'#minecraft:planks', 4"
        run("takes the items of a tag there are enough of", listOf(ItemStack(Items.OAK_PLANKS, 3), ItemStack(Items.BIRCH_PLANKS, 6)), planks) {
            net.storage.count(Items.CRAFTING_TABLE) == 1 && net.storage.count(Items.OAK_PLANKS) == 3 && net.storage.count(Items.BIRCH_PLANKS) == 2
        }
        run("mixes the items of a tag if it has to", listOf(ItemStack(Items.OAK_PLANKS, 3), ItemStack(Items.BIRCH_PLANKS, 2)), planks) {
            net.storage.count(Items.CRAFTING_TABLE) == 1 && net.storage.count(Items.OAK_PLANKS) + net.storage.count(Items.BIRCH_PLANKS) == 1
        }
        run("puts a tag where it was asked for", listOf(ItemStack(Items.COAL), ItemStack(Items.STICK)), "'#minecraft:coals', 1, 'minecraft:stick', 1") {
            net.storage.count(Items.TORCH) == 4
        }
        run("does nothing with too few of a tag", listOf(ItemStack(Items.OAK_PLANKS, 3)), planks) {
            net.storage.count(Items.CRAFTING_TABLE) == 0 && net.storage.count(Items.OAK_PLANKS) == 3
        }
        // The empty red box is found first.
        net.target.clearContent()
        net.storage.clearContent()
        listOf(ItemStack(Items.RED_SHULKER_BOX), full, ItemStack(Items.RED_DYE)).forEachIndexed { slot, stack -> net.storage.setItem(slot, stack.copy()) }
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("chest")) })
        net.recount()
        val out = script(net, "network:get('chest'):insert(network:shapeless($dye))")
        val boxes = (0 until net.target.containerSize).map(net.target::getItem).filter { !it.isEmpty }
        check("network:shapeless hands out the very item it made", boxes.singleOrNull()?.get(DataComponents.CONTAINER) == full.get(DataComponents.CONTAINER)) { "$boxes brought, printed $out" }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.target.clearContent()

        // The chest is all the network storage there is, so the table is made right in it.
        val stores = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        val card = stores.getStack(Direction.UP, 0).copy()
        stores.setStack(Direction.UP, 0, card.copy().also { it.set(DataComponents.CUSTOM_NAME, Component.literal("store")) })
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.OAK_PLANKS, 4))
        net.run(25)
        val there = script(net, "print(network:get('store'):insert(network:shapeless('minecraft:oak_planks', 4)))")
        check("a craft's result that is already where it should go counts as inserted", there.any { it == "true" } && net.storage.count(Items.CRAFTING_TABLE) == 1) { "$there" }
        stores.setStack(Direction.UP, 0, card)
        net.storage.clearContent()
        net.run(25)

        val bedrock = List(net.storage.containerSize - 1) { ItemStack(Items.BEDROCK, 64) }
        run("puts the ingredients back when there is no room", listOf(ItemStack(Items.OAK_LOG, 2)) + bedrock, "'minecraft:oak_log', 1") {
            net.storage.count(Items.OAK_LOG) == 2 && net.storage.count(Items.OAK_PLANKS) == 0
        }
        net.storage.clearContent()
    }

    /** Found in two storages at once. */
    private fun spread(net: LiveNetwork) {
        val level = net.level
        val otherPos = net.origin.east().below()
        SmokeScenarios.place(level, otherPos, Blocks.BARREL.defaultBlockState())
        val stores = level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        stores.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        val box = net.node.getStack(Direction.UP, 0).copy()
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("box")) })
        net.run(2)
        val plain = stores.getStack(Direction.DOWN, 0).copy()
        stores.setStack(Direction.DOWN, 0, plain.copy().also { it.set(DataComponents.CUSTOM_NAME, Component.literal("second")) })
        net.run(2)
        /** [put] is called six times with time to move after each. */
        fun sharedOut(roundRobin: String, put: () -> Unit): List<String> {
            val printed = ArrayList<String>()
            val engine = ScriptEngine(level, net.nodePos, net.nodePos) { message, _ -> printed += message }
            engine.start(mapOf("main" to "importer:from('box'):to('store', 'second'):$roundRobin:every(1):start()"))
            repeat(6) {
                put()
                repeat(5) { engine.tick(PlatformServices.modState.tickCount); net.run(1) }
            }
            engine.stop()
            return printed
        }
        // The plain one starts over with the first target when its source ran empty.
        for ((roundRobin, room, expected) in listOf(
            Triple("roundrobin()", 27, listOf(6, 0)), Triple("roundrobin(1, 'lazy')", 27, listOf(3, 3)), Triple("roundrobin(1, 'forced')", 27, listOf(3, 3)),
            Triple("roundrobin()", 0, listOf(0, 6)), Triple("roundrobin(1, 'lazy')", 0, listOf(0, 6)), Triple("roundrobin(1, 'forced')", 0, listOf(0, 0)),
        )) {
            val boxes = listOf(net.storage, level.getBlockEntity(otherPos) as Container)
            for (at in listOf(boxes[0], boxes[1], net.target)) at.clearContent()
            for (slot in room until net.storage.containerSize) net.storage.setItem(slot, ItemStack(Items.BEDROCK, 64))
            val printed = sharedOut(roundRobin) { net.target.setItem(0, ItemStack(Items.COBBLESTONE)) }
            val shares = boxes.map { it.count(Items.COBBLESTONE) }
            check("an importer with $roundRobin shares out items that arrive one at a time, the first target with $room free slots", shares == expected) { "$shares, printed $printed" }
        }
        val unknown = sharedOut("roundrobin(1, 'fair')") {}
        check("an importer names the round robin modes there are", unknown.any { "'lazy' or 'forced'" in it }) { "printed $unknown" }
        for (at in listOf(net.storage, level.getBlockEntity(otherPos) as Container, net.target)) at.clearContent()
        stores.setStack(Direction.DOWN, 0, plain)
        net.run(2)

        fun run(call: String, room: Int, stored: Int, other: Int, target: Int, printed: String) {
            val second = level.getBlockEntity(otherPos) as Container
            for (at in listOf(net.storage, second, net.target)) at.clearContent()
            net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 40))
            second.setItem(0, ItemStack(Items.COBBLESTONE, 40))
            for (slot in room until net.target.containerSize) net.target.setItem(slot, ItemStack(Items.BEDROCK, 64))
            val out = script(net, "local h = network:find('minecraft:cobblestone')\nprint($call)")
            val left = listOf(net.storage.count(Items.COBBLESTONE), second.count(Items.COBBLESTONE), net.target.count(Items.COBBLESTONE))
            check("with 40 in each of two storages and $room free slots, $call", left == listOf(stored, other, target) && printed in out.map { it.trim('"') }) { "$left, printed $out" }
        }
        run("network:get('box'):insert(h)", 2, 0, 0, 80, "true")
        run("network:get('box'):insert(h, 50)", 2, 30, 0, 50, "true")
        run("network:get('box'):insert(h)", 1, 40, 40, 0, "false")
        run("network:get('box'):tryInsert(h)", 1, 16, 0, 64, "64")
        run("network:get('store'):tryInsert(h)", 2, 80, 0, 0, "40")
        run("network:findEach('minecraft:cobblestone')[1].count", 2, 40, 40, 0, "80")

        val second = level.getBlockEntity(otherPos) as Container
        for (at in listOf(net.storage, second, net.target)) at.clearContent()
        fun potion(kind: Holder<Potion>) = PotionContents.createItemStack(Items.POTION, kind)
        // The second storage is listed first.
        second.setItem(0, potion(Potions.HEALING))
        second.setItem(1, ItemStack(Items.IRON_SWORD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("named")) })
        net.storage.setItem(0, potion(Potions.STRENGTH))
        net.storage.setItem(1, ItemStack(Items.IRON_SWORD))
        val each = script(net, """
            for _, name in ipairs({'potion', 'iron_sword'}) do
                print(network:get('box'):insert(network:findEach('minecraft:' .. name)[2]))
            end
        """.trimIndent())
        val got = (0 until net.target.containerSize).map { net.target.getItem(it) }.filterNot { it.isEmpty }
        check("what findEach lists is moved as listed, not another kind of the same item", got.size == 2 &&
            ItemStack.isSameItemSameComponents(got[0], potion(Potions.STRENGTH)) && ItemStack.isSameItemSameComponents(got[1], ItemStack(Items.IRON_SWORD))) { "${got.map { it.componentsPatch }}, printed $each" }

        for (at in listOf(net.storage, second, net.target)) at.clearContent()
        // No room for a plain one where a renamed one is found first.
        fun table() = ItemStack(Items.CRAFTING_TABLE)
        for (slot in 1 until second.containerSize) second.setItem(slot, ItemStack(Items.BEDROCK, 64))
        second.setItem(0, table().also { it.set(DataComponents.CUSTOM_NAME, Component.literal("named")) })
        net.storage.setItem(0, ItemStack(Items.OAK_PLANKS, 4))
        val made = script(net, "print(network:get('box'):insert(network:shapeless('minecraft:oak_planks', 4)))")
        check("a craft's plain result is moved, not a renamed one", ItemStack.isSameItemSameComponents(net.target.getItem(0), table()) && second.count(Items.CRAFTING_TABLE) == 1) {
            "${net.target.getItem(0).componentsPatch}, printed $made"
        }

        for (at in listOf(net.storage, second, net.target)) at.clearContent()
        stores.setStack(Direction.UP, 1, ItemStack(ModItems.STORAGE_CARD).also { CardChannel.set(it, DyeColor.BLUE) })
        net.run(2)
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 40))
        second.setItem(0, ItemStack(Items.COBBLESTONE, 10))
        val shared = script(net, "print(network:channel('blue'):tryInsert(network:channel('white'):find('minecraft:cobblestone')))")
        check("a chest on two channels isn't moved into itself", net.storage.count(Items.COBBLESTONE) == 50 && shared.any { it.trim('"') == "10" }) { "${net.storage.count(Items.COBBLESTONE)}, printed $shared" }
        stores.setStack(Direction.UP, 1, ItemStack.EMPTY)

        val tanks = listOf(net.storagePos, otherPos, net.targetPos).map { TestTanks.place(level, it) }
        net.run(2)
        with(TestTanks) {
            fun run(lava: Int, call: String, amounts: List<Int>, printed: String) {
                tanks.forEach { it.empty() }
                tanks[0].put(0, Fluids.WATER, 600)
                tanks[1].put(0, Fluids.WATER, 600)
                tanks[1].put(1, Fluids.LAVA, lava)
                val out = script(net, "local h = network:find('\$fluid:#advanced_nodes_smoke:hot_or_cold')\nprint($call)")
                check("with 600 mB of water in each of two tanks and $lava of lava, $call", tanks.map { it.count(Fluids.WATER) } == amounts && printed in out.map { it.trim('"') }) { "${tanks.map { it.count(Fluids.WATER) }}, printed $out" }
            }
            run(0, "network:get('box'):insert(h)", listOf(0, 0, 1200), "true")
            run(500, "h.count", listOf(600, 600, 0), "1200")
            run(500, "network:get('box'):insert(h)", listOf(0, 0, 1200), "true")
            run(0, "network:get('box'):tryInsert(h, 700)", listOf(500, 0, 700), "700")
            tanks.take(2).forEach { it.takes = false }
            tanks[1].gives = false
            run(0, "network:get('box'):insert(h)", listOf(600, 600, 0), "false")
            run(0, "network:get('box'):tryInsert(h)", listOf(0, 600, 600), "600")

            fun freshTanks() = listOf(net.storagePos, otherPos, net.targetPos).map {
                level.removeBlock(it, false)
                place(level, it)
            }

            for ((roundRobin, expected) in listOf("roundrobin(1000)" to listOf(6000, 0), "roundrobin(1000, 'lazy')" to listOf(3000, 3000), "roundrobin(1000, 'forced')" to listOf(3000, 3000))) {
                val fresh = freshTanks()
                stores.setStack(Direction.DOWN, 0, plain.copy().also { it.set(DataComponents.CUSTOM_NAME, Component.literal("second")) })
                net.run(2)
                val printed = sharedOut(roundRobin) { fresh[2].put(0, Fluids.WATER, 1000) }
                val shares = fresh.take(2).map { it.count(Fluids.WATER).toInt() }
                check("an importer with $roundRobin shares out water that arrives by the bucket", shares == expected) { "$shares, printed $printed" }
            }

            // A destination that takes less than it said and keeps it, and sources that take nothing back.
            for ((what, into, from) in listOf(
                Triple("a card", "network:get('box')", "network:get('store')"),
                Triple("the network", "network:get('box')", "network"),
                Triple("a channel", "network:channel('blue')", "network:channel('white')"),
            )) {
                val fresh = freshTanks()
                fresh.forEach { it.takesLater = 400 }
                fresh[2].gives = false
                for (i in 0..1) if (i == 0 || what == "the network") fresh[i].put(0, Fluids.WATER, 600).also { fresh[i].takes = false }
                stores.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD).also { if (what == "a channel") CardChannel.set(it, DyeColor.BLUE) })
                net.run(2)
                val before = fresh.sumOf { it.count(Fluids.WATER) }
                val out = script(net, "print($into:insert($from:find('\$fluid:minecraft:water')))")
                val now = fresh.map { it.count(Fluids.WATER) }
                check("a move from $what to a tank that takes less than it said neither adds nor loses fluid", now.sum() == before) { "$now of $before, printed $out" }
            }
            stores.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))

            // Two sides of one block with a tank each.
            val sided = net.origin.east().south()
            val beside = net.origin.south()
            place(level, sided)
            SmokeScenarios.place(level, beside, ModBlocks.NODE.defaultBlockState())
            NodeConnectionHelper.propagateNetworkId(level, net.origin)
            stores.setStack(Direction.SOUTH, 0, ItemStack(ModItems.STORAGE_CARD))
            (level.getBlockEntity(beside) as NodeBlockEntity).setStack(Direction.EAST, 0, ItemStack(ModItems.STORAGE_CARD))
            for (side in listOf(Direction.NORTH, Direction.WEST)) {
                freshTanks()
                sides[sided to Direction.NORTH] = TestTanks.Tank()
                sides[sided to Direction.WEST] = TestTanks.Tank()
                sides.getValue(sided to side).put(0, Fluids.LAVA, 700)
                net.run(2)
                val out = script(net, "print(network:find('\$fluid:minecraft:lava').count)\nprint(network:get('box'):insert(network:findEach('\$fluid:minecraft:lava')[1]))")
                check("a fluid only the $side side of a block shows is counted, found and moved", at(net.targetPos).count(Fluids.LAVA) == 700 && "700" in out.map { it.trim('"') }) { "printed $out" }
            }
            sides.clear()

            // A furnace shows its fuel from below and doesn't give it out.
            for ((pos, block) in listOf(otherPos to Blocks.BARREL, net.storagePos to Blocks.FURNACE, sided to Blocks.BARREL, net.targetPos to Blocks.BARREL)) {
                SmokeScenarios.place(level, pos, block.defaultBlockState())
            }
            stores.setStack(Direction.DOWN, 0, FluidChecks.storageCard("minecraft:iron_ingot"))
            net.run(2)
            fun coal(pos: BlockPos) = (level.getBlockEntity(pos) as Container).count(Items.COAL)
            (level.getBlockEntity(net.storagePos) as Container).setItem(1, ItemStack(Items.COAL, 24))
            (level.getBlockEntity(sided) as Container).setItem(0, ItemStack(Items.COAL, 40))
            val undone = script(net, "print(network:get('box'):insert(network:find('minecraft:coal')))")
            check("what a move takes and can't deliver goes back where it was", coal(sided) == 40 && coal(otherPos) == 0 && coal(net.targetPos) == 0) {
                "${coal(sided)} there, ${coal(otherPos)} in the other, ${coal(net.targetPos)} delivered, printed $undone"
            }
            (level.getBlockEntity(net.storagePos) as Container).setItem(2, ItemStack(Items.CHARCOAL, 8))
            script(net, "network:get('store'):face('top'):insert(network:find('minecraft:charcoal'))")
            val input = (level.getBlockEntity(net.storagePos) as Container).getItem(0)
            check("a furnace's output can go back in at its top", input.count == 8 && input.item === Items.CHARCOAL) { input }
            stores.setStack(Direction.SOUTH, 0, ItemStack.EMPTY)
            for (it in listOf(sided, beside)) level.removeBlock(it, false)
        }
        stores.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        level.removeBlock(otherPos, false)
        SmokeScenarios.place(level, net.storagePos, Blocks.BARREL.defaultBlockState())
        net.node.setStack(Direction.UP, 0, box)
        net.run(2)
    }

    private fun longTimeout(net: LiveNetwork) {
        SmokeScenarios.place(net.level, net.freePos, ModBlocks.TERMINAL.defaultBlockState())
        val terminal = net.level.getBlockEntity(net.freePos) as TerminalBlockEntity
        terminal.markTimedOut("Callback 'recipes(${List(60) { "minecraft:stone" }.joinToString(", ")})' timed out.")
        val sent = runCatching {
            val buf = FriendlyByteBuf(Unpooled.buffer())
            TerminalOpenData.STREAM_CODEC.encode(buf, TerminalOpenData(net.freePos, terminal.getScriptsCopy(), running = false, autoRun = false, layoutIndex = 0, lastError = terminal.lastError))
            TerminalOpenData.STREAM_CODEC.decode(buf).lastError
        }
        check("a terminal opens after a handler for many items timed out", sent.getOrNull()?.startsWith("Callback 'recipes(minecraft:stone") == true) { sent }
        net.level.removeBlock(net.freePos, false)
    }

    /** A script's handler for the recipes with a label. */
    private fun labels(net: LiveNetwork) {
        val level = net.level
        val setsPos = net.origin.south()
        SmokeScenarios.place(level, setsPos, AnBlocks.ADVANCED_PROCESSING_STORAGE.defaultBlockState())
        SmokeScenarios.place(level, net.freePos, ModBlocks.TERMINAL.defaultBlockState())
        fun box(card: ItemStack) = net.node.setStack(Direction.UP, 0, card)
        val io = ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("box")) }
        box(io.copy())
        val sets = level.getBlockEntity(setsPos) as ProcessingStorageBlockEntity
        fun set(slot: Int, from: Item, to: Item, label: String, serial: Boolean = false) {
            val set = ItemStack(AnItems.ADVANCED_PROCESSING_SET)
            ProcessingSet.setRecipe(set, "", listOf(RecipeIngredient(ItemStack(from), 1)), listOf(RecipeIngredient(ItemStack(to), 1)), 0, serial = serial, registryAccess = level.registryAccess())
            AdvancedProcessingSet.setRecipeTag(set, label)
            sets.setItem(slot, set)
        }
        set(0, Items.DIRT, Items.DIAMOND, "smelting")
        set(1, Items.COBBLESTONE, Items.EMERALD, "crushing")
        set(2, Items.GRAVEL, Items.FLINT, "")
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        net.run(5)
        fun sets(matcher: String) = script(net, "for _, s in ipairs($matcher:handle(function() end):sets()) do print(s:match('%-> minecraft:(.*)')) end")
            .map { it.trim('"') }.filter { it in setOf("diamond", "emerald", "flint") }.toSet()
        for ((matcher, takes) in listOf(
            "network:recipes():label('Smelting')" to setOf("diamond"),
            "network:recipes():label('smelting', 'crushing')" to setOf("diamond", "emerald"),
            "network:recipes():label({'smelting', 'crushing'}):except('minecraft:dirt')" to setOf("emerald"),
            "network:recipes('minecraft:gravel'):label('smelting')" to emptySet(),
            "network:recipes():label('nothing')" to emptySet(),
            "network:recipes():label('smelting'):label()" to setOf("diamond", "emerald", "flint"),
        )) check("$matcher takes $takes", sets(matcher) == takes) { sets(matcher) }
        val bad = script(net, "network:recipes():label('!')")
        check("a label with no usable letters is refused", bad.any { "can't be a recipe label" in it }) { bad }
        val many = script(net, "local t = {} for i = 1, 1000 do t[i] = 'l' .. i end\nnetwork:recipes():label(t, t, t)")
        check("so are far too many labels", many.any { "at most 64" in it }) { many }
        val sealed = LuaApiRegistry.methodsOf("RecipeMatcher").map { it.displayName }
        check("the script editor knows them", "label" in sealed && "except" in sealed && LuaApiRegistry.propertiesOf("Job").any { it.displayName == "label" }) { sealed }

        val terminal = level.getBlockEntity(net.freePos) as TerminalBlockEntity
        terminal.setScript("main", """
            local box = network:get('box')
            network:recipes():label('smelting'):handle(function(job, items)
                if job.label ~= 'smelting' then return false end
                for _, input in ipairs(items:all()) do box:insert(input) end
                job:pull(box)
            end)
        """.trimIndent())
        PlatformServices.modState.startScript(level, net.freePos)
        net.target.clearContent()
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.DIRT))
        net.storage.setItem(1, ItemStack(Items.GRAVEL))
        net.run(40)
        fun order(item: Item) = BlockCraftSubmitter.submit(level, net.nodePos, ItemStack(item), 1, ChannelFilter.All)
        val unlabeled = order(Items.FLINT)
        check("nothing handles a recipe without the label", unlabeled is BlockCraftSubmitter.Result.Failed) { unlabeled }
        val job = order(Items.DIAMOND)
        check("one with it goes to the script, which is told the label", net.runUntil(1000) { net.target.count(Items.DIRT) == 1 }) { "$job, ${terminal.lastError}" }
        net.target.setItem(0, ItemStack(Items.DIAMOND))
        check("and is finished", net.runUntil(1000) { net.storage.count(Items.DIAMOND) == 1 }) { job }

        // The running script goes by the labels as they are now.
        set(2, Items.GRAVEL, Items.FLINT, "smelting")
        net.run(40)
        // The CPU is busy for a moment after the last craft.
        var later: BlockCraftSubmitter.Result? = null
        net.runUntil(1000) { order(Items.FLINT).also { later = it } is BlockCraftSubmitter.Result.Submitted }
        check("a recipe labeled later is taken too", net.runUntil(1000) { net.target.count(Items.GRAVEL) == 1 }) { "$later, ${terminal.lastError}" }
        net.target.setItem(0, ItemStack(Items.FLINT))
        net.runUntil(1000) { net.storage.count(Items.FLINT) == 1 }

        // One that wasn't on the network when the script started.
        set(3, Items.SAND, Items.GLASS, "smelting")
        net.storage.setItem(5, ItemStack(Items.SAND))
        net.run(40)
        net.runUntil(1000) { order(Items.GLASS).also { later = it } is BlockCraftSubmitter.Result.Submitted }
        check("so is a recipe added later", net.runUntil(1000) { net.target.count(Items.SAND) == 1 }) { "$later, ${terminal.lastError}" }
        net.target.setItem(0, ItemStack(Items.GLASS))
        net.runUntil(1000) { net.storage.count(Items.GLASS) == 1 }

        set(4, Items.CLAY_BALL, Items.BRICK, "smelting", serial = true)
        net.storage.setItem(6, ItemStack(Items.CLAY_BALL))
        net.run(40)
        val elsewhere = CraftingHelper.SerialRecipe(UUID.randomUUID(), ProcessingSet.computeRecipeId(sets.getItem(4), level.registryAccess()))
        CraftingHelper.addActiveSerialJob(elsewhere)
        net.runUntil(1000) { order(Items.BRICK).also { later = it } is BlockCraftSubmitter.Result.Submitted }
        check("a serial recipe doesn't wait for another network that runs it", net.runUntil(1000) { net.target.count(Items.CLAY_BALL) == 1 }) { "$later, ${terminal.lastError}" }
        check("but holds back others on its own", CraftingHelper.activeSerialJobsView.any { it != elsewhere && it.name == elsewhere.name }) { CraftingHelper.activeSerialJobsView }
        net.target.setItem(0, ItemStack(Items.BRICK))
        check("until it is done", net.runUntil(1000) { net.storage.count(Items.BRICK) == 1 } && CraftingHelper.activeSerialJobsView == setOf(elsewhere)) { CraftingHelper.activeSerialJobsView }
        CraftingHelper.removeActiveSerialJob(elsewhere)
        PlatformServices.modState.stopScript(level, net.freePos)

        box(ItemStack(AnItems.ADVANCED_CRAFTING_CARD).also { CraftingCardSettings.set(it, CraftingCardSettings(tagMode = true, tag = "smelting")) })
        net.run(80)
        check("a card that has the label comes first", sets("network:recipes():label('smelting')").isEmpty()) { sets("network:recipes():label('smelting')") }
        for (pos in listOf(net.freePos, setsPos)) level.removeBlock(pos, false)
        box(io)
        net.target.clearContent()
        net.storage.clearContent()
    }

    /** Handlers of a script that wait for a machine another craft is using. */
    private fun busyMachine(net: LiveNetwork) {
        val level = net.level
        val setsPos = net.origin.south()
        val secondCpu = net.origin.below()
        SmokeScenarios.place(level, setsPos, ModBlocks.PROCESSING_STORAGE.defaultBlockState())
        SmokeScenarios.place(level, net.freePos, ModBlocks.TERMINAL.defaultBlockState())
        SmokeScenarios.place(level, secondCpu.west(), ModBlocks.CRAFTING_STORAGE.defaultBlockState())
        SmokeScenarios.place(level, secondCpu, ModBlocks.CRAFTING_CORE.defaultBlockState())
        val controller = level.getBlockEntity(net.origin) as NetworkControllerBlockEntity
        controller.handlerRetryLimit = 2
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("box")) })
        val sets = level.getBlockEntity(setsPos) as ProcessingStorageBlockEntity
        val (first, second) = listOf(Items.DIRT to Items.DIAMOND, Items.COBBLESTONE to Items.EMERALD).mapIndexed { slot, (from, to) ->
            val set = ItemStack(ModItems.PROCESSING_SET)
            ProcessingSet.setRecipe(set, "", listOf(RecipeIngredient(ItemStack(from), 1)), listOf(RecipeIngredient(ItemStack(to), 1)), 0, registryAccess = level.registryAccess())
            sets.setItem(slot, set)
            ProcessingSet.computeRecipeId(set, level.registryAccess())
        }
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        net.run(5)
        val terminal = level.getBlockEntity(net.freePos) as TerminalBlockEntity
        fun order(item: Item) = BlockCraftSubmitter.submit(level, net.nodePos, ItemStack(item), 1, ChannelFilter.All)
        fun BlockCraftSubmitter.Result.job() = (this as? BlockCraftSubmitter.Result.Submitted)?.pending

        for ((what, wait) in listOf("says it can't yet" to "if box:find('minecraft:dirt') then return false end", "finds no room" to "")) {
            PlatformServices.modState.stopScript(level, net.freePos)
            terminal.setScript("main", """
                local box = network:get('box')
                network:handle('$first', function(job, items) box:insert(items.dirt) job:pull(box) end)
                network:handle('$second', function(job, items) $wait box:insert(items.cobblestone) job:pull(box) end)
            """.trimIndent())
            PlatformServices.modState.startScript(level, net.freePos)
            net.target.clearContent()
            for (slot in 1 until net.target.containerSize) net.target.setItem(slot, ItemStack(Items.BEDROCK, 64))
            net.storage.clearContent()
            net.storage.setItem(0, ItemStack(Items.DIRT))
            net.storage.setItem(1, ItemStack(Items.COBBLESTONE))
            net.run(40)
            val running = order(Items.DIAMOND)
            check("a script's handler fills the machine", net.runUntil(1000) { net.target.count(Items.DIRT) == 1 }) { "$running, ${terminal.lastError}" }
            val waiting = order(Items.EMERALD)
            // Without waiting it gives up after some 700 ticks.
            net.run(1000)
            check("a handler that $what waits while the machine is busy", waiting.job()?.isComplete == false) { "$waiting, ${waiting.job()?.failReason}" }
            net.target.setItem(0, ItemStack(Items.DIAMOND))
            check("and goes on once it is free", net.runUntil(3000) { net.target.count(Items.COBBLESTONE) == 1 && running.job()?.success == true }) { "$running, $waiting, ${waiting.job()?.failReason}" }
            net.target.setItem(0, ItemStack(Items.EMERALD))
            check("until its craft is done", net.runUntil(1000) { waiting.job()?.success == true }) { "$waiting, ${waiting.job()?.failReason}" }
        }
        net.target.setItem(0, ItemStack(Items.BEDROCK, 64))
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE))
        net.run(40)
        val stuck = order(Items.EMERALD)
        check("a machine that is full with nothing running in it still fails the craft", net.runUntil(3000) { stuck.job()?.isComplete == true } && stuck.job()?.success == false) { stuck }
        val terminalAt = "${net.freePos.x}, ${net.freePos.y}, ${net.freePos.z}"
        check("the failure says what was made and where the script is",
            stuck.job()?.failReason?.let { it.startsWith("Making Emerald with the Scripting Terminal at $terminalAt: ") && second !in it } == true) { stuck.job()?.failReason }

        PlatformServices.modState.stopScript(level, net.freePos)
        for (pos in listOf(net.freePos, setsPos, secondCpu, secondCpu.west())) level.removeBlock(pos, false)
        net.target.clearContent()
        net.storage.clearContent()
    }
}
