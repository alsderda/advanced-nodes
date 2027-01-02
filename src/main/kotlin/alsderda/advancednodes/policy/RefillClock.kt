package alsderda.advancednodes.policy

import alsderda.advancednodes.handler.RefillMode

/** When one job's machines are to be refilled. Free of Minecraft so it can be tested. */
class RefillClock {
    /** The most batches that were in the machines at once. */
    private var fullLoad = 0L
    private var notBefore = Long.MIN_VALUE

    /** Looking for room isn't free, so only every [INTERVAL] ticks. */
    fun ticks(now: Long): Boolean {
        if (now < notBefore) return false
        notBefore = now + INTERVAL
        return true
    }

    /** [load]: the batches whose outputs are still to come. */
    fun isDue(mode: RefillMode, load: Long): Boolean {
        fullLoad = maxOf(fullLoad, load)
        return when (mode) {
            RefillMode.EMPTY -> false
            RefillMode.HALF -> load <= fullLoad / 2L
            RefillMode.CONTINUOUS -> true
        }
    }

    /** The machines were just filled up to [load]. */
    fun refilled(load: Long) {
        fullLoad = maxOf(fullLoad, load)
    }

    companion object {
        const val INTERVAL = 10L
    }
}
