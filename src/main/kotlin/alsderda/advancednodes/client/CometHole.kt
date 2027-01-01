package alsderda.advancednodes.client

import alsderda.advancednodes.star.StarLook
import net.minecraft.util.Mth
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.sqrt
import kotlin.random.Random

/** One comet to draw. [size] is below 1 while it appears or goes out. */
class Comet(val index: Int, val size: Float)

/** What to draw in one cube. The hole is there if [hasHole], [comets] are the ones to draw here out of [count]. [detail]
 *  goes from 1 down to 0 with the distance. */
class CometHoleView(
    val comets: List<Comet>, val count: Float, val hasHole: Boolean, val time: Double, val seed: Double, val glow: Float, val detail: Float,
) {
    /** From the value for an empty storage to the one for a full one. */
    fun by(empty: Float, full: Float) = Mth.lerp(glow, empty, full)
}

/** Comets around a black hole that bobs up and down. Everything follows from the time, nothing is kept. */
object CometHole {
    private const val PACE = 1.5
    private const val BOB = 0.13f
    private const val NEAREST = 0.95

    // All of this is only used on the render thread.
    private val center = Vector3f()
    private val at = Vector3f()
    private val path = StarPath(40)
    private val strand = StarPath(40)
    private val tilt = Quaternionf()
    /** The plane of the disc, and what points out of it. */
    private val flatX = Vector3f()
    private val flatZ = Vector3f()
    private val pole = Vector3f()

    private fun bob(time: Double) = BOB * Mth.sin(time * 0.055)

    /** Sets [to] to where comet [index] is at [time]. They go along with the hole. */
    fun place(index: Int, time: Double, seed: Double, to: Vector3f): Vector3f =
        StarOrbits.at(index, time * PACE, seed, NEAREST + (StarOrbits.MAX_RADIUS - NEAREST) * (index * 0.618 + 0.3).rem(1.0), to).add(0f, bob(time), 0f)

    private fun hole(view: CometHoleView) = view.by(0.2f, 0.4f)

    private fun start(view: CometHoleView) {
        center.set(0f, bob(view.time), 0f)
        tilt.rotationXYZ(0.35f + 0.3f * Mth.sin(view.time * 0.006 + view.seed), 0f, 0.4f * Mth.sin(view.time * 0.0047 + 2))
        flatX.set(1f, 0f, 0f).rotate(tilt)
        flatZ.set(0f, 0f, 1f).rotate(tilt)
        pole.set(0f, 1f, 0f).rotate(tilt)
    }

    /** Sets [at] to a point that is [along] the two directions of the disc, and [high] above it. */
    private fun fromDisc(alongX: Float, alongZ: Float, high: Float): Vector3f = at.set(
        center.x + flatX.x * alongX + flatZ.x * alongZ + pole.x * high,
        center.y + flatX.y * alongX + flatZ.y * alongZ + pole.y * high,
        center.z + flatX.z * alongX + flatZ.z * alongZ + pole.z * high,
    )

    /** What hides what is behind it. */
    fun solid(view: CometHoleView, canvas: StarCanvas) {
        if (!view.hasHole) return
        center.set(0f, bob(view.time), 0f)
        canvas.blackBall(center, hole(view))
    }

    fun light(view: CometHoleView, canvas: StarCanvas) {
        start(view)
        if (view.hasHole) {
            val hole = hole(view)
            haze(view, canvas)
            disc(view, canvas, hole)
            // Light from behind the hole, bent around it.
            canvas.ring(center, hole * 0.99f, hole * 1.12f, withAlpha(0xFFF4DC, view.by(0.5f, 1f)), withAlpha(0xFFD08A, view.by(0.3f, 0.7f)))
            canvas.ring(center, hole * 1.12f, hole * 1.7f, withAlpha(0xFF9A3C, view.by(0.25f, 0.55f)), withAlpha(0xB02808, 0f))
            canvas.glow(center.x, center.y, center.z, hole * 5f, withAlpha(0xFF7A2A, view.by(0.08f, 0.2f)))
            dust(view, canvas)
            jets(view, canvas, hole)
        }
        for (comet in view.comets) comet(view, canvas, comet)
    }

    /** Big soft clouds, hardly there while it is empty. */
    private fun haze(view: CometHoleView, canvas: StarCanvas) {
        val radius = view.by(0.5f, 0.95f)
        for (i in 0 until HAZE) {
            val around = view.time * (0.006 + i * 0.0007) + i * 2.4
            val far = 0.75f + 0.25f * Mth.sin(view.time * 0.011 + i * 1.7)
            canvas.glow(
                center.x + Mth.cos(around) * far, center.y + 0.55f * Mth.sin(i * 2.1 + view.time * 0.008), center.z + Mth.sin(around) * far,
                radius, withAlpha(HAZE_COLORS[i % HAZE_COLORS.size], view.by(0.02f, 0.11f)),
            )
        }
    }

    private val discColors = Array(2) { IntArray(DISC_SIDES + 1) }

    private fun disc(view: CometHoleView, canvas: StarCanvas, hole: Float) {
        val skip = if (view.detail > 0.5f) 1 else 2
        fun colors(ring: Int, to: IntArray) {
            val share = ring.toFloat() / DISC_RINGS
            val rgb = if (share < 0.35f) mixColor(0xFFF2D0, 0xFFA040, share / 0.35f) else mixColor(0xFFA040, 0x8A1E0A, (share - 0.35f) / 0.65f)
            val strength = (1 - share * share) * (if (ring == 0) 0.6f else 1f) * view.by(0.3f, 0.8f)
            for (side in 0..DISC_SIDES step skip) {
                // Spirals that wind up towards the hole.
                val flow = Mth.TWO_PI * (side % DISC_SIDES) / DISC_SIDES - view.time * 0.085
                val swirl = 0.55f + 0.25f * Mth.sin(flow * 3 - share * 7) + 0.2f * Mth.sin(flow * 8 + share * 11 - view.time * 0.03)
                to[side] = withAlpha(rgb, swirl * strength)
            }
        }
        fun radius(ring: Int) = hole * Mth.lerp(ring.toFloat() / DISC_RINGS, 1.35f, 3.5f)
        fun point(ring: Int, side: Int, color: Int) {
            val radius = radius(ring)
            fromDisc(DISC_COS[side] * radius, DISC_SIN[side] * radius, 0f)
            canvas.plain(at.x, at.y, at.z, color)
        }
        colors(0, discColors[0])
        for (ring in 0 until DISC_RINGS) {
            val inner = discColors[ring % 2]
            val outer = discColors[(ring + 1) % 2]
            colors(ring + 1, outer)
            for (side in 0 until DISC_SIDES step skip) {
                point(ring, side, inner[side]); point(ring + 1, side, outer[side])
                point(ring + 1, side + skip, outer[side + skip]); point(ring, side + skip, inner[side + skip])
            }
        }
    }

    /** Specks that circle the hole in a thick, tilted cloud, more the fuller it is. */
    private fun dust(view: CometHoleView, canvas: StarCanvas) {
        val amount = view.by(12f, DUST.toFloat()) * maxOf(view.detail, 0.15f)
        val bright = view.by(0.5f, 1f)
        val size = view.by(0.025f, 0.04f)
        for (i in 0 until Mth.ceil(amount)) {
            val far = DUST_FAR[i]
            val around = DUST_START[i] + view.time * DUST_SPEED[i]
            fromDisc(Mth.cos(around) * far, Mth.sin(around) * far, DUST_HIGH[i] + 0.05f * Mth.sin(view.time * 0.03 + i))
            val twinkle = 0.6f + 0.4f * Mth.sin(view.time * 0.12 + i * 1.9)
            canvas.glow(at.x, at.y, at.z, size * DUST_SIZE[i] * minOf(1f, amount - i), withAlpha(DUST_COLORS[i % TINTS.size], bright * twinkle))
        }
    }

    /** Thrown out at both poles once it is about a third full. */
    private fun jets(view: CometHoleView, canvas: StarCanvas, hole: Float) {
        val power = ((view.glow - 0.3f) / 0.7f).coerceIn(0f, 1f)
        if (power == 0f) return
        val length = Mth.lerp(power, 0.5f, 1.15f)
        val parts = parts(view, 16)
        for (way in -1..1 step 2) {
            fun along(share: Float) = (hole * 0.9f + share * length) * way
            fun pulse(share: Float) = minOf(1f, share * 5) * (0.7f + 0.3f * Mth.sin(share * 14 - view.time * 0.45))
            fun line(wide: Float, widen: Float, offset: Double) {
                strand.size = parts + 1
                for (i in 0..parts) {
                    val share = i.toFloat() / parts
                    val turn = share * 9 - view.time * 0.3 + offset
                    val off = wide + widen * share
                    fromDisc(Mth.cos(turn) * off, Mth.sin(turn) * off, along(share))
                    strand.set(i, at.x, at.y, at.z)
                }
            }
            line(0f, 0f, 0.0)
            canvas.ribbon(strand, { Mth.lerp(it, 0.08f, 0.28f) }) { withAlpha(mixColor(0x8FC4FF, 0x6A4CFF, it), 0.6f * power * (1 - it) * pulse(it)) }
            canvas.ribbon(strand, { Mth.lerp(it, 0.03f, 0.06f) }) { withAlpha(0xFFFFFF, power * (1 - it) * pulse(it)) }
            if (view.detail < STRANDS_FROM) continue
            for (i in 0..1) {
                line(0.05f, 0.16f, i * PI)
                canvas.ribbon(strand, { 0.026f }) { withAlpha(0xB8DCFF, 0.8f * power * (1 - it) * minOf(1f, it * 5)) }
            }
        }
    }

    /** With a long twisted ribbon behind it, which shows where it just was. */
    private fun comet(view: CometHoleView, canvas: StarCanvas, comet: Comet) {
        val color = TINTS[comet.index % TINTS.size]
        val end = TINTS[(comet.index + 2 + comet.index / TINTS.size) % TINTS.size]
        // The more there are, the less each may cover of the others.
        val share = minOf(1f, sqrt(4f / view.count))
        val length = view.by(35f, 65f)
        val parts = parts(view, 36)
        path.size = parts + 1
        for (i in 0..parts) {
            place(comet.index, view.time - length * i / parts, view.seed, at)
            path.set(i, at.x, at.y, at.z)
        }
        val wide = view.by(0.08f, 0.14f) * comet.size
        val soft = view.by(0.25f, 0.45f) * share
        canvas.ribbon(path, { wide * (1 - it) }) { withAlpha(mixColor(color, end, it), soft * (1 - it)) }
        if (view.detail >= STRANDS_FROM) for (i in 0..1) {
            twist(view, parts, view.by(0.05f, 0.1f), i * PI)
            val hard = view.by(0.45f, 1f) * share
            val other = if (i == 0) color else end
            canvas.ribbon(strand, { 0.026f * comet.size }) { withAlpha(mixColor(0xFFFFFF, other, 0.3f + it), hard * (1 - it)) }
        }
        canvas.glow(path.x(0), path.y(0), path.z(0), view.by(0.2f, 0.4f) * comet.size, withAlpha(color, view.by(0.5f, 0.8f)))
        canvas.glow(path.x(0), path.y(0), path.z(0), view.by(0.09f, 0.15f) * comet.size, withAlpha(0xFFFFFF, 1f))
    }

    /** Winds [strand] around [path]. */
    private fun twist(view: CometHoleView, parts: Int, most: Float, offset: Double) {
        strand.size = parts + 1
        for (i in 0..parts) {
            val share = i.toFloat() / parts
            val a = maxOf(i - 1, 0)
            val b = minOf(i + 1, parts)
            // Away from the center, which a comet never flies straight towards.
            var outX = path.x(i) - center.x
            var outY = path.y(i) - center.y
            var outZ = path.z(i) - center.z
            val out = 1f / Mth.sqrt(outX * outX + outY * outY + outZ * outZ)
            outX *= out; outY *= out; outZ *= out
            val x = path.x(b) - path.x(a)
            val y = path.y(b) - path.y(a)
            val z = path.z(b) - path.z(a)
            val along = 1f / maxOf(Mth.sqrt(x * x + y * y + z * z), 1e-6f)
            val turn = share * 22 - view.time * 0.12 + offset
            val wide = most * minOf(1f, share * 6) * (1 - share * 0.5f)
            val cos = Mth.cos(turn) * wide
            val sin = Mth.sin(turn) * wide * along
            strand.set(
                i, path.x(i) + outX * cos + (y * outZ - z * outY) * sin,
                path.y(i) + outY * cos + (z * outX - x * outZ) * sin, path.z(i) + outZ * cos + (x * outY - y * outX) * sin,
            )
        }
    }

    private fun parts(view: CometHoleView, most: Int) = maxOf(6, (most * view.detail).toInt())

    /** Below this much detail, the thin twisted lines are left out. */
    private const val STRANDS_FROM = 0.35f
    private const val HAZE = 8
    private val HAZE_COLORS = intArrayOf(0x6A2CFF, 0x1E6CFF, 0xFF4A1E, 0xC01E9A)
    private val TINTS = intArrayOf(0xFFC84A, 0x46B4FF, 0x9A5CFF, 0x3CFFB4, 0xFF7038, 0xFF4CA8)

    private const val DISC_RINGS = 6
    private const val DISC_SIDES = 56
    private val DISC_COS = FloatArray(DISC_SIDES + 1) { Mth.cos(Mth.TWO_PI.toDouble() * (it % DISC_SIDES) / DISC_SIDES) }
    private val DISC_SIN = FloatArray(DISC_SIDES + 1) { Mth.sin(Mth.TWO_PI.toDouble() * (it % DISC_SIDES) / DISC_SIDES) }

    private const val DUST = 360
    private val random = Random(7)
    private val DUST_FAR = FloatArray(DUST) { 0.6f + 0.9f * random.nextFloat() }
    private val DUST_START = DoubleArray(DUST) { random.nextDouble() * 2 * PI }
    private val DUST_SPEED = DoubleArray(DUST) { 0.045 / (DUST_FAR[it] * sqrt(DUST_FAR[it])) }
    /** Flat in the middle and thick further out. */
    private val DUST_HIGH = FloatArray(DUST) { (random.nextFloat() + random.nextFloat() - 1) * DUST_FAR[it] * 0.55f }
    private val DUST_SIZE = FloatArray(DUST) { 0.6f + random.nextFloat() }
    private val DUST_COLORS = IntArray(TINTS.size) { mixColor(TINTS[it], 0xFFFFFF, 0.45f) }
}
