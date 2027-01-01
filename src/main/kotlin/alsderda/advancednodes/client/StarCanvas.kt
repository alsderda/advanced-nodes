package alsderda.advancednodes.client

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.util.Mth
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/** Mixes [from] and [to], both RGB. */
fun mixColor(from: Int, to: Int, share: Float): Int {
    val t = share.coerceIn(0f, 1f)
    fun channel(shift: Int) = Mth.lerp(t, (from shr shift and 0xFF).toFloat(), (to shr shift and 0xFF).toFloat()).toInt() shl shift
    return channel(16) or channel(8) or channel(0)
}

private fun withAlpha(rgb: Int, alpha: Float): Int = (alpha.coerceIn(0f, 1f) * 255).toInt() shl 24 or (rgb and 0xFFFFFF)

/** Shapes made of light, for a render type that takes triangles with a color and adds them up. Positions are from the
 *  center of the cube, and so is [eye]. */
class LightCanvas(private val pose: PoseStack.Pose, private val vertices: VertexConsumer, private val eye: Vector3f, facing: Quaternionf) {
    private val right = Vector3f(1f, 0f, 0f).rotate(facing)
    private val up = Vector3f(0f, 1f, 0f).rotate(facing)

    private fun point(at: Vector3f, color: Int) {
        vertices.addVertex(pose, at.x, at.y, at.z).setColor(color)
    }

    /** On a plane that faces the player. */
    fun facing(at: Vector3f, x: Float, y: Float): Vector3f =
        Vector3f(at.x + right.x * x + up.x * y, at.y + right.y * x + up.y * y, at.z + right.z * x + up.z * y)

    /** [by] blocks closer to the player. */
    fun towards(at: Vector3f, by: Float): Vector3f = Vector3f(eye).sub(at).normalize(by).add(at)

    /** The order decides from where it shows. */
    fun triangle(a: Vector3f, b: Vector3f, c: Vector3f, colorA: Int, colorB: Int, colorC: Int) {
        point(a, colorA); point(b, colorB); point(c, colorC)
    }

    /** A soft round glow. */
    fun glow(at: Vector3f, radius: Float, rgb: Int, alpha: Float) {
        for (ring in 0 until GLOW_RINGS) ring(at, radius * ring / GLOW_RINGS, radius * (ring + 1) / GLOW_RINGS, rgb, rgb, alpha * FALLOFF[ring], alpha * FALLOFF[ring + 1])
    }

    /** A ring that faces the player, or a disc with an [inner] radius of 0. */
    fun ring(at: Vector3f, inner: Float, outer: Float, innerColor: Int, outerColor: Int, innerAlpha: Float, outerAlpha: Float) =
        band(at, innerColor, outerColor, innerAlpha, outerAlpha, SIDES, { inner }) { outer }

    /** As [ring], with radii that depend on the angle. */
    inline fun band(
        at: Vector3f, innerColor: Int, outerColor: Int, innerAlpha: Float, outerAlpha: Float, sides: Int, inner: (Float) -> Float, outer: (Float) -> Float,
    ) {
        var lastIn: Vector3f? = null
        var lastOut: Vector3f? = null
        for (i in 0..sides) {
            val angle = (i % sides) * Mth.TWO_PI / sides
            val x = Mth.cos(angle.toDouble())
            val y = Mth.sin(angle.toDouble())
            val near = inner(angle)
            val far = outer(angle)
            val nextIn = facing(at, x * near, y * near)
            val nextOut = facing(at, x * far, y * far)
            if (lastIn != null && lastOut != null) quad(lastIn, lastOut, nextOut, nextIn, innerColor, outerColor, innerAlpha, outerAlpha)
            lastIn = nextIn
            lastOut = nextOut
        }
    }

    fun quad(inA: Vector3f, outA: Vector3f, outB: Vector3f, inB: Vector3f, innerColor: Int, outerColor: Int, innerAlpha: Float, outerAlpha: Float) {
        val inner = withAlpha(innerColor, innerAlpha)
        val outer = withAlpha(outerColor, outerAlpha)
        triangle(inA, outA, outB, inner, outer, outer)
        triangle(inA, outB, inB, inner, outer, inner)
    }

    /** A line with soft edges through [points], as wide from everywhere. The functions get how far along it is, from 0 to 1. */
    inline fun ribbon(points: List<Vector3f>, width: (Float) -> Float, color: (Float) -> Int, alpha: (Float) -> Float) {
        var side: Vector3f? = null
        for (i in 1 until points.size) {
            val from = points[i - 1]
            val to = points[i]
            val next = sideOf(from, to) ?: side ?: continue
            val start = side ?: next
            val a = (i - 1f) / (points.size - 1)
            val b = i.toFloat() / (points.size - 1)
            strip(from, to, start, next, width(a), width(b), color(a), color(b), alpha(a), alpha(b))
            side = next
        }
    }

    fun sideOf(from: Vector3f, to: Vector3f): Vector3f? =
        Vector3f(eye).sub(to).cross(Vector3f(to).sub(from)).takeIf { it.lengthSquared() > 1e-10f }?.normalize()

    fun strip(
        from: Vector3f, to: Vector3f, fromSide: Vector3f, toSide: Vector3f, fromWidth: Float, toWidth: Float,
        fromColor: Int, toColor: Int, fromAlpha: Float, toAlpha: Float,
    ) {
        val a = withAlpha(fromColor, fromAlpha)
        val b = withAlpha(toColor, toAlpha)
        val a0 = withAlpha(fromColor, 0f)
        val b0 = withAlpha(toColor, 0f)
        val fromLow = Vector3f(fromSide).mul(-fromWidth).add(from)
        val fromHigh = Vector3f(fromSide).mul(fromWidth).add(from)
        val toLow = Vector3f(toSide).mul(-toWidth).add(to)
        val toHigh = Vector3f(toSide).mul(toWidth).add(to)
        triangle(fromLow, toLow, to, a0, b0, b); triangle(fromLow, to, from, a0, b, a)
        triangle(from, to, toHigh, a, b, b0); triangle(from, toHigh, fromHigh, a, b0, a0)
    }

    /** A cube of light. */
    fun cube(at: Vector3f, half: Float, turn: Quaternionf, rgb: Int, alpha: Float) {
        val color = withAlpha(rgb, alpha)
        for (side in 0 until 6) {
            val corners = List(4) { cubeCorner(side, it, at, half, turn) }
            triangle(corners[0], corners[1], corners[2], color, color, color)
            triangle(corners[0], corners[2], corners[3], color, color, color)
        }
    }

    private companion object {
        const val GLOW_RINGS = 5
        const val SIDES = 24
        val FALLOFF = FloatArray(GLOW_RINGS + 1) { ring ->
            val x = ring.toFloat() / GLOW_RINGS
            if (ring == GLOW_RINGS) 0f else exp(-4.5f * x * x)
        }
    }
}

/** Solid shapes with a texture, for a render type that takes quads as a beacon's beam does. */
class SolidCanvas(private val pose: PoseStack.Pose, private val vertices: VertexConsumer, private val eye: Vector3f) {

    private fun point(at: Vector3f, color: Int, u: Float, v: Float) {
        vertices.addVertex(pose, at.x, at.y, at.z).setColor(color).setUv(u, v)
            .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(pose, 0f, 1f, 0f)
    }

    fun cube(at: Vector3f, half: Float, turn: Quaternionf, rgb: Int) {
        for (side in 0 until 6) {
            // No light falls on it, so its sides need their own shades to tell them apart.
            val color = withAlpha(mixColor(0, rgb, SHADES[side]), 1f)
            for (i in 0..3) point(cubeCorner(side, i, at, half, turn), color, if (i == 1 || i == 2) 1f else 0f, if (i >= 2) 1f else 0f)
        }
    }

    /** A ball that is [middle] where it faces the player and [rim] around that. [shift] moves the texture over it. */
    fun ball(at: Vector3f, radius: Float, turn: Quaternionf, middle: Int, rim: Int, shift: Float, detail: Int) {
        val rings = detail
        val sides = detail * 2
        val view = Vector3f(eye).sub(at).normalize()
        val normals = Array((rings + 1) * (sides + 1)) { i ->
            val down = Mth.PI * (i / (sides + 1)) / rings
            val around = Mth.TWO_PI * (i % (sides + 1)) / sides
            Vector3f(sin(down) * cos(around), cos(down), sin(down) * sin(around)).rotate(turn)
        }
        val colors = IntArray(normals.size) { withAlpha(mixColor(rim, middle, normals[it].dot(view).coerceAtLeast(0f).pow(0.8f)), 1f) }
        fun corner(ring: Int, side: Int) {
            val i = ring * (sides + 1) + side
            point(Vector3f(normals[i]).mul(radius).add(at), colors[i], side * 2f / sides + shift, ring.toFloat() / rings + shift * 0.37f)
        }
        for (ring in 0 until rings) for (side in 0 until sides) {
            corner(ring, side); corner(ring, side + 1); corner(ring + 1, side + 1); corner(ring + 1, side)
        }
    }

    private companion object {
        const val FULL_BRIGHT = 0xF000F0
        val SHADES = floatArrayOf(0.9f, 0.9f, 0.78f, 0.78f, 1f, 0.68f)
    }
}

/** The corners of each side of a cube, in the order that faces outwards. */
private val CUBE = floatArrayOf(
    -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f, 1f, -1f, 1f, 1f,
    1f, -1f, -1f, -1f, -1f, -1f, -1f, 1f, -1f, 1f, 1f, -1f,
    1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f,
    -1f, -1f, -1f, -1f, -1f, 1f, -1f, 1f, 1f, -1f, 1f, -1f,
    -1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, -1f, -1f, 1f, -1f,
    -1f, -1f, -1f, 1f, -1f, -1f, 1f, -1f, 1f, -1f, -1f, 1f,
)

private fun cubeCorner(side: Int, corner: Int, at: Vector3f, half: Float, turn: Quaternionf): Vector3f {
    val i = (side * 4 + corner) * 3
    return Vector3f(CUBE[i], CUBE[i + 1], CUBE[i + 2]).mul(half).rotate(turn).add(at)
}
