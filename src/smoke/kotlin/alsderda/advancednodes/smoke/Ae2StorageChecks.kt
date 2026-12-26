package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.CraftMode
import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.smoke.LiveNetwork.Companion.LOG
import alsderda.advancednodes.smoke.LiveNetwork.Companion.PLANKS
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.smoke.SmokeScenarios.place
import appeng.api.AECapabilities
import appeng.api.config.Actionable
import appeng.api.networking.security.IActionSource
import appeng.api.parts.IPart
import appeng.api.parts.IPartItem
import appeng.api.parts.PartHelper
import appeng.api.stacks.AEFluidKey
import appeng.api.stacks.AEItemKey
import appeng.api.stacks.AEKey
import appeng.api.stacks.KeyCounter
import appeng.api.storage.MEStorage
import appeng.blockentity.storage.DriveBlockEntity
import damien.nodeworks.compat.ae2.Ae2ItemStorageHandle
import damien.nodeworks.block.entity.InstructionStorageBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.StorageMeterBlockEntity
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.platform.MoveDeadline
import damien.nodeworks.platform.OfferPass
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.platform.Refusals
import damien.nodeworks.platform.ScanCursor
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.ScriptEngine
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.material.Fluid
import net.minecraft.world.level.material.Fluids

/** An ME network as network storage. Only loaded with AE2 (`-Pae2`). */
internal object Ae2StorageChecks {
    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build()
        fun ae(id: String) = Identifier.parse("ae2:$id")
        fun block(id: String) = BuiltInRegistries.BLOCK.getValue(ae(id)).defaultBlockState()
        val node = origin.south()
        val parts = listOf(ModBlocks.NODE.defaultBlockState(), block("interface"), block("drive"), block("creative_energy_cell"))
        parts.forEachIndexed { i, state -> place(level, node.above(i), state) }
        (level.getBlockEntity(node) as NodeBlockEntity).setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))
        (level.getBlockEntity(node.above(2)) as DriveBlockEntity).internalInventory.setItemDirect(0, ItemStack(BuiltInRegistries.ITEM.getValue(ae("item_storage_cell_64k"))))
        NodeConnectionHelper.propagateNetworkId(level, origin)
        val source = IActionSource.empty()
        val named = AEItemKey.of(ItemStack(LOG).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("keep")) })!!
        val log = AEItemKey.of(LOG)!!
        fun me() = level.getCapability(AECapabilities.ME_STORAGE, node.above(), Direction.DOWN)
        fun has(key: AEItemKey) = me()?.extract(key, 1000, Actionable.SIMULATE, source) ?: 0L
        check("ae2 storage: the ME network is up", net.runUntil(400) { me()?.insert(log, 16, Actionable.SIMULATE, source) == 16L })
        me()!!.insert(named, 5, Actionable.MODULATE, source)
        me()!!.insert(log, 16, Actionable.MODULATE, source)
        me()!!.insert(AEItemKey.of(Items.STONE), 64, Actionable.MODULATE, source)
        net.run(40)

        val storage = PlatformServices.storage
        val from = storage.getItemStorage(level, node.above(), Direction.DOWN)!!
        val to = storage.getItemStorage(level, net.targetPos, Direction.DOWN)!!
        val cursor = ScanCursor()
        // A full barrel and an expired deadline give each move exactly one rejected variant.
        for (i in 0 until net.target.containerSize) net.target.setItem(i, ItemStack(Items.DIRT, 64))
        fun tryOne() = MoveDeadline.within(0L) {
            storage.moveItems(from, to, { true }, 1L, cursor, item = LOG)
            cursor.key
        }
        val first = tryOne()
        val second = tryOne()
        check("ae2 storage: timed moves resume after a rejected variant", setOf(first, second) == setOf(log, named))
        net.target.clearContent()

        val locked = object : MEStorage {
            override fun getDescription() = Component.literal("locked logs")
            override fun getAvailableStacks(out: KeyCounter) { out.add(log, 5); out.add(named, 5) }
            override fun extract(what: AEKey, amount: Long, mode: Actionable, source: IActionSource) = if (what == log) 0L else minOf(amount, 5L)
        }
        val peeked = List(2) { storage.peekStack(Ae2ItemStorageHandle(locked, null), { true }, ScanCursor().also { at -> if (it == 1) at.key = log }) }
        check("ae2 storage: what a network lists and doesn't give out isn't planned for", peeked.all { it != null && AEItemKey.of(it) == named }) { peeked }

        // The side of a furnace only takes fuel.
        val barrel = level.getBlockState(net.targetPos)
        level.removeBlock(net.targetPos, false)
        place(level, net.targetPos, Blocks.FURNACE.defaultBlockState())
        val pass = OfferPass()
        val remembering = ScanCursor().also { it.refusals = Refusals(pass) }
        var offered = 0
        fun offer() {
            pass.begin(PlatformServices.modState.tickCount)
            remembering.refusals!!.movingInto(level.getBlockEntity(net.targetPos)!!, Direction.NORTH)
            // A furnace has a new handler each time it is asked.
            val furnace = storage.getItemStorage(level, net.targetPos, Direction.NORTH)!!
            storage.moveItems(from, furnace, { true }, 1L, remembering, { stack -> (stack.item === Items.STONE).also { if (it) offered++ } })
        }
        net.runUntil(1200) { offer(); false }
        val before = offered
        net.runUntil(1200) { offer(); false }
        val often = offered - before
        check("ae2 storage: what a block never takes is rarely offered, but always again", often in 1..5) { "$often of 1200 runs" }
        level.removeBlock(net.targetPos, false)
        place(level, net.targetPos, barrel)

        // Between two ME networks and blocks with slots, a little each tick.
        val far = node.south(3)
        parts.drop(1).forEachIndexed { i, state -> place(level, far.above(i), state) }
        (level.getBlockEntity(far.above()) as DriveBlockEntity).internalInventory.setItemDirect(0, ItemStack(BuiltInRegistries.ITEM.getValue(ae("item_storage_cell_64k"))))
        fun other() = level.getCapability(AECapabilities.ME_STORAGE, far, Direction.DOWN)
        fun inOther(item: Item) = other()?.extract(AEItemKey.of(item), 1000, Actionable.SIMULATE, source) ?: 0L
        check("ae2 storage: the second ME network is up", net.runUntil(400) { other()?.insert(log, 16, Actionable.SIMULATE, source) == 16L })
        val gems = listOf(Items.DIAMOND, Items.EMERALD, Items.LAPIS_LAZULI, Items.QUARTZ, Items.AMETHYST_SHARD)
        for (gem in gems) other()!!.insert(AEItemKey.of(gem), 150, Actionable.MODULATE, source)
        net.run(5)
        fun handles() = listOf(far, node.above()).map { storage.getItemStorage(level, it, Direction.DOWN)!! }
        fun barrelHandle() = storage.getItemStorage(level, net.targetPos, Direction.DOWN)!!
        fun gems(where: (Item) -> Long) = gems.map(where)
        fun inFirst(item: Item) = has(AEItemKey.of(item)!!)
        fun inBarrel(item: Item) = net.target.count(item).toLong()
        fun slowly(name: String, move: (ScanCursor) -> Unit, done: () -> Boolean) {
            val slow = OfferPass({ 1_000L })
            val at = ScanCursor().also { it.refusals = Refusals(slow) }
            check("ae2 storage: $name", net.runUntil(200) { if (done()) true else {
                slow.begin(PlatformServices.modState.tickCount)
                at.refusals!!.movingInto(this, null)
                move(at)
                false
            } }) { "${gems(::inOther)} ${gems(::inFirst)} ${gems(::inBarrel)}" }
        }
        fun all(where: (Item) -> Long) = gems(where).all { it == 150L }
        slowly("a slow move from one ME network to another", { storage.moveItems(handles()[0], handles()[1], { true }, 8192L, it, { stack -> stack.item in gems }) }) { all(::inFirst) && gems(::inOther).all { it == 0L } }
        fun spread(from: () -> damien.nodeworks.platform.ItemStorageHandle, to: () -> damien.nodeworks.platform.ItemStorageHandle): (ScanCursor) -> Unit = { at ->
            storage.moveItemsRoundRobin(from(), 1, { damien.nodeworks.platform.RoundRobinTarget(to, null) }, { stack -> stack.item in gems }, 8192L, at, 0)
        }
        slowly("a slow round-robin out of an ME network", spread({ handles()[1] }, ::barrelHandle)) { all(::inBarrel) && gems(::inFirst).all { it == 0L } }
        slowly("a slow move from slots into an ME network", { storage.moveItems(barrelHandle(), handles()[1], { true }, 8192L, it, { stack -> stack.item in gems }) }) { all(::inFirst) && net.target.isEmpty }
        for (gem in gems) me()!!.extract(AEItemKey.of(gem), 1000, Actionable.MODULATE, source)
        for (i in 2 downTo 0) level.removeBlock(far.above(i), false)

        fun card(item: Item, amount: Int, craft: CraftMode) = TransferChecks.card(
            TransferSettings(TransferMode.STOCK, craft, interval = 1, entries = listOf(TransferSettings.Entry(ItemStackTemplate(item), amount))),
        )
        fun state() = "${has(log)} logs, ${has(named)} named, ${net.target.count(PLANKS)} planks brought"
        net.node.setStack(Direction.UP, 0, card(Items.STONE, 40, CraftMode.NEVER))
        check("ae2 storage: a card brings its item and no other", net.runUntil(200) { net.target.count(Items.STONE) == 40 } &&
            net.target.count(LOG) == 0 && has(AEItemKey.of(Items.STONE)) == 24L)
        net.target.clearContent()
        net.node.setStack(Direction.UP, 0, card(PLANKS, 10, CraftMode.MISSING))
        check("ae2 storage: what is missing is crafted from it", net.runUntil(4000) { net.target.count(PLANKS) == 10 }, ::state)
        net.run(100)
        check("ae2 storage: only the plain logs were used", has(log) == 13L && has(named) == 5L, ::state)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.target.clearContent()
        with(TestTanks) { fluids(net, node.above(2)) }
        shapelessThroughBus(net, node.above(2))
        for (i in parts.indices) level.removeBlock(node.above(i), false)
        net.clear()
    }

    /** Two Storage Meters, each with a CPU to itself, and a full cell with room for one craft at a time. */
    fun fullCell(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build()
        fun block(id: String) = BuiltInRegistries.BLOCK.getValue(Identifier.parse("ae2:$id")).defaultBlockState()
        val node = origin.south()
        val parts = listOf(ModBlocks.NODE.defaultBlockState(), block("interface"), block("drive"), block("creative_energy_cell"))
        parts.forEachIndexed { i, state -> place(level, node.above(i), state) }
        (level.getBlockEntity(node) as NodeBlockEntity).setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))
        (level.getBlockEntity(node.above(2)) as DriveBlockEntity).internalInventory.setItemDirect(0, ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("ae2:item_storage_cell_1k"))))
        val cpus = listOf(origin.north(2) to ModBlocks.CRAFTING_STORAGE, origin.north() to ModBlocks.CRAFTING_CORE)
        for ((pos, block) in cpus) place(level, pos, block.defaultBlockState())
        val second = ItemStack(ModItems.INSTRUCTION_SET)
        InstructionSet.setRecipe(second, listOf("minecraft:birch_log") + List(8) { "" }, "minecraft:birch_planks", outputCount = 4)
        (level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity).setItem(1, second)
        for (slot in 0 until net.storage.containerSize) net.storage.setItem(slot, ItemStack(Items.STICK, 64))
        net.storage.setItem(0, ItemStack(LOG, 64))
        net.storage.setItem(1, ItemStack(Items.BIRCH_LOG, 64))
        NodeConnectionHelper.propagateNetworkId(level, origin)
        val source = IActionSource.empty()
        fun me() = level.getCapability(AECapabilities.ME_STORAGE, node.above(), Direction.DOWN)
        val oak = AEItemKey.of(PLANKS)!!
        val birch = AEItemKey.of(Items.BIRCH_PLANKS)!!
        fun has(key: AEItemKey) = me()!!.extract(key, 1_000_000, Actionable.SIMULATE, source).toInt()
        net.runUntil(400) { me()?.insert(oak, 16, Actionable.SIMULATE, source) == 16L }
        me()!!.insert(birch, 1000, Actionable.MODULATE, source)
        me()!!.insert(oak, 100_000, Actionable.MODULATE, source)
        me()!!.insert(birch, 100_000, Actionable.MODULATE, source)
        net.run(40)
        fun logs() = net.storage.count(LOG) + net.storage.count(Items.BIRCH_LOG)
        fun idle() = BlockCraftSubmitter.cpusOf(level, NetworkDiscovery.discoverNetwork(level, origin)).let { all -> all.size == 2 && all.all { it.scheduler.isIdle } }
        val meters = listOf(net.freePos to PLANKS, origin.above() to Items.BIRCH_PLANKS)
        for ((pos, item) in meters) {
            place(level, pos, ModBlocks.STORAGE_METER.defaultBlockState())
            (level.getBlockEntity(pos) as StorageMeterBlockEntity).let { it.target = ItemStack(item); it.threshold = has(AEItemKey.of(item)!!) + 8 }
        }
        NodeConnectionHelper.propagateNetworkId(level, origin)
        // Both learn that storage is full.
        net.runUntil(6000) { net.storage.count(LOG) < 64 && net.storage.count(Items.BIRCH_LOG) < 64 && idle() }
        net.run(200)
        val rounds = List(3) {
            me()!!.extract(oak, 8, Actionable.MODULATE, source)
            val before = has(oak) + has(birch)
            val logs = logs()
            net.run(200)
            net.runUntil(6000, ::idle)
            net.run(100)
            // Every log makes four planks, and all of those must have arrived.
            (logs - logs()) * 4 to has(oak) + has(birch) - before
        }
        check("ae2 storage: two Storage Meters don't both count on the same room", rounds.all { (made, arrived) -> made == arrived } && rounds.any { it.first > 0 }) { "made and arrived: $rounds" }
        for ((pos, _) in meters + cpus) level.removeBlock(pos, false)
        for (i in parts.indices) level.removeBlock(node.above(i), false)
        net.clear()
    }

    /** An ME network whose only storage is a barrel behind a Storage Bus, and the only storage of the network. */
    private fun shapelessThroughBus(net: LiveNetwork, drive: BlockPos) {
        val level = net.level
        fun <T : IPart> part(id: String, side: Direction?) {
            @Suppress("UNCHECKED_CAST")
            PartHelper.setPart(level, drive.above(2), side, null, BuiltInRegistries.ITEM.getValue(Identifier.parse("ae2:$id")) as IPartItem<T>)
        }
        val inventory = (level.getBlockEntity(drive) as DriveBlockEntity).internalInventory
        for (slot in 0..1) inventory.setItemDirect(slot, ItemStack.EMPTY)
        val first = level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        val card = first.getStack(Direction.UP, 0).copy()
        first.setStack(Direction.UP, 0, ItemStack.EMPTY)
        part<IPart>("fluix_glass_cable", null)
        part<IPart>("storage_bus", Direction.EAST)
        val barrelPos = drive.above(2).east()
        place(level, barrelPos, Blocks.BARREL.defaultBlockState())
        val barrel = level.getBlockEntity(barrelPos) as Container
        val source = IActionSource.empty()
        fun reaches() = level.getCapability(AECapabilities.ME_STORAGE, drive.below(), Direction.DOWN)?.insert(AEItemKey.of(LOG), 1, Actionable.SIMULATE, source) == 1L
        check("ae2 storage: a Storage Bus is up", net.runUntil(200, ::reaches))
        barrel.setItem(0, ItemStack(LOG, 2))
        net.run(60)
        val out = ArrayList<String>()
        val engine = ScriptEngine(level, net.nodePos, net.nodePos) { message, _ -> out += message }
        engine.start(mapOf("main" to "print(network:shapeless('minecraft:oak_log', 1))"))
        engine.stop()
        check("ae2 storage: network:shapeless works through a Storage Bus", barrel.count(LOG) == 1 && barrel.count(PLANKS) == 4) { "${barrel.count(LOG)} logs, ${barrel.count(PLANKS)} planks, printed $out" }
        barrel.clearContent()
        level.removeBlock(barrelPos, false)
        level.removeBlock(drive.above(2), false)
        first.setStack(Direction.UP, 0, card)
    }

    private fun TestTanks.fluids(net: LiveNetwork, drive: BlockPos) {
        val level = net.level
        (level.getBlockEntity(drive) as DriveBlockEntity).internalInventory.setItemDirect(1, ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("ae2:fluid_storage_cell_64k"))))
        val tank = place(level, net.targetPos)
        val source = IActionSource.empty()
        fun me() = level.getCapability(AECapabilities.ME_STORAGE, drive.below(), Direction.DOWN)!!
        fun has(fluid: Fluid) = me().extract(AEFluidKey.of(fluid), 100_000, Actionable.SIMULATE, source)
        fun state() = "water ${has(Fluids.WATER)} and ${tank.count(Fluids.WATER)}, lava ${has(Fluids.LAVA)} and ${tank.count(Fluids.LAVA)}"
        fun set(mode: TransferMode, amount: Int, rule: String) =
            net.node.setStack(Direction.UP, 0, TransferChecks.card(TransferSettings(mode, interval = 1, entries = listOf(FluidChecks.rule(rule, amount)), types = FluidChecks.ALL)))
        net.run(20)
        me().insert(AEFluidKey.of(Fluids.WATER), 20_000, Actionable.MODULATE, source)
        me().insert(AEFluidKey.of(Fluids.LAVA), 20_000, Actionable.MODULATE, source)
        net.run(20)
        val storage = PlatformServices.storage
        val room = storage.simulateInsertFluids(storage.getFluidStorage(level, drive.below(), Direction.DOWN)!!, List(2) { "minecraft:water" to Int.MAX_VALUE.toLong() })
        check("ae2 storage: a second way in has no more room than the first left", room[0] in 1 until Int.MAX_VALUE.toLong() && room[1] == 0L) { room }
        set(TransferMode.STOCK, 3500, "\$fluid:minecraft:lava")
        net.run(40)
        check("ae2 storage: a card stocks a fluid from it", tank.count(Fluids.LAVA) == 3500 && has(Fluids.LAVA) == 16_500L && tank.count(Fluids.WATER) == 0, ::state)
        tank.put(1, Fluids.WATER, 1000)
        set(TransferMode.EXTRACT, 1, "\$fluid:*")
        check("ae2 storage: a card puts fluids into it", net.runUntil(60) { has(Fluids.LAVA) == 20_000L && has(Fluids.WATER) == 21_000L } &&
            tank.count(Fluids.LAVA) == 0 && tank.count(Fluids.WATER) == 0, ::state)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
    }
}
