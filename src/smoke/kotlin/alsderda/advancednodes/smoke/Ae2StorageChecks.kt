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
import alsderda.advancednodes.registry.AnBlocks
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.card.StorageCard
import damien.nodeworks.card.TransferCard
import damien.nodeworks.script.NetworkInventoryCache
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
import net.minecraft.world.item.DyeColor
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
        // From below it takes fuel and doesn't give it back.
        net.target.clearContent()
        storage.countStacksByPredicate(from) { true }
        me()!!.insert(log, 20, Actionable.MODULATE, source)
        pass.begin(PlatformServices.modState.tickCount)
        storage.moveItemsRoundRobin(from, 1, { damien.nodeworks.platform.RoundRobinTarget({ storage.getItemStorage(level, net.targetPos, Direction.DOWN) }, null) },
            { stack -> AEItemKey.of(stack) == log }, 64L, ScanCursor().also { it.refusals = Refusals(pass) }, 0)
        check("ae2 storage: a round robin right after items came in takes as many as it puts", net.target.count(LOG) > 0 && net.target.count(LOG) + has(log) == 36L) { "${net.target.count(LOG)} and ${has(log)}" }
        net.target.clearContent()
        me()!!.extract(log, has(log), Actionable.MODULATE, source)
        me()!!.insert(log, 16, Actionable.MODULATE, source)
        net.run(5)
        // Two ways into one block, each promising the 16 logs in it.
        var inside = 16L
        val twice = object : MEStorage {
            override fun getDescription() = Component.literal("two ways in")
            override fun getAvailableStacks(out: KeyCounter) { if (inside > 0L) out.add(log, inside * 2) }
            override fun extract(what: AEKey, amount: Long, mode: Actionable, source: IActionSource): Long {
                if (what != log) return 0L
                return if (mode == Actionable.SIMULATE) minOf(amount, inside * 2) else minOf(amount, inside).also { inside -= it }
            }
        }
        net.run(1)
        for (inOrder in listOf(false, true)) {
            inside = 16L
            net.target.clearContent()
            pass.begin(PlatformServices.modState.tickCount)
            val moved = storage.moveItemsRoundRobin(Ae2ItemStorageHandle(twice, null), 1, { damien.nodeworks.platform.RoundRobinTarget({ storage.getItemStorage(level, net.targetPos, Direction.DOWN) }, null) },
                { true }, 64L, ScanCursor().also { it.refusals = Refusals(pass) }, 0, inOrder = inOrder).moved
            check("ae2 storage: items a network promises twice arrive once${if (inOrder) " in order" else ""}", net.target.count(LOG) == 16 && inside == 0L && moved == 16L) { "$moved moved, ${net.target.count(LOG)} arrived, $inside left" }
        }
        val throws = object : MEStorage {
            override fun getDescription() = Component.literal("throws")
            override fun insert(what: AEKey, amount: Long, mode: Actionable, source: IActionSource): Long = if (mode == Actionable.SIMULATE) amount else error("a broken storage")
        }
        var spilled = 0
        inside = 16L
        net.run(1)
        pass.begin(PlatformServices.modState.tickCount)
        val thrown = runCatching {
            damien.nodeworks.platform.MoveSpill.around({ spilled += it.count }) {
                storage.moveItemsRoundRobin(Ae2ItemStorageHandle(twice, null), 1, { damien.nodeworks.platform.RoundRobinTarget({ Ae2ItemStorageHandle(throws, null) }, null) },
                    { true }, 16L, ScanCursor().also { it.refusals = Refusals(pass) }, 0)
            }
        }.isFailure
        check("ae2 storage: a storage that throws loses nothing", thrown && spilled + inside == 16L) { "$spilled dropped, $inside left" }
        val giver = object : MEStorage {
            override fun getDescription() = Component.literal("gives and then throws")
            override fun insert(what: AEKey, amount: Long, mode: Actionable, source: IActionSource) = throws.insert(what, amount, mode, source)
            override fun getAvailableStacks(out: KeyCounter) = twice.getAvailableStacks(out)
            override fun extract(what: AEKey, amount: Long, mode: Actionable, source: IActionSource) = twice.extract(what, amount, mode, source)
        }
        spilled = 0
        inside = 16L
        net.run(1)
        pass.begin(PlatformServices.modState.tickCount)
        runCatching {
            damien.nodeworks.platform.MoveSpill.around({ spilled += it.count }) {
                storage.moveItemsRoundRobin(Ae2ItemStorageHandle(giver, null), 1, { damien.nodeworks.platform.RoundRobinTarget({ Ae2ItemStorageHandle(throws, null) }, null) },
                    { true }, 16L, ScanCursor().also { it.refusals = Refusals(pass) }, 0)
            }
        }
        check("ae2 storage: nor when the source throws as well", spilled + inside == 16L) { "$spilled dropped, $inside left" }
        net.target.clearContent()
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
        twoInterfaces(net, node)
        fullNetwork(net, node.above(2))
        tankTwice(net, node.above(2))
        shapelessThroughBus(net, node.above(2))
        for (i in parts.indices) level.removeBlock(node.above(i), false)
        net.clear()
    }

    /** Cards that stay with one item of an ME network with many, on either end of the transfer. */
    fun oneItemOfMany(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        fun block(id: String) = BuiltInRegistries.BLOCK.getValue(Identifier.parse("ae2:$id")).defaultBlockState()
        val source = IActionSource.empty()
        val coal = AEItemKey.of(Items.COAL)!!
        for ((name, mode, roundRobin) in listOf(Triple("insert", TransferMode.INSERT, false), Triple("extract", TransferMode.EXTRACT, false), Triple("round-robin", TransferMode.EXTRACT, true))) {
            val net = LiveNetwork(server, level, origin)
            net.build(cpu = false)
            val (from, to) = if (mode == TransferMode.INSERT) net.storagePos to net.target else net.targetPos to net.storage
            level.removeBlock(from, false)
            listOf("interface", "drive", "creative_energy_cell").forEachIndexed { i, id -> place(level, from.above(i), block(id)) }
            val cells = (level.getBlockEntity(from.above()) as DriveBlockEntity).internalInventory
            for (i in 0 until 10) cells.setItemDirect(i, ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("ae2:item_storage_cell_64k"))))
            fun me() = level.getCapability(AECapabilities.ME_STORAGE, from, Direction.DOWN)
            net.runUntil(400) { me()?.insert(coal, 1, Actionable.SIMULATE, source) == 1L }
            for (item in TransferFocusChecks.others(level, 600)) me()!!.insert(AEItemKey.of(item), 1, Actionable.MODULATE, source)
            me()!!.insert(coal, 100_000, Actionable.MODULATE, source)
            for (i in 0 until 26) to.setItem(i, ItemStack(Items.DIRT, 64))
            to.setItem(26, ItemStack(Items.COAL, 1))
            net.run(40)
            val entries = if (mode == TransferMode.INSERT) listOf(TransferSettings.Entry("minecraft:*", 1)) else emptyList()
            net.node.setStack(Direction.UP, 0, TransferChecks.card(TransferSettings(mode, interval = 1, roundRobin = roundRobin, entries = entries)))
            check("ae2 storage: $name finds the item that fits", net.runUntil(400) { to.count(Items.COAL) == 64 })
            val moved = (0 until 400).count {
                to.setItem(26, ItemStack(Items.COAL, 1))
                net.run(1)
                to.count(Items.COAL) > 1
            }
            check("ae2 storage: $name goes on with the item that moves", moved >= 390) { "$moved in 400 ticks" }
            net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
            to.clearContent()
            for (i in 2 downTo 0) level.removeBlock(from.above(i), false)
            net.clear()
        }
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

    private fun meCard(net: LiveNetwork) = (net.level.getBlockEntity(net.origin.south()) as NodeBlockEntity).let { it to it.getStack(Direction.UP, 0).copy() }

    /** Transfer Cards on one ME Interface with a Storage Card on another of the same ME network, which comes first. */
    private fun twoInterfaces(net: LiveNetwork, node: BlockPos) {
        val level = net.level
        val (first, card) = meCard(net)
        first.setStack(Direction.UP, 0, card.copy().also { StorageCard.setPriority(it, 5) })
        val second = node.east()
        place(level, second, AnBlocks.ADVANCED_NODE.defaultBlockState())
        place(level, second.above(), BuiltInRegistries.BLOCK.getValue(Identifier.parse("ae2:interface")).defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val source = IActionSource.empty()
        fun me() = level.getCapability(AECapabilities.ME_STORAGE, second.above(), Direction.DOWN)
        val bricks = AEItemKey.of(Items.BRICK)!!
        net.runUntil(200) { me()?.insert(bricks, 16, Actionable.SIMULATE, source) == 16L }
        val plain = ItemStack(ModItems.TRANSFER_CARD).also { TransferCard.setTickInterval(it, 1); TransferCard.setMode(it, TransferCard.Companion.Mode.IMPORT); TransferCard.setFilterRules(it, listOf("minecraft:brick")) }
        val advanced = TransferChecks.card(TransferSettings(TransferMode.EXTRACT, interval = 1, entries = listOf(TransferSettings.Entry(ItemStackTemplate(Items.BRICK), 1))))
        for ((name, transfer) in listOf("a Transfer Card" to plain, "an Advanced Transfer Card" to advanced)) {
            net.storage.clearContent()
            me()!!.insert(bricks, 40, Actionable.MODULATE, source)
            val cache = NetworkInventoryCache.getOrCreate(level, net.origin)
            net.run(25)
            net.recount()
            val before = cache.count("minecraft:brick")
            (level.getBlockEntity(second) as NodeBlockEntity).setStack(Direction.UP, 0, transfer)
            net.runUntil(100) { net.storage.count(Items.BRICK) == 40 }
            val counted = cache.count("minecraft:brick")
            check("ae2 storage: what $name takes out of an ME network counts once", before == 40L && counted == 40L) { "$before before, $counted after" }
            check("ae2 storage: $name doesn't fill the ME network it empties", net.storage.count(Items.BRICK) == 40) { "${net.storage.count(Items.BRICK)} in the barrel" }
            (level.getBlockEntity(second) as NodeBlockEntity).setStack(Direction.UP, 0, ItemStack.EMPTY)
            me()!!.extract(bricks, 1000, Actionable.MODULATE, source)
        }
        net.storage.clearContent()
        for (pos in listOf(second.above(), second)) level.removeBlock(pos, false)
        first.setStack(Direction.UP, 0, card)
        net.run(5)
    }

    /** An ME network without a cell comes first, and what is moved can't go back where it was. */
    private fun fullNetwork(net: LiveNetwork, drive: BlockPos) {
        val level = net.level
        val inventory = (level.getBlockEntity(drive) as DriveBlockEntity).internalInventory
        val cells = List(2) { inventory.getStackInSlot(it).copy() }
        for (slot in 0..1) inventory.setItemDirect(slot, ItemStack.EMPTY)
        val (node, card) = meCard(net)
        node.setStack(Direction.UP, 0, card.copy().also { StorageCard.setPriority(it, 5) })
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("box")) })
        fun script(text: String) = ScriptChecks.script(net, text)
        val stores = level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        val barrelCard = stores.getStack(Direction.UP, 0).copy()
        place(level, net.targetPos, Blocks.FURNACE.defaultBlockState())
        net.run(5)
        for (barrel in listOf(true, false)) for (how in listOf("insert", "tryInsert")) {
            stores.setStack(Direction.UP, 0, if (barrel) barrelCard.copy() else ItemStack.EMPTY)
            net.storage.clearContent()
            net.target.setItem(2, ItemStack(Items.IRON_INGOT, 20))
            net.run(2)
            val out = script("print(network:$how(network:get('box'):find('minecraft:iron_ingot')))")
            check("ae2 storage: $how from a furnace past a full ME network ${if (barrel) "into a barrel" else "with no other storage"}",
                net.storage.count(Items.IRON_INGOT) == (if (barrel) 20 else 0) && net.target.count(Items.IRON_INGOT) == (if (barrel) 0 else 20)) {
                "${net.storage.count(Items.IRON_INGOT)} stored, ${net.target.count(Items.IRON_INGOT)} in the furnace, printed $out"
            }
        }
        net.target.clearContent()

        // A cauldron behind two cards has room for one bucket.
        level.removeBlock(net.storagePos, false)
        for ((how, moves) in listOf("insert" to 0, "tryInsert" to 1000)) {
            place(level, net.storagePos, Blocks.CAULDRON.defaultBlockState())
            for (slot in 0..1) stores.setStack(Direction.UP, slot, ItemStack(ModItems.STORAGE_CARD))
            level.removeBlock(net.targetPos, false)
            val tank = TestTanks.place(level, net.targetPos)
            with(TestTanks) {
                tank.put(0, Fluids.WATER, 2000)
                tank.takes = false
                net.run(2)
                val out = script("print(network:$how(network:get('box'):find('\$fluid:minecraft:water')))")
                val filled = level.getBlockState(net.storagePos).`is`(Blocks.WATER_CAULDRON)
                check("ae2 storage: $how of two buckets into a cauldron behind two cards", tank.count(Fluids.WATER) == 2000 - moves && filled == (moves > 0)) { "${tank.count(Fluids.WATER)} left, filled $filled, printed $out" }
            }
            level.removeBlock(net.storagePos, false)
        }
        stores.setStack(Direction.UP, 1, ItemStack.EMPTY)
        fluidFromTwoTanks(net, stores, ::script)
        place(level, net.storagePos, Blocks.BARREL.defaultBlockState())
        place(level, net.targetPos, Blocks.BARREL.defaultBlockState())
        stores.setStack(Direction.UP, 0, barrelCard)
        node.setStack(Direction.UP, 0, card)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        for (slot in 0..1) inventory.setItemDirect(slot, cells[slot])
        net.run(5)
    }

    /** Two tanks on the red channel into a cauldron, which only takes a whole bucket, and with [room] a tank before it.
     *  A full ME network is on the white channel too. */
    private fun fluidFromTwoTanks(net: LiveNetwork, stores: NodeBlockEntity, script: (String) -> List<String>) {
        val level = net.level
        val east = net.origin.east()
        val red = listOf(east.below() to Direction.DOWN, east.north() to Direction.NORTH)
        fun card(color: DyeColor?, priority: Int) = ItemStack(ModItems.STORAGE_CARD).also { if (color != null) CardChannel.set(it, color); StorageCard.setPriority(it, priority) }
        for ((_, side) in red) stores.setStack(side, 0, card(DyeColor.RED, 0))
        net.node.setStack(Direction.UP, 0, card(null, 3))
        with(TestTanks) {
            for ((how, each, room) in listOf(Triple("insert", 500, 0), Triple("tryInsert", 500, 0), Triple("insert", 750, 500), Triple("insert", 750, 400))) {
                for ((pos, _) in red) level.removeBlock(pos, false)
                val tanks = red.map { (pos, _) -> place(level, pos).also { it.put(0, Fluids.LAVA, each) } }
                level.removeBlock(net.targetPos, false)
                val tank = place(level, net.targetPos, capacity = maxOf(room / 2, 1)) // each of its two compartments
                tank.takes = room > 0
                level.removeBlock(net.storagePos, false)
                place(level, net.storagePos, Blocks.CAULDRON.defaultBlockState())
                stores.setStack(Direction.UP, 0, card(null, 0))
                net.run(2)
                val out = script("print(network:channel('white'):$how(network:channel('red'):find('\$fluid:minecraft:lava')))")
                val fits = each * 2 <= room + 1000
                val left = tanks.sumOf { it.count(Fluids.LAVA) }
                val filled = level.getBlockState(net.storagePos).`is`(Blocks.LAVA_CAULDRON)
                check("ae2 storage: $how of $each mB from each of two tanks into a cauldron and $room mB of room", filled == fits && left == (if (fits) 0 else each * 2) &&
                    tank.count(Fluids.LAVA) == (if (fits) room else 0)) { "$left left, cauldron $filled, ${tank.count(Fluids.LAVA)} in the tank, printed $out" }
            }
            // Out of a cauldron, which only gives a whole bucket, into two tanks with room for half of one.
            val (meNode, meCard) = meCard(net)
            for (among in listOf(DyeColor.WHITE, DyeColor.RED)) for (extra in listOf(0, 500)) for (how in listOf("insert", "tryInsert")) {
                meNode.setStack(Direction.UP, 0, meCard.copy().also { CardChannel.set(it, among) })
                for (pos in red.map { it.first } + net.targetPos + net.storagePos) level.removeBlock(pos, false)
                val source = place(level, red[0].first)
                source.put(0, Fluids.LAVA, extra)
                source.takes = false
                place(level, red[1].first, Blocks.LAVA_CAULDRON.defaultBlockState())
                val targets = listOf(place(level, net.targetPos, capacity = (500 + extra) / 2), place(level, net.storagePos, capacity = 250))
                stores.setStack(Direction.UP, 0, card(null, 0))
                net.run(2)
                val out = script("print(network:channel('white'):$how(network:channel('red'):find('\$fluid:minecraft:lava')))")
                check("ae2 storage: $how from a cauldron and a tank with $extra mB into two tanks${if (among == DyeColor.RED) ", from beside an ME network" else ""}", targets.map { it.count(Fluids.LAVA) } == listOf(500 + extra, 500) &&
                    source.count(Fluids.LAVA) == 0 && level.getBlockState(red[1].first).`is`(Blocks.CAULDRON)) { "${targets.map { it.count(Fluids.LAVA) }}, printed $out" }
            }
            meNode.setStack(Direction.UP, 0, meCard)
            // A tank that takes less than it said, so it all goes back.
            for ((pos, _) in red) level.removeBlock(pos, false)
            val tanks = red.map { (pos, _) -> place(level, pos).also { it.put(0, Fluids.LAVA, 750) } }
            level.removeBlock(net.targetPos, false)
            level.removeBlock(net.storagePos, false)
            val first = place(level, net.targetPos)
            val second = place(level, net.storagePos, capacity = 1000)
            stores.setStack(Direction.UP, 0, card(null, 5))
            second.takesLater = 0
            net.run(2)
            val out = script("print(network:channel('white'):insert(network:channel('red'):find('\$fluid:minecraft:lava')))")
            val sum = (tanks + first + second).sumOf { it.count(Fluids.LAVA) }
            check("ae2 storage: an insert that falls short keeps every drop", sum == 1500 && out.none { "error" in it.lowercase() }) { "$sum, printed $out" }
        }
        for ((pos, side) in red) { stores.setStack(side, 0, ItemStack.EMPTY); level.removeBlock(pos, false) }
        level.removeBlock(net.storagePos, false)
        level.removeBlock(net.targetPos, false)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
    }

    /** A tank with a Storage Card that a Storage Bus of the ME network is on as well, so it is there twice. */
    private fun tankTwice(net: LiveNetwork, drive: BlockPos) {
        val level = net.level
        val inventory = (level.getBlockEntity(drive) as DriveBlockEntity).internalInventory
        val cells = List(2) { inventory.getStackInSlot(it).copy() }
        for (slot in 0..1) inventory.setItemDirect(slot, ItemStack.EMPTY)
        val bus = drive.below().east()
        for ((id, side) in listOf("fluix_glass_cable" to null, "storage_bus" to Direction.NORTH)) {
            @Suppress("UNCHECKED_CAST")
            PartHelper.setPart(level, bus, side, null, BuiltInRegistries.ITEM.getValue(Identifier.parse("ae2:$id")) as IPartItem<IPart>)
        }
        val source = IActionSource.empty()
        val lava = AEFluidKey.of(Fluids.LAVA)
        fun me() = level.getCapability(AECapabilities.ME_STORAGE, drive.below(), Direction.DOWN)
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("box")) })
        fun cauldron(pos: BlockPos) = if (level.getBlockState(pos).`is`(Blocks.LAVA_CAULDRON)) 1000 else 0
        with(TestTanks) {
            // The bus doesn't notice one that is replaced within a tick.
            level.removeBlock(net.storagePos, false)
            val stored = place(level, net.storagePos, capacity = 500) // each of its two compartments
            fun ready(lavaIn: Int, gives: Boolean): Boolean {
                stored.empty()
                stored.put(0, Fluids.LAVA, lavaIn)
                stored.takes = !gives
                return net.runUntil(200) { me()?.extract(lava, 1000, Actionable.SIMULATE, source) == 500L && me()?.insert(lava, 1000, Actionable.SIMULATE, source) == (if (gives) 0L else 500L) }
            }
            for (into in listOf("a cauldron", "a tank")) for (how in listOf("insert", "tryInsert")) {
                level.removeBlock(net.targetPos, false)
                val target = if (into == "a tank") place(level, net.targetPos) else null
                if (target == null) place(level, net.targetPos, Blocks.CAULDRON.defaultBlockState())
                val seen = ready(500, gives = true)
                net.run(25)
                val out = ScriptChecks.script(net, "print(network:get('box'):$how(network:find('\$fluid:minecraft:lava')))")
                val sum = stored.count(Fluids.LAVA) + (target?.count(Fluids.LAVA) ?: cauldron(net.targetPos))
                check("ae2 storage: $how into $into from a tank that is in storage twice loses nothing", seen && sum == 500) { "$sum of 500, seen $seen, ${me()?.availableStacks?.map { "${it.key} ${it.longValue}" }}, printed $out" }
            }
            for (from in listOf("a cauldron", "a tank")) for (how in listOf("insert", "tryInsert")) {
                level.removeBlock(net.targetPos, false)
                val box = if (from == "a tank") place(level, net.targetPos).also { it.put(0, Fluids.LAVA, 1000); it.takes = false } else null
                if (box == null) place(level, net.targetPos, Blocks.LAVA_CAULDRON.defaultBlockState())
                val seen = ready(500, gives = false)
                net.run(25)
                val out = ScriptChecks.script(net, "print(network:$how(network:get('box'):find('\$fluid:minecraft:lava')))")
                val sum = stored.count(Fluids.LAVA) + (box?.count(Fluids.LAVA) ?: cauldron(net.targetPos))
                check("ae2 storage: $how from $from into a tank that is in storage twice loses nothing", seen && sum == 1500) { "$sum of 1500, seen $seen, room ${me()?.insert(lava, 1000, Actionable.SIMULATE, source)}, printed $out" }
            }
        }
        for (pos in listOf(bus, net.storagePos, net.targetPos)) level.removeBlock(pos, false)
        place(level, net.storagePos, Blocks.BARREL.defaultBlockState())
        place(level, net.targetPos, Blocks.BARREL.defaultBlockState())
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        for (slot in 0..1) inventory.setItemDirect(slot, cells[slot])
        net.run(5)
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
