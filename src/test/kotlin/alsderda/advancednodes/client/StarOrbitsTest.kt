package alsderda.advancednodes.client

import alsderda.advancednodes.star.MicroStars
import alsderda.advancednodes.star.StarLook
import org.joml.Vector3f
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class StarOrbitsTest {
    private fun at(star: Int, time: Double) = StarOrbits.at(star, time, 1.0, StarOrbits.MAX_RADIUS, Vector3f())

    @Test
    fun theyStayInsideAndMoveSmoothly() {
        for (star in 0 until StarLook.MAX_COUNT) for (time in 0..20_000 step 7) {
            val at = at(star, time.toDouble())
            assertTrue(at.length() < MicroStars.SIZE / 2 - 0.3) { "star $star at $time: $at" }
            assertTrue(at.distance(at(star, time + 1.0)) < 0.12) { "star $star jumps at $time" }
        }
    }

    @Test
    fun theOrbitsPointEveryWay() {
        for (star in 0 until StarLook.MAX_COUNT) {
            val normals = (0..20_000 step 20).map { at(star, it.toDouble()).cross(at(star, it + 1.0)).normalize() }
            for (axis in 0..2) assertTrue(normals.any { abs(it.get(axis)) > 0.9f }) { "star $star, axis $axis" }
        }
    }
}
