package alsderda.advancednodes.policy

import java.util.function.IntToLongFunction
import java.util.function.IntUnaryOperator

/**
 * How a call's batches go to the machines of one Handler call when they are not shared out:
 * for Nodeworks' own Handlers, and with Distributed off. Each machine, highest card priority
 * first and in bank order within a priority, takes all it has room for before the next gets
 * any, so one machine runs the whole call when it can. Free of game classes so it can be
 * tested; Advanced Nodes' Mixin on Nodeworks' machine bank calls it, Nodeworks still moves
 * the items (whole batches, room probes, rollback, recovery).
 */
object FillFirst {

    /** Shares of [batches] over machines with room [caps] and [priorities], by index. */
    @JvmStatic
    fun plan(batches: Long, caps: LongArray, priorities: IntArray): LongArray {
        val shares = LongArray(caps.size)
        if (batches <= 0L) return shares
        // Stable, so machines of one priority stay in their given order.
        val order = caps.indices.filter { caps[it] > 0L }.sortedByDescending { priorities[it] }
        var left = batches
        for (i in order) {
            if (left <= 0L) break
            shares[i] = minOf(caps[i], left)
            left -= shares[i]
        }
        return shares
    }

    /**
     * Tells when the probed machines settle a plan of [left] batches: the next unprobed
     * machine's priority is at most its top priority, so it can't come before any probed
     * machine at that priority or above. Once those have room for every batch, probing
     * further changes nothing. [room] and [priority] answer for the probed machines, by index.
     */
    class Probing(private val left: Long, private val room: IntToLongFunction, private val priority: IntUnaryOperator) {
        private var counted = 0
        private var next = 0
        private var total = 0L

        /** Asked with one more machine [probed] each time, and [nextTopPriority] only falling. A
         *  machine is counted once per priority tier, so a large bank doesn't get slow. */
        fun enough(probed: Int, nextTopPriority: Int): Boolean {
            if (nextTopPriority != next) {
                next = nextTopPriority
                counted = 0
                total = 0L
            }
            while (counted < probed && total < left) {
                if (priority.applyAsInt(counted) >= next) total += room.applyAsLong(counted).coerceIn(0L, left)
                counted++
            }
            return total >= left
        }
    }

    /**
     * [machines] (already in card priority order) with, within each priority, the
     * machines no job is running in first. Stable, so the bank order holds otherwise.
     */
    @JvmStatic
    fun <T> idleFirst(machines: List<T>, priority: (T) -> Int, busy: (T) -> Boolean): List<T> =
        machines.sortedWith(compareByDescending<T> { priority(it) }.thenBy { busy(it) })
}
