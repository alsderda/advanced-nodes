package alsderda.advancednodes.policy

import damien.nodeworks.script.cpu.CpuSelection

/**
 * Advanced Nodes' order for picking a Crafting CPU, installed into Nodeworks through
 * [CpuSelection.setOrder]. Nodeworks still decides which CPUs may take a craft (formed,
 * free, enough room now and when empty, in a ticking chunk) and what a rejection says.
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

    /** Install or remove the order, as the server config says. */
    fun apply(smallestFirst: Boolean) {
        CpuSelection.setOrder(if (smallestFirst) SMALLEST_FIRST else null)
    }
}
