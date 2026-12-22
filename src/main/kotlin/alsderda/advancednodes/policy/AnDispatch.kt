package alsderda.advancednodes.policy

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
 * The machine dispatch of an Advanced Multi-Processing Handler with Distributed off, for
 * the one Handler call Nodeworks is making on this thread. Advanced Nodes' Mixin on
 * Nodeworks' `BlockProcessingHandler.invokeBatches` opens the call with [begin] and closes
 * it with [end], its Mixin on the machine bank reads [fillFirst]. Every other Handler
 * call, and every Advanced Handler in Distributed mode, keeps Nodeworks' even spread.
 */
object AnDispatch {
    private class Call(val dimension: ResourceKey<Level>)

    private val current = ThreadLocal<Call?>()

    /** A Handler call starts. Always resets, so a call that threw can't leak into the next. */
    @JvmStatic
    fun begin(handler: ProcessingHandlerBlockEntity) {
        val advanced = AdvancedHandler.of(handler)
        val level = handler.level
        current.set(if (advanced != null && !advanced.distributed && level != null) Call(level.dimension()) else null)
    }

    @JvmStatic
    fun end() = current.remove()

    /** Does the call on this thread fill one machine at a time? */
    @JvmStatic
    fun fillFirst(): Boolean = current.get() != null

    /** Machine order of a fill-first call: idle machines first within a priority. [machines]
     *  are Nodeworks' machine groups in card priority order. */
    @JvmStatic
    fun order(machines: List<Any?>): List<Any?> {
        val call = current.get() ?: return machines
        if (machines.size < 2) return machines
        val busy = busyMachines()
        if (busy.isEmpty()) return machines
        return FillFirst.idleFirst(
            machines,
            { (it as MachineAccessor).advancedNodesTopPriority() },
            { machine -> machinePos(machine)?.let { GlobalPos.of(call.dimension, it) in busy } == true },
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
