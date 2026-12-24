package alsderda.advancednodes.policy

import alsderda.advancednodes.bridge.CpuOrderHolder
import damien.nodeworks.block.entity.NetworkControllerBlockEntity
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.script.cpu.CpuSelection
import net.minecraft.server.level.ServerLevel
import java.util.function.Supplier

/**
 * Advanced Nodes' order for picking a Crafting CPU, a setting of each Network Controller.
 * Advanced Nodes' Mixin on [CpuSelection.select] tries eligible CPUs in this order instead of
 * Nodeworks' own (largest buffer first) for networks that have it on. Nodeworks still decides
 * which CPUs may take a craft (formed, free, enough room now and when empty, in a ticking
 * chunk) and what a rejection says.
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

    /** Whether the network a CPU is being picked for has [SMALLEST_FIRST] on. [CpuSelection.select]
     *  isn't told the network, so [picking] keeps it here meanwhile. Only the server thread picks CPUs. */
    private var smallestFirst = false

    /** Whether the Controller of [network] sends crafts to the smallest CPU first. */
    @JvmStatic
    fun isSmallestFirst(level: ServerLevel, network: NetworkSnapshot): Boolean {
        val pos = network.controller?.pos ?: return false
        if (!level.isLoaded(pos)) return false
        return (level.getBlockEntity(pos) as? NetworkControllerBlockEntity)?.smallestCpuFirst == true
    }

    /** Runs [pick] with the order of a network that has the setting at [smallestFirst]. */
    @JvmStatic
    fun <T> picking(smallestFirst: Boolean, pick: Supplier<T>): T {
        val before = this.smallestFirst
        this.smallestFirst = smallestFirst
        try {
            return pick.get()
        } finally {
            this.smallestFirst = before
        }
    }

    /** The order [CpuSelection.select] uses, given Nodeworks' [nodeworksOrder]. */
    @JvmStatic
    fun orderFor(nodeworksOrder: Comparator<CpuSelection.Stats>): Comparator<CpuSelection.Stats> =
        if (smallestFirst) SMALLEST_FIRST else nodeworksOrder
}

/** The setting of this Controller. */
var NetworkControllerBlockEntity.smallestCpuFirst: Boolean
    get() = (this as CpuOrderHolder).advancedNodesSmallestCpuFirst()
    set(to) = (this as CpuOrderHolder).advancedNodesSetSmallestCpuFirst(to)
