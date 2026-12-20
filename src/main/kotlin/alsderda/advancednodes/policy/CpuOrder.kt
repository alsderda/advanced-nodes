package alsderda.advancednodes.policy

import damien.nodeworks.script.cpu.CpuSelection

/**
 * Advanced Nodes' order for picking a Crafting CPU. Advanced Nodes' Mixin on
 * [CpuSelection.select] tries eligible CPUs in this order instead of Nodeworks' own
 * (largest buffer first) while it is switched on. Nodeworks still decides which CPUs may
 * take a craft (formed, free, enough room now and when empty, in a ticking chunk) and
 * what a rejection says.
 *
 * Smallest buffer first, so a craft uses the smallest CPU that can hold it and big CPUs
 * stay free for the crafts only they can run: 64 planks for an auto-restock should not
 * tie up the 300k-buffer CPU. Among CPUs with the same buffer the fastest goes first,
 * higher throttle (every op's cost falls with it), then more threads. Position breaks
 * any remaining tie, so the same CPU wins every time.
 */
object CpuOrder {
    val SMALLEST_FIRST: Comparator<CpuSelection.Stats> = compareBy<CpuSelection.Stats> { it.bufferCapacity }
        .thenByDescending { it.throttle }
        .thenByDescending { it.threadCount }
        .thenBy { it.posKey }

    /** Whether [SMALLEST_FIRST] is in use, from the server config. Off until a server
     *  config loads, so Nodeworks' order holds wherever no config applies. */
    @Volatile
    var smallestFirst: Boolean = false
        private set

    /** Switch the order on or off, as the server config says. */
    fun apply(smallestFirst: Boolean) {
        this.smallestFirst = smallestFirst
    }

    /** The order [CpuSelection.select] uses, given Nodeworks' [nodeworksOrder]. */
    @JvmStatic
    fun orderFor(nodeworksOrder: Comparator<CpuSelection.Stats>): Comparator<CpuSelection.Stats> =
        if (smallestFirst) SMALLEST_FIRST else nodeworksOrder
}
