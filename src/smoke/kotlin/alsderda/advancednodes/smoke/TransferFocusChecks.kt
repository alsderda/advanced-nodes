package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.StorageCard
import damien.nodeworks.registry.ModItems
import damien.nodeworks.script.ServerPolicy
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.Registries
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks

/** The Advanced Transfer Card only looks for another item when the current one stops moving. */
internal object TransferFocusChecks {
    private const val LAST = 26

    private enum class Way(val mode: TransferMode, val roundRobin: Boolean = false) {
        INSERT(TransferMode.INSERT), EXTRACT(TransferMode.EXTRACT), ROUND_ROBIN(TransferMode.EXTRACT, true);

        fun card(interval: Int = 1) = TransferChecks.card(TransferSettings(
            mode, interval = interval, roundRobin = roundRobin,
            entries = if (mode == TransferMode.INSERT) listOf(TransferSettings.Entry("minecraft:*", 1)) else emptyList(),
        ))
    }

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build(cpu = false)
        TransferChecks.inOneRun {
            for (way in Way.entries) firstRun(net, way)
            stock(net)
        }
        for (way in Way.entries) for (micros in listOf(1, 100)) {
            val name = "${way.name.lowercase()} with $micros µs a tick"
            slowly(micros) {
                amongRefused(net, way, name)
                withLimit(63) { besideOthers(net, way, name) }
                sharedRoom(net, way, name)
                atAnInterval(net, way, name)
            }
        }
        slowly(1) { withLimit(63) { mixedInterval(net) } }
        for (way in listOf(Way.EXTRACT, Way.ROUND_ROBIN)) {
            slowly(5000) { fullCards(net, way, "${way.name.lowercase()} with enough time", 390) }
            // It takes a few ticks to ask them all, and must go on where it stopped.
            slowly(1) { fullCards(net, way, "${way.name.lowercase()} with 1 µs a tick", 60) }
        }
        TransferChecks.inOneRun { withLimit(100) { largeSource(net) } }
        net.clear()
    }

    private fun withLimit(limit: Long, block: () -> Unit) {
        val before = ServerPolicy.current
        ServerPolicy.update(before.copy(maxItemsPerPresetRun = limit))
        try { block() } finally { ServerPolicy.update(before) }
    }

    private fun largeSource(net: LiveNetwork) {
        net.level.removeBlock(net.targetPos, false)
        val source = TestInventories.place(net.level, net.targetPos, TestInventories.Inventory(slots = 300))
        source.put(0, Items.COAL, 4)
        source.put(1, Items.IRON_INGOT, 64)
        source.put(2, Items.GOLD_INGOT, 64)
        source.put(299, Items.IRON_INGOT, 64)
        net.start(Way.EXTRACT)
        net.runUntil(100) { !net.storage.isEmpty }
        check("a large inventory switches after depletion and finishes the allowance on iron",
            net.storage.count(Items.COAL) == 4 && net.storage.count(Items.IRON_INGOT) == 96 && source.count(Items.GOLD_INGOT) == 64)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.level.removeBlock(net.targetPos, false)
        SmokeScenarios.place(net.level, net.targetPos, Blocks.BARREL.defaultBlockState())
    }

    fun slowly(micros: Int, block: () -> Unit) {
        val before = ServerPolicy.current
        ServerPolicy.update(before.copy(transferCardSearchMicrosPerTick = micros))
        try { block() } finally { ServerPolicy.update(before) }
    }

    /** Items other than those the checks move. */
    fun others(level: ServerLevel, count: Long): List<Item> = level.registryAccess().lookupOrThrow(Registries.ITEM).listElements().map { it.value() }
        .filter { it !in listOf(Items.AIR, Items.COAL, Items.DIRT, Items.IRON_INGOT) }.limit(count).toList()

    private fun LiveNetwork.ends(way: Way) = if (way.mode == TransferMode.INSERT) storage to target else target to storage

    private fun LiveNetwork.start(way: Way, interval: Int = 1) = node.setStack(Direction.UP, 0, way.card(interval))

    private fun LiveNetwork.stop() {
        node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        storage.clearContent()
        target.clearContent()
        run(2)
    }

    /** 24 items that don't fit, and coal, which has its own slot in [to]. */
    private fun fill(net: LiveNetwork, from: Container, to: Container) {
        others(net.level, 24).forEachIndexed { i, item -> from.setItem(i, ItemStack(item)) }
        from.setItem(24, ItemStack(Items.COAL, 64))
        for (i in 0 until LAST) to.setItem(i, ItemStack(Items.DIRT, 64))
        to.setItem(LAST, ItemStack(Items.COAL, 1))
    }

    /** Uses up the coal in [to] and refills it in [from] each tick. Returns in how many ticks some moved. */
    private fun coalMoves(net: LiveNetwork, from: Container, to: Container, ticks: Int, each: (Int) -> Unit = {}): Int = (0 until ticks).count { tick ->
        from.setItem(24, ItemStack(Items.COAL, 64))
        to.setItem(LAST, ItemStack(Items.COAL, 1))
        each(tick)
        net.recount()
        net.run(1)
        to.getItem(LAST).count > 1
    }

    private fun firstRun(net: LiveNetwork, way: Way) {
        val (from, to) = net.ends(way)
        from.setItem(0, ItemStack(Items.COAL, 64))
        from.setItem(1, ItemStack(Items.IRON_INGOT, 64))
        from.setItem(2, ItemStack(Items.COAL, 64))
        net.recount()
        net.start(way)
        net.runUntil(100) { !to.isEmpty }
        check("$way uses the spare allowance after the first item runs out",
            to.count(Items.COAL) == 128 && to.count(Items.IRON_INGOT) == 64 && from.isEmpty) {
            "moved ${to.count(Items.COAL)} coal and ${to.count(Items.IRON_INGOT)} iron"
        }
        net.stop()
    }

    private fun stock(net: LiveNetwork) {
        net.storage.setItem(0, ItemStack(Items.COAL, 64))
        net.storage.setItem(1, ItemStack(Items.IRON_INGOT, 64))
        net.storage.setItem(2, ItemStack(Items.COAL, 64))
        net.recount()
        net.node.setStack(Direction.UP, 0, TransferChecks.card(TransferSettings(
            TransferMode.STOCK, interval = 1, entries = listOf(TransferSettings.Entry("minecraft:*", 80)),
        )))
        net.run(20)
        check("stock keeps the first item up to its limit",
            net.target.count(Items.COAL) == 80 && net.storage.count(Items.IRON_INGOT) == 64)
        net.target.clearContent()
        net.runUntil(20) { !net.target.isEmpty }
        check("stock fills the rest after coal runs out",
            net.target.count(Items.COAL) == 48 && net.target.count(Items.IRON_INGOT) == 32)
        net.stop()
    }

    private fun amongRefused(net: LiveNetwork, way: Way, name: String) {
        val (from, to) = net.ends(way)
        fill(net, from, to)
        net.start(way)
        check("$name finds the item that fits", net.runUntil(200) { to.count(Items.COAL) == 64 })
        val moved = coalMoves(net, from, to, 200)
        check("$name goes on with the item that moves", moved >= 195) { "$moved in 200 ticks" }

        from.setItem(24, ItemStack(Items.IRON_INGOT, 5))
        to.setItem(LAST, ItemStack.EMPTY)
        to.setItem(0, ItemStack(Items.IRON_INGOT, 1))
        net.recount()
        check("$name looks for others after it", net.runUntil(700) { to.count(Items.IRON_INGOT) == 6 }) { to.count(Items.IRON_INGOT) }
        net.stop()
    }

    private fun besideOthers(net: LiveNetwork, way: Way, name: String) {
        val (from, to) = net.ends(way)
        fill(net, from, to)
        to.setItem(0, ItemStack(Items.IRON_INGOT, 1))
        net.start(way)
        net.runUntil(200) { to.count(Items.COAL) == 64 }
        val moved = coalMoves(net, from, to, 400) { if (it % 10 == 0) from.setItem(25, ItemStack(Items.IRON_INGOT, from.getItem(25).count + 1)) }
        val iron = to.count(Items.IRON_INGOT) - 1
        check("$name leaves iron alone while coal moves", moved >= 390 && iron == 0) { "coal in $moved of 400 ticks, $iron of 40 iron" }
        // Coal is still in the source, but its slot in the destination is now full.
        check("$name switches when coal no longer fits", net.runUntil(200) { to.count(Items.IRON_INGOT) == 41 }) { to.count(Items.IRON_INGOT) }
        net.stop()
    }

    /** Coal that never runs out, and only one slot for everything. */
    private fun sharedRoom(net: LiveNetwork, way: Way, name: String) {
        val (from, to) = net.ends(way)
        val others = others(net.level, 24)
        for (i in 0 until LAST) to.setItem(i, ItemStack(Items.DIRT, 64))
        from.setItem(0, ItemStack(Items.COAL, 64))
        net.start(way)
        net.runUntil(200) { to.count(Items.COAL) == 64 }
        others.forEachIndexed { i, item -> from.setItem(i + 1, ItemStack(item)) }
        val coal = (0 until 200).count {
            to.setItem(LAST, ItemStack.EMPTY)
            from.setItem(0, ItemStack(Items.COAL, 64))
            net.recount()
            net.run(1)
            to.getItem(LAST).item == Items.COAL
        }
        check("$name keeps the shared slot for coal", coal >= 195 && others.indices.all { !from.getItem(it + 1).isEmpty }) { "$coal times coal" }
        net.stop()
    }

    /** A search that takes longer than the interval doesn't hold up what moves. */
    private fun atAnInterval(net: LiveNetwork, way: Way, name: String) {
        val (from, to) = net.ends(way)
        fill(net, from, to)
        net.start(way, interval = 10)
        net.runUntil(400) { to.count(Items.COAL) == 64 }
        val moved = coalMoves(net, from, to, 400)
        check("$name moves the item at the interval", moved in 38..42) { "$moved in 400 ticks" }
        net.stop()
    }

    private fun mixedInterval(net: LiveNetwork) {
        fill(net, net.storage, net.target)
        val rules = listOf(TransferSettings.Entry("/minecraft:missing/", 1), TransferSettings.Entry("/minecraft:coal/", 1))
        net.node.setStack(Direction.UP, 0, TransferChecks.card(TransferSettings(TransferMode.INSERT, interval = 10, entries = rules)))
        check("mixed rules find coal", net.runUntil(200) { net.target.count(Items.COAL) == 64 })
        val moves = coalMoves(net, net.storage, net.target, 400)
        check("a long search on another rule preserves the coal interval", moves in 38..42) { "$moves in 400 ticks" }
        net.stop()
    }

    /** 27 Storage Cards on full barrels, and one with room. */
    private fun fullCards(net: LiveNetwork, way: Way, name: String, least: Int) {
        val node = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        val sides = listOf(Direction.DOWN, Direction.NORTH, Direction.SOUTH)
        for (side in sides) {
            val at = node.blockPos.relative(side)
            SmokeScenarios.place(net.level, at, Blocks.BARREL.defaultBlockState())
            val barrel = net.level.getBlockEntity(at) as Container
            for (i in 0 until barrel.containerSize) barrel.setItem(i, ItemStack(Items.DIRT, 64))
            for (slot in 0 until NodeBlockEntity.SLOTS_PER_SIDE) node.setStack(side, slot, ItemStack(ModItems.STORAGE_CARD).also { StorageCard.setPriority(it, 5) })
        }
        net.run(5)
        fill(net, net.target, net.storage)
        net.start(way)
        check("$name finds the Storage Card with room", net.runUntil(3000) { net.storage.count(Items.COAL) == 64 })
        val moved = coalMoves(net, net.target, net.storage, 400)
        check("$name gets past Storage Cards that are full", moved >= least) { "$moved in 400 ticks" }
        net.stop()
        for (side in sides) {
            for (slot in 0 until NodeBlockEntity.SLOTS_PER_SIDE) node.setStack(side, slot, ItemStack.EMPTY)
            (net.level.getBlockEntity(node.blockPos.relative(side)) as Container).clearContent()
            net.level.removeBlock(node.blockPos.relative(side), false)
        }
        net.run(5)
    }
}
