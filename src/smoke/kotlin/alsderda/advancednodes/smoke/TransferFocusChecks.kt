package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.node.AdvancedNodeBlockEntity
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.StorageCard
import damien.nodeworks.registry.ModItems
import damien.nodeworks.script.ServerPolicy
import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.ProblemReporter
import net.minecraft.world.Container
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.storage.TagValueInput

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
        TransferChecks.withMoveTime {
            for (way in Way.entries) firstRun(net, way)
            stock(net)
        }
        for (way in Way.entries) for (micros in listOf(1, 100)) {
            val name = "${way.name.lowercase()} with $micros µs a tick"
            TransferChecks.withMoveTime(searchMicros = micros) {
                amongRefused(net, way, name)
                withLimit(63) { besideOthers(net, way, name) }
                sharedRoom(net, way, name)
                atAnInterval(net, way, name)
            }
        }
        TransferChecks.withMoveTime(searchMicros = 1) {
            withLimit(63) { mixedInterval(net) }
            withLimit(17) { for (way in Way.entries) interrupted(net, way) }
            trickle(net)
            exactInterval(net)
        }
        slowTarget(net)
        for (way in listOf(Way.EXTRACT, Way.ROUND_ROBIN)) {
            TransferChecks.withMoveTime { fullCards(net, way, "${way.name.lowercase()} with enough time", 390) }
            // It takes a few ticks to ask them all, and must go on where it stopped.
            TransferChecks.withMoveTime(searchMicros = 1) { fullCards(net, way, "${way.name.lowercase()} with 1 µs a tick", 60) }
        }
        TransferChecks.withMoveTime {
            withLimit(100) {
                largeSource(net, 300)
                largeSource(net, 1500)
            }
        }
        TransferChecks.withMoveTime(searchMicros = 1) { interruptedStock(net) }
        fullList(net)
        net.clear()
    }

    /** A wall of full drawers with a rule for each, where only the last one has room. */
    private fun fullList(net: LiveNetwork) {
        val items = others(net.level, 600)
        val listed = items.take(TransferSettings.MAX_RULES - 1)
        val rules = listed.map { TransferSettings.Entry(ItemStackTemplate(it), 64) } + TransferSettings.Entry(ItemStackTemplate(Items.COAL), 64)
        for (mode in listOf(TransferMode.INSERT, TransferMode.STOCK)) {
            net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
            net.level.removeBlock(net.targetPos, false)
            net.level.removeBlock(net.storagePos, false)
            val from = TestInventories.place(net.level, net.storagePos, TestInventories.Inventory(slots = 601))
            val to = TestInventories.place(net.level, net.targetPos, TestInventories.Inventory(slots = TransferSettings.MAX_RULES))
            items.forEachIndexed { i, item -> from.put(i, item, 1) }
            from.put(600, Items.COAL, 24)
            listed.forEachIndexed { i, item -> to.put(i, item, item.defaultMaxStackSize) }
            to.put(listed.size, Items.COAL, 40)
            net.run(30)
            net.recount()
            net.node.setStack(Direction.UP, 0, TransferChecks.card(TransferSettings(mode, interval = 1, entries = rules)))
            val done = net.runUntil(400) { to.count(Items.COAL) == 64 }
            check("${mode.name.lowercase()} gets to the last rule of a full list", done) { to.count(Items.COAL) }
        }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        sentToClients(net, rules)
    }

    /** Clients refuse a block with too much data, and could no longer load the chunk. */
    private fun sentToClients(net: LiveNetwork, rules: List<TransferSettings.Entry>) {
        val registries = net.level.registryAccess()
        val card = TransferChecks.card(TransferSettings(entries = rules)).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("drawers")) }
        for (i in 0 until NodeBlockEntity.TOTAL_SLOTS) net.node.setItem(i, card.copy())
        fun received(tag: CompoundTag) = runCatching { FriendlyByteBuf(Unpooled.buffer()).writeNbt(tag).readNbt() }.getOrNull()
        check("a node full of long lists is too much for a client", received(net.node.saveWithoutMetadata(registries)) == null)
        val sent = received(net.node.getUpdateTag(registries))
        check("so it is sent without them", sent != null)
        val atClient = AdvancedNodeBlockEntity(net.nodePos, net.node.blockState)
        if (sent != null) atClient.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, registries, sent))
        check("but with every card and its name", Direction.entries.all { side ->
            atClient.getCards(side).let { cards -> cards.size == NodeBlockEntity.SLOTS_PER_SIDE && cards.all { it.alias == "drawers" } }
        })
        check("the node itself keeps the rules", (0 until NodeBlockEntity.TOTAL_SLOTS).all { TransferSettings.of(net.node.getItem(it)).entries == rules })
        for (i in 0 until NodeBlockEntity.TOTAL_SLOTS) net.node.setItem(i, ItemStack.EMPTY)
    }

    private fun interruptedStock(net: LiveNetwork) {
        val to = TestInventories.place(net.level, net.targetPos, TestInventories.Inventory(slots = 300))
        for (i in 0 until 299) to.put(i, Items.WOODEN_SWORD, 1)
        to.put(299, Items.COAL, 1)
        others(net.level, 6).forEachIndexed { i, item -> net.storage.setItem(i, ItemStack(item)) }
        net.storage.setItem(6, ItemStack(Items.COAL, 64))
        net.run(100)
        net.recount()
        net.node.setStack(Direction.UP, 0, TransferChecks.card(TransferSettings(
            TransferMode.STOCK, interval = 1, entries = listOf(TransferSettings.Entry("minecraft:*", 301)),
        )))
        net.run(1)
        check("the stock search has not reached the coal yet", to.count(Items.COAL) == 1)
        to.put(299, Items.COAL, 2)
        net.run(40)
        check("stock respects a fill during a search", to.count(Items.COAL) == 2) {
            "${299 + to.count(Items.COAL)} of 301 items"
        }
        to.put(299, Items.COAL, 1)
        check("stock refills the gap once it opens again", net.runUntil(40) { to.count(Items.COAL) == 2 })
    }

    private fun withLimit(limit: Long, block: () -> Unit) {
        val before = ServerPolicy.current
        ServerPolicy.update(before.copy(maxItemsPerPresetRun = limit))
        try { block() } finally { ServerPolicy.update(before) }
    }

    private fun largeSource(net: LiveNetwork, size: Int) {
        net.level.removeBlock(net.targetPos, false)
        val source = TestInventories.place(net.level, net.targetPos, TestInventories.Inventory(slots = size))
        source.put(0, Items.COAL, 4)
        source.put(1, Items.IRON_INGOT, 64)
        source.put(2, Items.GOLD_INGOT, 64)
        source.put(size - 1, Items.IRON_INGOT, 64)
        net.start(Way.EXTRACT, interval = 100)
        net.runUntil(100) { !net.storage.isEmpty }
        if (size > 512) {
            check("a large source is scanned in slices", net.storage.count(Items.IRON_INGOT) == 0)
            net.run(10)
        }
        check("a $size-slot source switches after depletion and finishes the allowance on iron",
            net.storage.count(Items.COAL) == 4 && net.storage.count(Items.IRON_INGOT) == 96 && source.count(Items.GOLD_INGOT) == 64)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.storage.clearContent()
        net.level.removeBlock(net.targetPos, false)
        SmokeScenarios.place(net.level, net.targetPos, Blocks.BARREL.defaultBlockState())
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

    private fun interrupted(net: LiveNetwork, way: Way) {
        val (from, to) = net.ends(way)
        others(net.level, 24).forEachIndexed { index, item -> from.setItem(index, ItemStack(item)) }
        net.recount()
        net.start(way, interval = 100)
        net.runUntil(100) { !to.isEmpty }
        net.run(60)
        val left = (0 until from.containerSize).sumOf { from.getItem(it).count }
        check("$way continues a short search with only the unused allowance", left == 7) { "$left items left" }
        net.stop()
    }

    private fun trickle(net: LiveNetwork) {
        val node = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        val below = node.blockPos.below()
        SmokeScenarios.place(net.level, below, Blocks.BARREL.defaultBlockState())
        val second = net.level.getBlockEntity(below) as Container
        second.setItem(0, ItemStack(Items.IRON_INGOT, 1))
        node.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD).also { StorageCard.setPriority(it, -5) })
        fill(net, net.storage, net.target)
        net.target.setItem(0, ItemStack(Items.IRON_INGOT, 1))
        net.run(5)
        net.start(Way.INSERT)
        coalMoves(net, net.storage, net.target, 100)
        check("a steady supply of coal leaves time to reach the next Storage Card", net.target.count(Items.IRON_INGOT) == 2)
        net.stop()
        node.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        net.level.removeBlock(below, false)
    }

    private fun exactInterval(net: LiveNetwork) {
        val rules = listOf("minecraft:iron_ingot", "/minecraft:missing/", "/minecraft:coal/").map { TransferSettings.Entry(it, 1) }
        net.storage.setItem(26, ItemStack(Items.COAL, 64))
        net.node.setStack(Direction.UP, 0, TransferChecks.card(TransferSettings(TransferMode.INSERT, interval = 20, entries = rules)))
        val times = mutableListOf<Int>()
        repeat(200) { tick ->
            net.storage.setItem(0, ItemStack(Items.IRON_INGOT))
            net.storage.setItem(26, ItemStack(Items.COAL, 64))
            net.target.clearContent()
            net.recount()
            net.run(1)
            if (net.target.count(Items.IRON_INGOT) > 0) times += tick
        }
        check("a broad rule waking early respects the exact rule's interval",
            times.size >= 8 && times.zipWithNext().all { (a, b) -> b - a >= 20 }) { times }
        net.stop()
    }

    private fun slowTarget(net: LiveNetwork) {
        net.level.removeBlock(net.storagePos, false)
        val slow = TestInventories.place(net.level, net.storagePos, TestInventories.Inventory(slowMillis = 4))
        net.run(5)
        for (i in 0..5) net.target.setItem(i, ItemStack(Items.COAL, 64))
        net.start(Way.EXTRACT, interval = 100)
        check("the slow target accepts coal", net.runUntil(150) { slow.count(Items.COAL) > 0 })
        val first = slow.count(Items.COAL)
        net.run(10)
        check("a slow successful extract waits for the interval", slow.count(Items.COAL) == first)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.level.removeBlock(net.storagePos, false)
        SmokeScenarios.place(net.level, net.storagePos, Blocks.BARREL.defaultBlockState())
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
