package alsderda.advancednodes.client

import net.minecraft.util.Mth
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** One star to draw. [size] is below 1 while it appears or goes out. Only [isHere] ones are up to this chunk section. */
class ShownStar(val index: Int, val size: Float, val at: Vector3f, val isHere: Boolean)

/** What there is to draw in one cube, all positions from its center. */
class StarView(val stars: List<ShownStar>, val hasCenter: Boolean, val time: Double, val seed: Double, val glow: Float, val isNear: Boolean) {
    val here get() = stars.filter { it.isHere }
    /** From the value for an empty storage to the one for a full one. */
    fun by(empty: Float, full: Float) = Mth.lerp(glow, empty, full)
}

/** A look for the stars. Each can be picked with `/starstyle`, to find out which is the best. */
enum class StarStyle(private val radii: DoubleArray, private val pace: Double) {
    /** Boiling suns with flames around them. */
    SUNS(doubleArrayOf(0.85, 1.25, 0.5, 1.1, 0.7, 1.3), 0.8) {
        override fun solid(view: StarView, canvas: SolidCanvas) = view.here.forEach { star ->
            val color = SUN_COLORS[star.index]
            canvas.ball(star.at, radius(view, star), spin(view, star.index), mixColor(0, mixColor(color, 0xFFFFFF, 0.1f), view.by(0.6f, 1f)), mixColor(0, EDGE_COLORS[star.index], view.by(0.45f, 1f)),
                (view.time * 0.0016).rem(1.0).toFloat(), if (view.isNear) 10 else 5)
        }

        override fun light(view: StarView, canvas: LightCanvas) = view.here.forEach { star ->
            val radius = radius(view, star)
            val color = SUN_COLORS[star.index]
            val edge = EDGE_COLORS[star.index]
            canvas.glow(star.at, radius * view.by(2.2f, 4f), edge, view.by(0.25f, 0.6f))
            val t = view.time * 0.05 + star.index * 9
            fun flames(angle: Float) = (0.5 + 0.2 * sin(angle * 3 + t) + 0.17 * sin(angle * 7 - t * 1.7) + 0.13 * sin(angle * 12 + t * 2.9)).toFloat()
            val reach = view.by(0.35f, 0.95f)
            canvas.band(star.at, color, edge, view.by(0.4f, 0.7f), 0.25f, FLAMES, { radius * 0.95f }, { radius * (1.05f + 0.35f * reach * flames(it)) })
            canvas.band(star.at, edge, edge, 0.25f, 0f, FLAMES, { radius * (1.05f + 0.35f * reach * flames(it)) }, { radius * (1.2f + 1.1f * reach * flames(it)) })
            // Hot in the middle, in front of the surface.
            canvas.glow(canvas.towards(star.at, radius * 1.05f), radius * 0.95f, color, view.by(0.12f, 0.6f))
            if (view.isNear) loops(view, canvas, star, radius)
        }

        private fun radius(view: StarView, star: ShownStar) = view.by(0.15f, 0.24f) * SIZES[star.index] * star.size

        /** Arcs of fire that rise from the surface and fall back. */
        private fun loops(view: StarView, canvas: LightCanvas, star: ShownStar, radius: Float) {
            for (loop in 0..2) {
                val t = view.time * 0.011 + loop * 0.37 + star.index * 0.21
                val round = floor(t)
                val age = (t - round).toFloat()
                val high = Mth.sin((age * Mth.PI).toDouble())
                val turn = Quaternionf().rotationXYZ((chance(round, star.index, loop) * 2 * PI).toFloat(), (chance(round, loop, star.index + 9) * 2 * PI).toFloat(), 0f)
                val points = List(13) { i ->
                    val around = Mth.PI * i / 12
                    Vector3f(cos(around) * 0.55f, 0.8f + sin(around) * 0.5f * high, 0f).mul(radius).rotate(turn).add(star.at)
                }
                canvas.ribbon(points, { radius * 0.16f }, { EDGE_COLORS[star.index] }, { high * view.by(0.4f, 0.8f) })
            }
        }
    },

    /** Everything made of cubes, as the rest of the world is. */
    BLOCKS(doubleArrayOf(0.85, 1.25, 0.55, 1.1, 0.7, 1.3), 0.9) {
        override fun solid(view: StarView, canvas: SolidCanvas) = view.here.forEach { star ->
            val color = TINTS[star.index]
            val half = view.by(0.07f, 0.11f) * star.size
            canvas.cube(star.at, half, spin(view, star.index), mixColor(color, 0xFFFFFF, view.by(0.1f, 0.75f)))
            if (!view.isNear) return@forEach
            for (chip in 0 until 6) {
                val around = view.time * (0.09 + chip * 0.013) + chip * 1.05
                val at = Vector3f(cos(around).toFloat(), 0f, sin(around).toFloat()).mul(half * (2.3f + 0.5f * (chip % 3)))
                    .rotate(Quaternionf().rotationXYZ(chip * 1.1f, 0f, chip * 0.7f)).add(star.at)
                canvas.cube(at, half * 0.2f, spin(view, chip), mixColor(color, 0xFFFFFF, view.by(0f, 0.5f)))
            }
            // Cubes left behind where it was, at the same places until they are gone.
            val step = 3.5
            val first = floor(view.time / step) * step
            for (i in 0 until 11) {
                val then = first - i * step
                val share = 1f - ((view.time - then) / (11 * step)).toFloat()
                if (share <= 0f || view.time - then < 2) continue
                val drift = chance(then, star.index, 1).toFloat() - 0.5f
                val at = place(view, star.index, then).add(drift * 0.12f, (1 - share) * -0.15f, drift * -0.12f)
                canvas.cube(at, half * 0.55f * share, spin(view, star.index + i), mixColor(mixColor(0, color, 0.35f), color, share))
            }
        }

        override fun light(view: StarView, canvas: LightCanvas) = view.here.forEach { star ->
            val half = view.by(0.07f, 0.11f) * star.size
            val beat = 1f + 0.12f * sin(view.time * 0.13 + star.index).toFloat()
            canvas.cube(star.at, half * 1.5f * beat, spin(view, star.index), TINTS[star.index], view.by(0.2f, 0.4f))
            canvas.cube(star.at, half * 2.1f * beat, spin(view, star.index + 2), TINTS[star.index], view.by(0.08f, 0.22f))
            canvas.glow(star.at, half * view.by(4f, 6.5f), TINTS[star.index], view.by(0.15f, 0.4f))
        }
    },

    /** A black hole that pulls the stars apart. */
    BLACK_HOLE(doubleArrayOf(1.15, 1.25, 1.1, 1.3, 1.2, 1.28), 1.1) {
        override fun solid(view: StarView, canvas: SolidCanvas) {
            if (view.hasCenter) holeBall(view, canvas, Vector3f())
            for (star in view.here) canvas.ball(star.at, view.by(0.06f, 0.1f) * star.size, spin(view, star.index), 0xFFFFFF, SUN_COLORS[star.index], 0f, 6)
        }

        override fun light(view: StarView, canvas: LightCanvas) {
            val hole = hole(view)
            val tilt = tilt(view)
            if (view.hasCenter) holeLight(view, canvas, Vector3f())
            for (star in view.here) {
                canvas.glow(star.at, view.by(0.2f, 0.36f) * star.size, EDGE_COLORS[star.index], view.by(0.4f, 0.8f))
                shine(canvas, star.at, view.by(0.06f, 0.1f) * star.size)
                if (view.isNear) stream(view, canvas, star, hole, tilt)
            }
        }

        /** What the hole pulls out of a star, in a spiral down to the disc. */
        private fun stream(view: StarView, canvas: LightCanvas, star: ShownStar, hole: Float, tilt: Quaternionf) {
            val level = Vector3f(star.at).rotate(Quaternionf(tilt).conjugate())
            val from = Mth.sqrt(level.x * level.x + level.z * level.z)
            val angle = Mth.atan2(level.z.toDouble(), level.x.toDouble())
            val points = List(25) { i ->
                val share = i / 24f
                val radius = Mth.lerp(share, from, hole * 1.6f)
                val around = angle + share * share * 3.4 + share * 0.5
                Vector3f((cos(around) * radius).toFloat(), level.y * (1 - share) * (1 - share), (sin(around) * radius).toFloat()).rotate(tilt)
            }
            val color = SUN_COLORS[star.index]
            canvas.ribbon(points, { Mth.lerp(it, 0.05f, 0.13f) * star.size }, { mixColor(color, 0xFFA040, it) }) { share ->
                val clumps = 0.7f + 0.3f * sin(share * 22 - view.time * 0.25).toFloat()
                view.by(0.25f, 0.75f) * clumps * minOf(1f, (1 - share) * 4) * star.size
            }
        }
    },

    /** Fast heads that weave long twisted ribbons. */
    COMETS(doubleArrayOf(1.0, 1.3, 0.7, 1.15, 0.85, 1.25), 1.7) {
        override fun light(view: StarView, canvas: LightCanvas) = comets(view, canvas, view.by(45f, 105f))
    },

    /** The comets around a black hole that bobs up and down. */
    COMET_HOLE(doubleArrayOf(1.0, 1.3, 0.9, 1.2, 1.1, 1.25), 1.5) {
        override fun solid(view: StarView, canvas: SolidCanvas) {
            if (view.hasCenter) holeBall(view, canvas, bob(view.time))
        }

        override fun light(view: StarView, canvas: LightCanvas) {
            if (view.hasCenter) holeLight(view, canvas, bob(view.time))
            // Shorter than without the hole, which they would cover.
            comets(view, canvas, view.by(35f, 65f))
        }

        private fun bob(time: Double) = Vector3f(0f, (0.13 * sin(time * 0.055)).toFloat(), 0f)

        /** They go along with the hole. */
        override fun place(seed: Double, index: Int, time: Double): Vector3f = super.place(seed, index, time).add(bob(time))
    },

    /** Lightning between the stars and a core. */
    STORM(doubleArrayOf(1.0, 1.3, 0.8, 1.2, 0.9, 1.25), 0.9) {
        override fun solid(view: StarView, canvas: SolidCanvas) {
            if (view.hasCenter) canvas.ball(Vector3f(), core(view), spin(view, 1), 0xFFFFFF, 0x6A7CFF, (view.time * 0.01).rem(1.0).toFloat(), if (view.isNear) 10 else 5)
            for (star in view.here) canvas.ball(star.at, view.by(0.05f, 0.085f) * star.size, spin(view, star.index), 0xFFFFFF, STORM_COLORS[star.index], 0f, 6)
        }

        override fun light(view: StarView, canvas: LightCanvas) {
            val flicker = 0.85f + 0.15f * chance(floor(view.time / 2), 7, 7).toFloat()
            val center = Vector3f()
            if (view.hasCenter) canvas.glow(center, core(view) * 4.5f, 0x5A6CFF, view.by(0.3f, 0.75f) * flicker)
            if (view.hasCenter) shine(canvas, center, core(view))
            for (star in view.here) {
                val color = STORM_COLORS[star.index]
                shine(canvas, star.at, view.by(0.05f, 0.085f) * star.size)
                canvas.glow(star.at, view.by(0.2f, 0.4f) * star.size, color, view.by(0.4f, 0.85f) * flicker)
                arc(view, canvas, center, star.at, color, star.index, view.by(0.45f, 0.95f))
                val next = view.stars[(star.index + 1) % view.stars.size]
                if (view.stars.size > 2 || star.index < next.index) arc(view, canvas, star.at, next.at, color, star.index + 10, view.by(0.2f, 0.7f))
                // A spark into nowhere.
                val round = floor(view.time / 5)
                val away = Vector3f(chance(round, star.index, 1).toFloat() - 0.5f, chance(round, star.index, 2).toFloat() - 0.5f, chance(round, star.index, 3).toFloat() - 0.5f)
                if (view.isNear && away.lengthSquared() > 0.01f) arc(view, canvas, star.at, away.normalize(0.35f).add(star.at), color, star.index + 20, view.by(0.3f, 0.8f))
            }
        }

        private fun core(view: StarView) = view.by(0.1f, 0.17f) * (1f + 0.06f * sin(view.time * 0.3).toFloat())

        /** A bolt that strikes again in another shape every few ticks, about [often] of the time. */
        private fun arc(view: StarView, canvas: LightCanvas, from: Vector3f, to: Vector3f, color: Int, id: Int, often: Float) {
            val t = view.time / 4 + chance(0.0, id, 5)
            val round = floor(t)
            if (chance(round, id, 0) > often) return
            val fade = 1f - 0.75f * (t - round).toFloat()
            val parts = if (view.isNear) 10 else 5
            val length = from.distance(to)
            val points = List(parts + 1) { i ->
                val share = i.toFloat() / parts
                val off = if (i == 0 || i == parts) 0f else length * 0.24f
                fun jitter(axis: Int) = (chance(round, id * 31 + i, axis + 1).toFloat() - 0.5f) * off
                Vector3f(from).lerp(to, share).add(jitter(0), jitter(1), jitter(2))
            }
            canvas.ribbon(points, { view.by(0.06f, 0.1f) }, { color }, { fade * 0.45f })
            canvas.ribbon(points, { view.by(0.014f, 0.024f) }, { 0xFFFFFF }, { fade })
        }
    };

    /** What hides what is behind it. */
    open fun solid(view: StarView, canvas: SolidCanvas) {}
    open fun light(view: StarView, canvas: LightCanvas) {}

    /** Each star with a long twisted ribbon behind it, which shows where it was for [length] ticks. */
    protected fun comets(view: StarView, canvas: LightCanvas, length: Float) = view.here.forEach { star ->
        val color = TINTS[star.index]
        val end = TINTS[(star.index + 2) % TINTS.size]
        val parts = if (view.isNear) 44 else 14
        val path = List(parts + 1) { place(view, star.index, view.time - length * it / parts) }
        canvas.ribbon(path, { view.by(0.07f, 0.13f) * (1 - it) * star.size }, { mixColor(color, end, it) }, { view.by(0.25f, 0.5f) * (1 - it) })
        if (view.isNear) for (strand in 0..1) {
            val twisted = List(parts + 1) { i ->
                val share = i.toFloat() / parts
                val along = Vector3f(path[minOf(i + 1, parts)]).sub(path[maxOf(i - 1, 0)]).normalize()
                val side = Vector3f(along).cross(0.3f, 0.9f, 0.2f).normalize()
                val turn = i * 0.55 - view.time * 0.12 + strand * PI
                val wide = view.by(0.05f, 0.11f) * minOf(1f, share * 6) * (1 - share * 0.5f)
                Vector3f(path[i]).add(Vector3f(side).mul((cos(turn) * wide).toFloat())).add(along.cross(side).mul((sin(turn) * wide).toFloat()))
            }
            canvas.ribbon(twisted, { 0.022f * star.size }, { mixColor(0xFFFFFF, if (strand == 0) color else end, 0.3f + it) }, { view.by(0.45f, 1f) * (1 - it) })
        }
        canvas.glow(star.at, view.by(0.2f, 0.42f) * star.size, color, view.by(0.5f, 0.8f))
        canvas.glow(star.at, view.by(0.09f, 0.15f) * star.size, 0xFFFFFF, 1f)
    }

    /** Where star [index] is at [time]. */
    open fun place(seed: Double, index: Int, time: Double): Vector3f = StarOrbits.at(index, time * pace, seed, radii[index], Vector3f())
    protected fun place(view: StarView, index: Int, time: Double): Vector3f = place(view.seed, index, time)

    protected companion object {
        const val FLAMES = 48
        val SIZES = floatArrayOf(1.15f, 0.9f, 0.8f, 1.05f, 0.7f, 1.25f)
        val SUN_COLORS = intArrayOf(0xFFD25A, 0xBFE0FF, 0xFF8A3C, 0xFFF3C8, 0xFF5A3A, 0x8FB4FF)
        val EDGE_COLORS = intArrayOf(0xFF7A10, 0x3A7CFF, 0xE03408, 0xFFB030, 0xC01818, 0x4A48FF)
        val TINTS = intArrayOf(0xFFC84A, 0x46B4FF, 0x9A5CFF, 0x3CFFB4, 0xFF7038, 0xFF4CA8)
        val STORM_COLORS = intArrayOf(0x6C8CFF, 0x9A6CFF, 0x4CC8FF, 0xC06CFF, 0x5CE8FF, 0x7C5CFF)

        fun holeBall(view: StarView, canvas: SolidCanvas, center: Vector3f) =
            canvas.ball(center, hole(view), Quaternionf(), 0, 0, 0f, if (view.isNear) 14 else 7)

        /** The disc of a black hole and the light around it. */
        fun holeLight(view: StarView, canvas: LightCanvas, center: Vector3f) {
            val hole = hole(view)
            disc(view, canvas, center, hole, tilt(view))
            // Light from behind it, bent around it.
            canvas.ring(center, hole * 0.99f, hole * 1.12f, 0xFFF4DC, 0xFFD08A, view.by(0.5f, 1f), view.by(0.3f, 0.7f))
            canvas.ring(center, hole * 1.12f, hole * 1.7f, 0xFF9A3C, 0xB02808, view.by(0.25f, 0.55f), 0f)
            canvas.glow(center, hole * 5f, 0xFF7A2A, view.by(0.08f, 0.3f))
        }

        fun hole(view: StarView) = view.by(0.2f, 0.33f)

        fun tilt(view: StarView) = Quaternionf().rotationXYZ(
            (0.35 + 0.3 * sin(view.time * 0.006 + view.seed)).toFloat(), 0f, (0.4 * sin(view.time * 0.0047 + 2)).toFloat(),
        )

        private fun disc(view: StarView, canvas: LightCanvas, center: Vector3f, hole: Float, tilt: Quaternionf) {
            val sides = if (view.isNear) 72 else 28
            val rings = if (view.isNear) 7 else 3
            val points = Array(rings + 1) { ring ->
                val radius = hole * Mth.lerp(ring.toFloat() / rings, 1.35f, 3.5f)
                Array(sides) { side -> (Mth.TWO_PI * side / sides).let { Vector3f(cos(it) * radius, 0f, sin(it) * radius).rotate(tilt).add(center) } }
            }
            fun alpha(ring: Int, side: Int): Float {
                if (ring == rings) return 0f
                val share = ring.toFloat() / rings
                val angle = Mth.TWO_PI * side / sides
                // Spirals, faster on the inside.
                val flow = angle - view.time * 0.085
                val swirl = 0.55 + 0.25 * sin(flow * 3 - share * 7) + 0.2 * sin(flow * 8 + share * 11 - view.time * 0.03)
                return (swirl * (1 - share * share) * (if (ring == 0) 0.6 else 1.0) * view.by(0.3f, 0.95f)).toFloat()
            }
            for (ring in 0 until rings) for (side in 0 until sides) {
                val next = (side + 1) % sides
                val a = light(ring, rings, alpha(ring, side)); val b = light(ring, rings, alpha(ring, next))
                val c = light(ring + 1, rings, alpha(ring + 1, side)); val d = light(ring + 1, rings, alpha(ring + 1, next))
                val (pa, pb) = points[ring][side] to points[ring][next]
                val (pc, pd) = points[ring + 1][side] to points[ring + 1][next]
                // It has to show from above and below.
                canvas.triangle(pa, pc, pd, a, c, d); canvas.triangle(pa, pd, pb, a, d, b)
                canvas.triangle(pa, pd, pc, a, d, c); canvas.triangle(pa, pb, pd, a, b, d)
            }
        }

        private fun light(ring: Int, rings: Int, alpha: Float): Int {
            val share = ring.toFloat() / rings
            val rgb = if (share < 0.35f) mixColor(0xFFF2D0, 0xFFA040, share / 0.35f) else mixColor(0xFFA040, 0x8A1E0A, (share - 0.35f) / 0.65f)
            return (alpha.coerceIn(0f, 1f) * 255).toInt() shl 24 or rgb
        }

        /** Makes the surface of a small ball white hot. */
        fun shine(canvas: LightCanvas, at: Vector3f, radius: Float) = canvas.glow(canvas.towards(at, radius * 1.05f), radius * 1.3f, 0xFFFFFF, 0.9f)

        fun spin(view: StarView, index: Int): Quaternionf {
            val t = (view.time * 0.021 * (1 + index * 0.17)).rem(PI * 2).toFloat()
            return Quaternionf().rotationXYZ(index * 1.3f, t * (if (index % 2 == 0) 1 else -1), index * 0.8f)
        }

        /** From 0 to 1, always the same for the same numbers. */
        fun chance(round: Double, a: Int, b: Int): Double {
            val mixed = sin(round * 12.9898 + a * 78.233 + b * 37.719) * 43758.5453
            return mixed - floor(mixed)
        }
    }
}
