@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
package alsderda.advancednodes.policy

import alsderda.advancednodes.bridge.WaitingJob
import alsderda.advancednodes.card.CraftingCardHandler
import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.handler.RefillMode
import alsderda.advancednodes.interfaces.InterfaceHandlers
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity.ProcessingApiInfo
import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.NetworkStorageHelper
import damien.nodeworks.script.ProcessingJob
import damien.nodeworks.script.RecipeIngredient
import damien.nodeworks.script.ScriptEngine
import damien.nodeworks.script.cpu.BlockProcessingHandler
import damien.nodeworks.script.cpu.BlockProcessingHandler.InvokeResult
import damien.nodeworks.script.cpu.HandlerReservations
import damien.nodeworks.script.cpu.Operation
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel

/**
 * The Refill setting of the Advanced Multi-Processing Handler, the Advanced Interface Handler and the
 * Advanced Crafting Card.
 *
 * Nodeworks sends the next load of a large order once every output of the last one is in. With
 * another [RefillMode] the job that waits for a load takes on more batches before that, so there is
 * still one job per step: one resume record, one reservation and one place in every queue.
 *
 * The Mixin on Nodeworks' CPU calls [refill] while a job runs. The one on its handler calls asks
 * [running] whether the call is a refill, and then adds to that job instead of starting a new one.
 */
object Refill {
    private val current = ThreadLocal<InvokeResult.InProgress?>()

    /** The job the handler call on this thread refills the machines for, null for an ordinary call. */
    @JvmStatic
    fun running(): InvokeResult.InProgress? = current.get()

    fun modeOf(handler: ProcessingHandlerBlockEntity): RefillMode =
        if (handler is CraftingCardHandler) handler.refill else AdvancedHandler.of(handler)?.refill ?: RefillMode.EMPTY

    /** What Nodeworks' CPU knows about a step. */
    interface Step {
        fun handler(): Pair<ServerLevel, ProcessingHandlerBlockEntity>?
        /** What one call moves when it takes this many of each input, null if the buffer can't cover that from one kind of each. */
        fun inputs(api: ProcessingApiInfo, demand: List<Long>): List<RecipeIngredient>?
    }

    /** [running] now waits for [outputs] too. */
    @JvmStatic
    fun expect(running: InvokeResult.InProgress, outputs: List<Pair<RecipeIngredient, Long>>): InvokeResult {
        (running.job as Any as WaitingJob).advancedNodesExpect(outputs)
        return running
    }

    /** Gives the machines of [op] more of its batches if it is time to. Returns why the craft has to fail, else null. */
    @JvmStatic
    fun refill(
        cpu: CraftingCoreBlockEntity, op: Operation.Process, level: ServerLevel, snapshot: NetworkSnapshot,
        pending: CraftingHelper.PendingHandlerJob, job: ProcessingJob, step: Step,
    ): String? {
        val chunk = cpu.opChunkProgress[op.id] ?: return null
        val unsent = chunk.total - chunk.done - chunk.inFlight
        if (chunk.inFlight <= 0L || unsent <= 0L) return null
        val waiting = job as Any as WaitingJob
        val clock = waiting.advancedNodesRefillClock()
        if (!clock.ticks(level.gameTime)) return null

        val (handlerLevel, handler) = step.handler() ?: return null
        val mode = modeOf(handler)
        if (mode == RefillMode.EMPTY) return null
        val match = snapshot.findProcessingApiByName(op.processingApiName, op.provider) ?: return null
        val api = match.api
        if (api.serial || !waiting.advancedNodesCanExpect(api.outputs) || !clock.isDue(mode, load(waiting, api))) return null
        // A script's handler comes before a block, also one that was added since.
        val scripts = match.apiStorage.remoteTerminalPositions ?: snapshot.terminalPositions
        val engine = PlatformServices.modState.findProcessingEngine(level, scripts, api.name, match.apiStorage.remoteDimension, api) as? ScriptEngine
        if (engine?.handlerFor(api.name, api)?.function != null) return null
        if (!handler.handles(api.name) || handler.isPaused(handlerLevel) || !holds(cpu, op, handlerLevel, handler) || !readsSame(cpu, op, level, handlerLevel, handler)) return null

        val channelKeys = api.inputs.map { handler.channelKeyFor(it) }
        fun inputsFor(batches: Long) = step.inputs(api, api.inputs.map { it.count.toLong() * batches })
        // Copies with data go first, so as Nodeworks does, only as many are picked as the machines may take.
        var batches = if (!api.metadataAny || unsent == 1L) unsent else
            BlockProcessingHandler.fittingBatches(api, handler, unsent, inputsFor(1L) ?: return null, channelKeys)
        if (batches <= 0L) return null
        // Mixed variants may cover one batch even when no single kind covers the whole load.
        val inputs = inputsFor(batches) ?: run {
            if (batches == 1L) return null
            batches = 1L
            inputsFor(1L) ?: return null
        }

        current.set(InvokeResult.InProgress(pending, job))
        val sent = try {
            BlockProcessingHandler.invokeBatches(cpu, level, api, handler, batches, op.id, inputs, channelKeys)
        } finally {
            current.remove()
        }
        if (sent.result is InvokeResult.InProgress) {
            cpu.setChunkProgress(op.id, chunk.copy(inFlight = chunk.inFlight + sent.batches))
            clock.refilled(load(waiting, api))
        }
        return (sent.result as? InvokeResult.Failed)?.reason
    }

    /** The batches whose guaranteed outputs are not all in yet. */
    @JvmStatic
    fun load(job: WaitingJob, api: ProcessingApiInfo): Long =
        api.outputs.filter { !it.optional }.groupBy { it.bufferKey() }.maxOfOrNull { (key, slots) ->
            val each = slots.sumOf { it.count.toLong() }.coerceAtLeast(1L)
            (job.advancedNodesRequiredLeft(key) + each - 1L) / each
        } ?: 0L

    /** A handler for one recipe at a time has to be this step's. */
    private fun holds(cpu: CraftingCoreBlockEntity, op: Operation.Process, level: ServerLevel, handler: ProcessingHandlerBlockEntity): Boolean {
        if (!handler.exclusiveUse) return true
        val holder = HandlerReservations.holder(level.dimension(), handler.blockPos) ?: return false
        return holder.cpu == CardClaims.ownerOf(cpu) && holder.opId == op.id
    }

    /** With other output cards than it started with, the job would miss what the machines behind them make. */
    private fun readsSame(cpu: CraftingCoreBlockEntity, op: Operation.Process, level: ServerLevel, handlerLevel: ServerLevel, handler: ProcessingHandlerBlockEntity): Boolean {
        val saved = cpu.opResumeInfo[op.id] ?: return false
        if ((saved.dimension ?: level.dimension()) != handlerLevel.dimension()) return false
        val own = AdvancedHandler.of(handler)?.interfaceHandler
        val cards = if (own != null) listOf(InterfaceHandlers.card(own, handler.outputChannel)) else
            NetworkStorageHelper.getStorageCards(NetworkDiscovery.discoverNetwork(handlerLevel, handler.blockPos.relative(handler.frontFace)))
                .filter { it.channel == handler.outputChannel }
        val reads = cards.mapNotNullTo(HashSet<Pair<BlockPos, Direction>>()) { card -> (card.capability as? StorageSideCapability)?.let { it.adjacentPos to it.defaultFace } }
        return reads == saved.pullTargets.toSet()
    }
}
