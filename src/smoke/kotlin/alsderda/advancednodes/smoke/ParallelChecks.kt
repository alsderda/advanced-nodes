@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.handler.ParallelMode
import alsderda.advancednodes.mixin.SchedulerImplAccessor
import alsderda.advancednodes.policy.CardClaims
import alsderda.advancednodes.policy.worksInBatches
import alsderda.advancednodes.registry.AnBlocks
import damien.nodeworks.block.ProcessingHandlerBlock
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity.ProcessingApiInfo
import damien.nodeworks.card.CardChannel
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.script.RecipeIngredient
import damien.nodeworks.script.ResumeScheduler
import damien.nodeworks.script.SchedulerImpl
import damien.nodeworks.script.cpu.BlockProcessingHandler
import damien.nodeworks.script.cpu.BlockProcessingHandler.InvokeResult
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.ProblemReporter
import net.minecraft.world.Container
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.level.storage.TagValueInput

/** Three blue input cards and one shared red output. Barrels have ample room, so
 * only the handler's parallel policy can stop a fourth one-batch recipe. */
internal object ParallelChecks {
    fun run(level: ServerLevel, pos: BlockPos): List<Int> {
        val front = pos.east()
        val inputs = listOf(Direction.NORTH, Direction.SOUTH, Direction.EAST)
        val sides = inputs + Direction.UP
        val cpuPos = pos.west(2)
        val scheduler = ResumeScheduler.scheduler
        @Suppress("CAST_NEVER_SUCCEEDS")
        val pending = (scheduler as Any as SchedulerImplAccessor).advancedNodesPendingJobs()
        val jobs = mutableListOf<SchedulerImpl.PendingJob>()
        fun cancel(job: SchedulerImpl.PendingJob) {
            if (scheduler.removePendingJob(job)) job.onComplete?.invoke(false)
        }
        try {
            level.setBlockAndUpdate(pos, AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER.defaultBlockState()
                .setValue(ProcessingHandlerBlock.FACING, Direction.EAST))
            val handler = AdvancedHandler.of(level.getBlockEntity(pos))!!
            handler.setParallelMode(ParallelMode.PER_INPUT_CARD)
            level.setBlockAndUpdate(cpuPos, ModBlocks.CRAFTING_CORE.defaultBlockState())
            val cpu = level.getBlockEntity(cpuPos) as CraftingCoreBlockEntity
            level.setBlockAndUpdate(front, ModBlocks.NODE.defaultBlockState())
            val node = level.getBlockEntity(front) as NodeBlockEntity
            for (side in sides) {
                level.setBlockAndUpdate(front.relative(side), Blocks.BARREL.defaultBlockState())
                val card = ItemStack(ModItems.STORAGE_CARD)
                CardChannel.set(card, if (side == Direction.UP) DyeColor.RED else DyeColor.BLUE)
                node.setStack(side, 0, card)
            }
            cpu.addToBufferForced(ItemStack(Items.COBBLESTONE), 400, false)
            val ingredient = RecipeIngredient(ItemStack(Items.COBBLESTONE), 1)
            fun send(id: Int, batches: Long = 1): BlockProcessingHandler.BatchInvoke {
                val api = ProcessingApiInfo("parallel_$id", listOf(ingredient),
                    listOf(RecipeIngredient(ItemStack(Items.STONE), 1)), 200)
                return BlockProcessingHandler.invokeBatches(cpu, level, api, handler.entity, batches, id, api.inputs, emptyList())
            }
            fun start(id: Int, batches: Long = 1) {
                val call = send(id, batches)
                check(call.batches == batches) { "Recipe $id did not start: ${call.result}" }
                check(call.result is InvokeResult.InProgress)
                jobs += pending.last()
            }
            repeat(3) { start(it) }
            fun counts() = inputs.map { (level.getBlockEntity(front.relative(it)) as Container).countItem(Items.COBBLESTONE) }
            check(counts() == listOf(1, 1, 1)) { "Input counts: ${counts()}" }
            val waiting = send(3)
            check(waiting.result is InvokeResult.WaitingForPeers && waiting.batches == 0L) { "Fourth recipe: $waiting" }
            check(cpu.getBufferCount("minecraft:cobblestone") == 397L)
            val saved = cpu.saveWithoutMetadata(level.registryAccess())
            cancel(jobs.removeAt(1))
            handler.setParallelMode(ParallelMode.OFF)
            check(send(3).result is InvokeResult.WaitingForPeers) { "Off ignored running recipes" }
            handler.setParallelMode(ParallelMode.PER_INPUT_CARD)
            // Restore the card records against the CPU's still-present resume records.
            // Even the card whose poll we cancelled must be busy again until cleared.
            CardClaims.of(cpu).load(cpu, TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved))
            check(send(3).result is InvokeResult.WaitingForPeers) { "Lost a saved card claim" }
            cpu.clearOpResume(1)
            start(3)
            val single = counts().sorted()

            fun finish() {
                jobs.forEach(::cancel)
                jobs.clear()
                CardClaims.of(cpu).clearAll()
                for (side in inputs) (level.getBlockEntity(front.relative(side)) as Container).clearContent()
            }
            finish()
            start(4)
            val first = counts()
            start(5, 8)
            val spread = counts()
            check(first.zip(spread).all { (a, b) -> if (a == 1) b == 1 else b == 4 }) { "Shared a card or did not spread: $spread" }
            check(send(6).result is InvokeResult.WaitingForPeers) { "A spread recipe did not hold all its cards" }
            finish()

            // Room for one stack each, so 100 batches need a second card.
            fun oneStackOfRoom() {
                for (side in inputs) {
                    val barrel = level.getBlockEntity(front.relative(side)) as Container
                    for (slot in 1 until barrel.containerSize) barrel.setItem(slot, ItemStack(Items.DIRT, 64))
                }
            }
            handler.setDistributed(false)
            for (inBatches in listOf(true, false)) {
                handler.entity.worksInBatches = inBatches
                oneStackOfRoom()
                start(7, 100)
                check(counts().sorted() == listOf(0, 36, 64)) { "Distributed off, in batches $inBatches: ${counts()}" }
                start(8)
                check(counts().sorted() == listOf(1, 36, 64)) { "Shared a card, in batches $inBatches: ${counts()}" }
                check(send(9).result is InvokeResult.WaitingForPeers) { "A card with room took a second recipe" }
                finish()
            }
            return single
        } finally {
            jobs.forEach(::cancel)
            (level.getBlockEntity(cpuPos) as? CraftingCoreBlockEntity)?.let { CardClaims.of(it).clearAll() }
            for (side in sides) level.removeBlock(front.relative(side), false)
            for (block in listOf(front, pos, cpuPos)) level.removeBlock(block, false)
        }
    }

    /** What each of three machines got of 60 batches. They hold 32, but show room for 8: what they take at once. */
    fun slowTanks(level: ServerLevel, pos: BlockPos, block: Block): List<Int> {
        val inputs = listOf(Direction.NORTH, Direction.SOUTH, Direction.EAST)
        val lava = RecipeIngredient.of(FluidRules.resource(Fluids.LAVA), 1_000)
        return send(level, pos, block, inputs, listOf(lava), 60, { TestTanks.Tank(16_000).apply { perInsert = 4_000 } }) { _, tanks ->
            with(TestTanks) { tanks.map { it.count(Fluids.LAVA) / 1_000 } }
        }
    }

    /** How much of 6 batches of a fluid that needs 12,000 mB and one that needs 6,000 mB a machine with two
     *  tanks of 8,000 mB got, and how much the CPU kept. What is in the machine can't be taken out again. */
    fun twoFluids(level: ServerLevel, pos: BlockPos, block: Block): List<Long> {
        val water = FluidRules.resource(Fluids.WATER)
        val lava = FluidRules.resource(Fluids.LAVA)
        val inputs = listOf(RecipeIngredient.of(water, 2_000), RecipeIngredient.of(lava, 1_000))
        return send(level, pos, block, listOf(Direction.NORTH), inputs, 6, {
            TestTanks.Tank(8_000).apply { newHandlers = true; gives = false }
        }) { cpu, tanks ->
            with(TestTanks) { listOf(Fluids.WATER, Fluids.LAVA).map { tanks.single().count(it).toLong() } } +
                listOf(water, lava).map { cpu.getBufferCount(it.key) }
        }
    }

    /** Sends [batches] of a recipe with [ingredients] to a [tank] next to each of [inputs], and then reads what happened. */
    private fun <T> send(
        level: ServerLevel, pos: BlockPos, block: Block, inputs: List<Direction>, ingredients: List<RecipeIngredient>, batches: Long,
        tank: () -> TestTanks.Tank, read: (CraftingCoreBlockEntity, List<TestTanks.Tank>) -> T,
    ): T {
        val front = pos.east()
        val cpuPos = pos.west(2)
        @Suppress("CAST_NEVER_SUCCEEDS")
        val pending = (ResumeScheduler.scheduler as Any as SchedulerImplAccessor).advancedNodesPendingJobs()
        val before = pending.toSet()
        try {
            level.setBlockAndUpdate(pos, block.defaultBlockState().setValue(ProcessingHandlerBlock.FACING, Direction.EAST))
            val handler = AdvancedHandler.of(level.getBlockEntity(pos))!!
            handler.setParallelMode(ParallelMode.PER_INPUT_CARD)
            handler.setDistributed(true)
            level.setBlockAndUpdate(cpuPos, ModBlocks.CRAFTING_CORE.defaultBlockState())
            val cpu = level.getBlockEntity(cpuPos) as CraftingCoreBlockEntity
            level.setBlockAndUpdate(front, ModBlocks.NODE.defaultBlockState())
            val node = level.getBlockEntity(front) as NodeBlockEntity
            for (side in inputs + Direction.UP) {
                TestTanks.place(level, front.relative(side), TestTanks.MACHINE)
                TestTanks.set(front.relative(side), tank())
                node.setStack(side, 0, ItemStack(ModItems.STORAGE_CARD).also { CardChannel.set(it, if (side == Direction.UP) DyeColor.RED else DyeColor.BLUE) })
            }
            for (ingredient in ingredients) cpu.addToBufferForced(ingredient.resource!!, ingredient.count * batches, false)
            val api = ProcessingApiInfo("tanks", ingredients, listOf(RecipeIngredient(ItemStack(Items.STONE), 1)), 200)
            BlockProcessingHandler.invokeBatches(cpu, level, api, handler.entity, batches, 0, api.inputs, emptyList())
            return read(cpu, inputs.map { TestTanks.at(front.relative(it)) })
        } finally {
            for (job in pending.toSet() - before) if (ResumeScheduler.scheduler.removePendingJob(job)) job.onComplete?.invoke(false)
            (level.getBlockEntity(cpuPos) as? CraftingCoreBlockEntity)?.let { CardClaims.of(it).clearAll() }
            for (side in inputs + Direction.UP) level.removeBlock(front.relative(side), false)
            for (at in listOf(front, pos, cpuPos)) level.removeBlock(at, false)
        }
    }
}
