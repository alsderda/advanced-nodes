package alsderda.advancednodes.policy

import damien.nodeworks.script.cpu.MachineDispatch

/**
 * The machine balancing policy of an Advanced Multi-Processing Handler. Nodeworks moves
 * the items (whole batches, room probes, priorities, rollback, recovery), the policy only
 * picks the order it fills machines in.
 *
 * Distributed (the default) shares a craft's batches over every machine behind the input
 * cards, 40 batches on eight furnaces five apiece. Off, a craft fills one machine before
 * the next gets any and machines no job is running in come first, so machines that run a
 * large batch at once each get a different recipe instead of splitting one.
 */
object DispatchPolicy {
    fun of(distributed: Boolean): MachineDispatch =
        if (distributed) MachineDispatch.DEFAULT else MachineDispatch.FILL_IDLE_FIRST
}
