package alsderda.advancednodes.policy

import alsderda.advancednodes.bridge.BatchesHolder
import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.mixin.MachineAccessor
import alsderda.advancednodes.mixin.SchedulerImplAccessor
import alsderda.advancednodes.mixin.StepSlotAccessor
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity
import damien.nodeworks.network.CardSnapshot
import damien.nodeworks.script.ResumeScheduler
import net.minecraft.core.BlockPos
import net.minecraft.core.GlobalPos
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level

/**
 * How the one Handler call Nodeworks is making on this thread uses its machines. Advanced
 * Nodes' Mixin on Nodeworks' `BlockProcessingHandler.invokeBatches` opens the call with
 * [begin] and closes it with [end], its Mixin on the machine bank reads [fillFirst].
 *
 * Only an Advanced Multi-Processing Handler with Distributed on gets the even spread of the
 * patched machine bank. Nodeworks' own Handlers fill one machine after the other, and with
 * Distributed off idle machines go first as well.
 *
 * If a machine has cards for all ingredients, a batch only goes into one that takes all of it:
 * one with room for only some of them would jam. Without such a machine, or with
 * [ProcessingHandlerBlockEntity.worksInBatches] off, each ingredient goes to any card that takes it,
 * and Distributed has no batches to spread.
 */
object AnDispatch {
    /** [idleFirst]: the dimension of a call that puts idle machines first, else null. */
    private class Call(val distributed: Boolean, val inBatches: Boolean, val idleFirst: ResourceKey<Level>?)

    private val current = ThreadLocal<Call?>()

    /** A Handler call starts. Always resets, so a call that threw can't leak into the next. */
    @JvmStatic
    fun begin(handler: ProcessingHandlerBlockEntity) {
        val advanced = AdvancedHandler.of(handler)
        val distributed = advanced?.distributed == true
        current.set(Call(distributed, handler.worksInBatches, if (advanced != null && !distributed) handler.level?.dimension() else null))
    }

    @JvmStatic
    fun end() = current.remove()

    /** Does the call on this thread fill one machine at a time? */
    @JvmStatic
    fun fillFirst(): Boolean = current.get()?.distributed != true

    /** Does the call on this thread keep the ingredients of a batch together? */
    @JvmStatic
    fun inBatches(): Boolean = current.get()?.inBatches != false

    /** Machine order of a call with Distributed off: idle machines first within a priority.
     *  [machines] are Nodeworks' machine groups in card priority order. */
    @JvmStatic
    fun order(machines: List<Any?>): List<Any?> {
        val dimension = current.get()?.idleFirst ?: return machines
        if (machines.size < 2) return machines
        val busy = busyMachines()
        if (busy.isEmpty()) return machines
        return FillFirst.idleFirst(
            machines,
            { (it as MachineAccessor).advancedNodesTopPriority() },
            { machine -> machinePos(machine)?.let { GlobalPos.of(dimension, it) in busy } == true },
        )
    }

    /** The block a machine group's cards face: every card of a group faces the same one. */
    private fun machinePos(machine: Any?): BlockPos? {
        val slot = (machine as MachineAccessor).advancedNodesSlots().firstOrNull() ?: return null
        val card = (slot as StepSlotAccessor).advancedNodesCards().firstOrNull() as CardSnapshot? ?: return null
        return card.capability.adjacentPos
    }

    /** Every machine an active (non-passive) pending job waits on. */
    private fun busyMachines(): Set<GlobalPos> {
        val busy = HashSet<GlobalPos>()
        @Suppress("CAST_NEVER_SUCCEEDS")
        val jobs = (ResumeScheduler.scheduler as Any as SchedulerImplAccessor).advancedNodesPendingJobs()
        for (job in jobs) if (!job.passive) busy += job.machines
        return busy
    }
}

/** The Work in Batches setting of this Handler. */
var ProcessingHandlerBlockEntity.worksInBatches: Boolean
    get() = (this as BatchesHolder).advancedNodesWorksInBatches()
    set(to) = (this as BatchesHolder).advancedNodesSetWorksInBatches(to)
