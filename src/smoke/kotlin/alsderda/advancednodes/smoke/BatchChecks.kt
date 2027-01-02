@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
package alsderda.advancednodes.smoke

import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.handler.ParallelMode
import alsderda.advancednodes.handler.RefillMode
import alsderda.advancednodes.mixin.SchedulerImplAccessor
import alsderda.advancednodes.network.AnNetwork
import alsderda.advancednodes.network.SetWorkInBatchesPayload
import alsderda.advancednodes.policy.worksInBatches
import alsderda.advancednodes.policy.SharedTimeout
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.screen.AdvancedHandlerMenu
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.ProcessingHandlerBlock
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.MultiProcessingHandlerBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity.ProcessingApiInfo
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.StorageCard
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.MultiProcessingHandlerMenu
import damien.nodeworks.screen.ProcessingHandlerMenu
import damien.nodeworks.script.RecipeIngredient
import damien.nodeworks.script.ResumeScheduler
import damien.nodeworks.script.cpu.BlockProcessingHandler
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.neoforged.neoforge.common.util.FakePlayerFactory

/** Work in Batches of the Handlers, sending into real blocks behind real cards. */
internal object BatchChecks {
    private const val KEY = "advanced_nodes_work_in_batches"
    private val INPUTS = listOf(Direction.NORTH, Direction.SOUTH, Direction.EAST)

    fun run(level: ServerLevel, pos: BlockPos) {
        for (block in listOf(ModBlocks.PROCESSING_HANDLER, ModBlocks.MULTI_PROCESSING_HANDLER, AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER)) {
            val name = block.name.string
            SmokeScenarios.place(level, pos, block.defaultBlockState().setValue(ProcessingHandlerBlock.FACING, Direction.EAST))
            setting(level, pos, name)
            val advanced = AdvancedHandler.of(handler(level, pos))
            advanced?.setDistributed(false)
            sending(level, pos, name)
            if (advanced != null) distributed(level, pos, advanced)
            level.removeBlock(pos, false)
        }
    }

    private fun distributed(level: ServerLevel, pos: BlockPos, handler: AdvancedHandler) = Machines(level, pos).use { machines ->
        val pots = List(2) { Blocks.DECORATED_POT }
        for (mode in ParallelMode.entries) {
            handler.setParallelMode(mode)
            for (spread in listOf(false, true)) {
                handler.setDistributed(spread)
                val sent = machines.send(pots, 100, Items.COBBLESTONE to 1)
                val counts = sent.items.map { it[Items.COBBLESTONE] ?: 0 }.sorted()
                val expected = if (spread) listOf(50, 50) else listOf(36, 64)
                check("Parallel $mode, Distributed $spread sends 100 batches as $expected", sent.sent == 100L && counts == expected) { sent }
            }
        }
        handler.setParallelMode(ParallelMode.PER_INPUT_CARD)
        handler.entity.worksInBatches = false
        val split = machines.send(pots, 1, Items.COBBLESTONE to 1, Items.DIRT to 1)
        check("Per Card allows separate ingredients with Work in Batches off", split.sent == 1L && split.items.all { it.size == 1 }) { split }
        handler.entity.worksInBatches = true
        handler.setParallelMode(ParallelMode.ON)
        handler.setDistributed(true)
        fun send() = machines.send(List(2) { Blocks.BARREL }, 40, Items.COBBLESTONE to 1, Items.DIRT to 1)
        var got = send()
        check("Distributed in batches: batches are spread", got.items == List(2) { mapOf(Items.COBBLESTONE to 20, Items.DIRT to 20) }) { got }
        handler.entity.worksInBatches = false
        got = send()
        check("Distributed not in batches: nothing is spread", got.items == listOf(mapOf(Items.COBBLESTONE to 40, Items.DIRT to 40), emptyMap())) { got }
    }

    private fun handler(level: ServerLevel, pos: BlockPos) = level.getBlockEntity(pos) as ProcessingHandlerBlockEntity

    private fun setting(level: ServerLevel, pos: BlockPos, name: String) {
        fun handler() = handler(level, pos)
        fun load(tag: net.minecraft.nbt.CompoundTag) =
            BlockEntity.loadStatic(pos, level.getBlockState(pos), tag, level.registryAccess()) as ProcessingHandlerBlockEntity
        check("a new $name works in batches", handler().worksInBatches)
        val saved = handler().saveWithFullMetadata(level.registryAccess())
        check("$name: the setting is kept", load(saved).worksInBatches)
        // As a world from before the setting has it.
        saved.remove(KEY)
        val advanced = AdvancedHandler.of(handler())
        check("a $name from before the setting keeps its routing", load(saved).worksInBatches == (advanced != null))
        handler().worksInBatches = false
        check("$name: off is kept too", !load(handler().saveWithFullMetadata(level.registryAccess())).worksInBatches)
        check("$name: clients get the setting", !handler().getUpdateTag(level.registryAccess()).getBooleanOr(KEY, true))

        if (advanced != null) {
            check("a new $name refills empty machines", advanced.refill == RefillMode.EMPTY)
            advanced.setRefill(RefillMode.HALF)
            check("$name: Refill is kept", AdvancedHandler.of(load(handler().saveWithFullMetadata(level.registryAccess())))!!.refill == RefillMode.HALF)
            advanced.setRefill(RefillMode.EMPTY)
            check("Shared Timeout is off on a new $name", !advanced.sharedTimeout)
            advanced.setSharedTimeout(true)
            check("$name: Shared Timeout is kept", AdvancedHandler.of(load(handler().saveWithFullMetadata(level.registryAccess())))!!.sharedTimeout)
            val original = advanced.parallelMode
            for (mode in ParallelMode.entries) {
                advanced.setParallelMode(mode)
                check("$name: Shared Timeout follows Parallel $mode", SharedTimeout.isOn(handler()) == (mode != ParallelMode.OFF))
            }
            advanced.setParallelMode(original)
            advanced.setSharedTimeout(false)
        }

        val player = FakePlayerFactory.getMinecraft(level)
        val at = player.position()
        player.setPos(pos.x + 0.5, pos.y + 1.0, pos.z + 0.5)
        AnNetwork.setWorkInBatches(player, SetWorkInBatchesPayload(7, true))
        check("$name: without its screen the setting can't be changed", !handler().worksInBatches)
        player.containerMenu = advanced?.let { AdvancedHandlerMenu(7, pos, it) }
            ?: (handler() as? MultiProcessingHandlerBlockEntity)?.let { MultiProcessingHandlerMenu.createServer(7, player.inventory, it) }
            ?: ProcessingHandlerMenu.createServer(7, player.inventory, handler())
        AnNetwork.setWorkInBatches(player, SetWorkInBatchesPayload(6, true))
        check("$name: nor from another screen", !handler().worksInBatches)
        AnNetwork.setWorkInBatches(player, SetWorkInBatchesPayload(7, true))
        check("$name: its screen changes the setting", handler().worksInBatches)
        player.containerMenu = player.inventoryMenu
        player.setPos(at)
    }

    private fun sending(level: ServerLevel, pos: BlockPos, name: String) = Machines(level, pos).use { machines ->
        val handler = handler(level, pos)
        val cobble = Items.COBBLESTONE to 1
        val dirt = Items.DIRT to 1
        val pots = listOf(Blocks.DECORATED_POT, Blocks.DECORATED_POT)
        val barrels = List(2) { Blocks.BARREL }
        val pearl = Items.ENDER_PEARL to 1
        // Three free slots stand for a machine with three inputs.
        val hoppers = List(2) { Blocks.HOPPER }
        val one = mapOf(Items.COBBLESTONE to 1, Items.DIRT to 1, Items.ENDER_PEARL to 1)
        val apart = listOf(mapOf(Items.COBBLESTONE to 1), mapOf(Items.DIRT to 1))
        val onlyTheirs: (Int, ItemStack) -> Unit = { i, card ->
            StorageCard.setFilterRules(card, listOf(if (i == 0) "minecraft:cobblestone" else "minecraft:dirt"))
        }
        val onlyCobble: (Int, ItemStack) -> Unit = { i, card ->
            if (i == 0) {
                StorageCard.setPriority(card, 10)
                StorageCard.setFilterRules(card, listOf("minecraft:cobblestone"))
            }
        }

        handler.worksInBatches = true
        var got = machines.send(pots, 1, cobble, dirt)
        check("$name in batches: no batch is split over two blocks", got.sent == 0L && got.items.all { it.isEmpty() }) { got }
        got = machines.send(pots, 14, Items.COBBLESTONE to 9)
        check("$name in batches: only whole batches go into a block", got.sent == 14L && got.items == listOf(mapOf(Items.COBBLESTONE to 63), mapOf(Items.COBBLESTONE to 63))) { got }
        got = machines.send(barrels, 40, cobble, dirt)
        check("$name in batches: the first machine is filled first", got.items == listOf(mapOf(Items.COBBLESTONE to 40, Items.DIRT to 40), emptyMap())) { got }

        got = machines.send(pots, 1, cobble, dirt, card = onlyTheirs)
        check("$name in batches: without a block that has cards for all, each ingredient goes to its card", got.sent == 1L && got.items == apart) { got }
        got = machines.send(hoppers, 1, cobble, dirt, pearl, taken = listOf(4, 2))
        check("$name in batches: a machine without room for all of a batch is skipped", got.sent == 1L && got.items == listOf(emptyMap(), one)) { got }
        got = machines.send(hoppers, 64, cobble, dirt, pearl, taken = listOf(2, 2))
        check("$name in batches: machines get equal parts of unequal stacks", got.sent == 32L && got.items.all { it == one.mapValues { 16 } }) { got }

        handler.worksInBatches = false
        got = machines.send(hoppers, 1, cobble, dirt, pearl, taken = listOf(4, 2))
        check("$name not in batches: a batch can be split over machines", got.sent == 1L && got.items == listOf(mapOf(Items.COBBLESTONE to 1), mapOf(Items.DIRT to 1, Items.ENDER_PEARL to 1))) { got }
        got = machines.send(pots, 1, cobble, dirt)
        check("$name not in batches: each ingredient gets its own block", got.sent == 1L && got.items == apart) { got }
        got = machines.send(barrels, 40, cobble, dirt, card = onlyCobble)
        check("$name not in batches: a filtered card with a higher priority gets its item", got.items == listOf(mapOf(Items.COBBLESTONE to 40), mapOf(Items.DIRT to 40))) { got }
        got = machines.send(barrels, 40, cobble, dirt)
        check("$name not in batches: the first machine is filled first", got.items == listOf(mapOf(Items.COBBLESTONE to 40, Items.DIRT to 40), emptyMap())) { got }
        handler.worksInBatches = true
    }

    private data class Sent(val sent: Long, val items: List<Map<Item, Int>>, val result: Any)

    /** Blocks around a Node in front of the Handler at [pos], and a CPU to send from. */
    private class Machines(private val level: ServerLevel, private val pos: BlockPos) : AutoCloseable {
        private val front = pos.east()
        private val cpuPos = pos.west(2)
        private var id = 0

        init {
            SmokeScenarios.place(level, cpuPos, ModBlocks.CRAFTING_CORE.defaultBlockState())
        }

        /** [taken]: how many slots of each block hold something else already. */
        fun send(
            blocks: List<Block>, batches: Long, vararg inputs: Pair<Item, Int>,
            taken: List<Int> = emptyList(), card: (Int, ItemStack) -> Unit = { _, _ -> },
        ): Sent {
            clear()
            SmokeScenarios.place(level, front, ModBlocks.NODE.defaultBlockState())
            val node = level.getBlockEntity(front) as NodeBlockEntity
            val sides = INPUTS.take(blocks.size)
            for ((i, side) in (sides + Direction.UP).withIndex()) {
                SmokeScenarios.place(level, front.relative(side), (blocks.getOrNull(i) ?: Blocks.BARREL).defaultBlockState())
                val box = level.getBlockEntity(front.relative(side)) as Container
                repeat(taken.getOrElse(i) { 0 }) { box.setItem(it, ItemStack(Items.STICK, 64)) }
                val storage = ItemStack(ModItems.STORAGE_CARD)
                CardChannel.set(storage, if (side == Direction.UP) DyeColor.RED else DyeColor.BLUE)
                if (side != Direction.UP) card(i, storage)
                node.setStack(side, 0, storage)
            }
            val cpu = level.getBlockEntity(cpuPos) as CraftingCoreBlockEntity
            for ((item, count) in inputs) cpu.addToBufferForced(ItemStack(item), count * batches, false)
            val api = ProcessingApiInfo("batches_${id++}", inputs.map { (item, count) -> RecipeIngredient(ItemStack(item), count) }, listOf(RecipeIngredient(ItemStack(Items.STONE), 1)), 200)
            val scheduler = ResumeScheduler.scheduler
            @Suppress("CAST_NEVER_SUCCEEDS")
            fun jobs() = (scheduler as Any as SchedulerImplAccessor).advancedNodesPendingJobs().toList()
            val others = jobs()
            val call = BlockProcessingHandler.invokeBatches(cpu, level, api, handler(level, pos), batches, id, api.inputs, emptyList())
            for (job in jobs() - others.toSet()) if (scheduler.removePendingJob(job)) job.onComplete?.invoke(false)
            for ((item, _) in inputs) cpu.removeFromBuffer(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString(), Long.MAX_VALUE)
            return Sent(call.batches, sides.map { side ->
                val box = level.getBlockEntity(front.relative(side)) as Container
                inputs.associate { (item, _) -> item to box.countItem(item) }.filterValues { it > 0 }
            }, call.result)
        }

        private fun clear() {
            for (side in INPUTS + Direction.UP) {
                (level.getBlockEntity(front.relative(side)) as? Container)?.clearContent()
                level.removeBlock(front.relative(side), false)
            }
            level.removeBlock(front, false)
        }

        override fun close() {
            clear()
            level.removeBlock(cpuPos, false)
        }
    }
}
