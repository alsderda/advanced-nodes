package alsderda.advancednodes.policy

import alsderda.advancednodes.bridge.SharedTimeoutHolder
import alsderda.advancednodes.bridge.WaitingJob
import alsderda.advancednodes.card.CraftingCardHandler
import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.handler.ParallelMode
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity

/**
 * Shared Timeout, a setting of the Advanced Multi-Processing Handler and the Advanced Crafting Card.
 * In Nodeworks a job's timeout starts over only with its own outputs. A machine with a long queue
 * finishes one recipe before the next, so with several recipes in it the jobs behind time out. With
 * the setting on, whatever comes out of a block starts it over for every job with the setting that waits there.
 *
 * A job gets the setting its handler has as it is sent, and its Crafting CPU saves it with the
 * job's resume record.
 */
object SharedTimeout {
    internal fun isOn(handler: ProcessingHandlerBlockEntity): Boolean {
        if (handler is CraftingCardHandler) return handler.sharesTimeout
        val advanced = AdvancedHandler.of(handler) ?: return false
        return !advanced.isInterface && advanced.parallelMode != ParallelMode.OFF && advanced.sharedTimeout
    }

    /** [handler] just sent [job]. */
    @JvmStatic
    fun sent(handler: ProcessingHandlerBlockEntity, job: WaitingJob) {
        val shared = isOn(handler)
        job.advancedNodesShareTimeout(shared)
        (job.advancedNodesCpu() as Any as SharedTimeoutHolder).advancedNodesSetSharedTimeout(job.advancedNodesOpId(), shared)
    }

    /** [job] goes on after a restart. */
    @JvmStatic
    fun resumed(job: WaitingJob) =
        job.advancedNodesShareTimeout((job.advancedNodesCpu() as Any as SharedTimeoutHolder).advancedNodesHasSharedTimeout(job.advancedNodesOpId()))
}
