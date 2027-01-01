package alsderda.advancednodes.star

import kotlin.math.abs
import kotlin.math.exp

/** A [StarLook] on a client, which gets to each new one smoothly. */
class ShownLook {
    private var target: StarLook? = null
    private var updated = Double.NaN

    /** With a part of a star while one appears or goes out. */
    var count = 0f
        private set
    var brightness = 0f
        private set

    fun set(look: StarLook) {
        target = look
    }

    /** [now] is in ticks. Asking twice at the same time changes nothing. */
    fun update(now: Double) {
        val target = target ?: StarLook()
        // After a while out of sight there is nothing to see of the change.
        val passed = (now - updated).takeIf { it in 0.0..LONGEST_TICKS }
        updated = now
        val share = if (passed == null) 1f else (1 - exp(-passed / EASE_TICKS)).toFloat()
        count = ease(count, target.count.toFloat(), share)
        brightness = ease(brightness, target.brightness, share)
    }

    private fun ease(from: Float, to: Float, share: Float) = if (abs(to - from) < 0.005f) to else from + (to - from) * share

    private companion object {
        const val EASE_TICKS = 12.0
        const val LONGEST_TICKS = 40.0
    }
}
