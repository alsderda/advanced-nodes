package alsderda.advancednodes.policy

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
     * Whether the probed machines settle a plan of [left] batches: the next unprobed
     * machine's priority is at most [nextTopPriority], so it can't come before any probed
     * machine at that priority or above. Once those have room for every batch, probing
     * further changes nothing. [rooms] and [priorities] cover the probed machines.
     */
    @JvmStatic
    fun probedEnough(left: Long, rooms: LongArray, priorities: IntArray, nextTopPriority: Int): Boolean {
        var room = 0L
        for (i in rooms.indices) {
            if (rooms[i] > 0L && priorities[i] >= nextTopPriority) room += rooms[i]
            if (room >= left) return true
        }
        return room >= left
    }

    /**
     * [machines] (already in card priority order) with, within each priority, the
     * machines no job is running in first. Stable, so the bank order holds otherwise.
     */
    @JvmStatic
    fun <T> idleFirst(machines: List<T>, priority: (T) -> Int, busy: (T) -> Boolean): List<T> =
        machines.sortedWith(compareByDescending<T> { priority(it) }.thenBy { busy(it) })
}
