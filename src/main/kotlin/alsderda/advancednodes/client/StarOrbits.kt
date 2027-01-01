package alsderda.advancednodes.client

import org.joml.Vector3f
import kotlin.math.cos
import kotlin.math.sin

/** Where the stars in a Micro Star Storage are. It follows from the time alone, so nothing has to tick or be kept. */
object StarOrbits {
    /** The middle of each star's distance from the center, in blocks. */
    private val RADII = doubleArrayOf(0.9, 1.2, 0.6, 1.05, 0.75, 1.35)
    /** By how much of it the distance changes. */
    private const val SWING = 0.12
    private const val SPEED = 0.05
    private const val TILT_SPEED = 0.0091
    private const val TURN_SPEED = 0.0137

    /** Sets [to] to where star [index] is at [time], in ticks, from the center. [seed] tells storages apart. The orbit
     *  tilts and turns at speeds that share no multiple, so it never repeats. */
    fun at(index: Int, time: Double, seed: Double, to: Vector3f): Vector3f {
        val own = seed + index * 2.39996
        val base = RADII[index]
        val radius = base * (1 + SWING * sin(time * 0.0173 + own * 3))
        // Closer ones are faster, and every other one goes the other way.
        val angle = own + time * SPEED / base * (if (index % 2 == 0) 1 else -1)
        val tilt = own * 1.7 + time * TILT_SPEED * (1 + index * 0.13)
        val turn = own * 2.3 - time * TURN_SPEED * (1 - index * 0.07)
        val x = radius * cos(angle)
        val flat = radius * sin(angle)
        val y = flat * sin(tilt)
        val z = flat * cos(tilt)
        return to.set((x * cos(turn) + z * sin(turn)).toFloat(), y.toFloat(), (z * cos(turn) - x * sin(turn)).toFloat())
    }

    /** The furthest from the center a star gets. */
    val REACH = RADII.max() * (1 + SWING)
}
