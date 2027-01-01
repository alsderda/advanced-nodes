package alsderda.advancednodes.client

import alsderda.advancednodes.AdvancedNodes
import com.mojang.blaze3d.pipeline.BlendFunction
import com.mojang.blaze3d.pipeline.ColorTargetState
import com.mojang.blaze3d.pipeline.DepthStencilState
import com.mojang.blaze3d.pipeline.RenderPipeline
import com.mojang.blaze3d.platform.CompareOp
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.blaze3d.vertex.VertexFormat
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.rendertype.RenderSetup
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.resources.Identifier
import net.minecraft.util.Mth
import net.irisshaders.iris.api.v0.IrisApi
import net.irisshaders.iris.api.v0.IrisProgram
import net.neoforged.fml.ModList
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent
import org.joml.Quaternionf
import org.joml.Vector3f

/** [rgb] with an [alpha] from 0 to 1. */
fun withAlpha(rgb: Int, alpha: Float): Int = (alpha.coerceIn(0f, 1f) * 255).toInt() shl 24 or (rgb and 0xFFFFFF)

/** Mixes [from] and [to], both RGB. */
fun mixColor(from: Int, to: Int, share: Float): Int {
    val t = share.coerceIn(0f, 1f)
    fun channel(shift: Int) = Mth.lerp(t, (from shr shift and 0xFF).toFloat(), (to shr shift and 0xFF).toFloat()).toInt() shl shift
    return channel(16) or channel(8) or channel(0)
}

/** How light without a solid surface is drawn. */
object StarLight {
    /** A round glow on its left half, and on its right half a stripe with soft edges. */
    private val TEXTURE = Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, "textures/block/micro_star_light.png")

    /** As a beacon's beam, but adds its light to what is behind it, and shows from both sides. The vertices are in the
     *  format that Iris wants for [IrisSupport], with another one it crashes. */
    private val PIPELINE: RenderPipeline = RenderPipeline.builder(RenderPipelines.BEACON_BEAM_SNIPPET)
        .withLocation(Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, "pipeline/micro_star_light"))
        .withVertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.QUADS)
        .withColorTargetState(ColorTargetState(BlendFunction.LIGHTNING))
        .withDepthStencilState(DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, false))
        .withCull(false)
        .build()

    val LIGHT: RenderType = RenderType.create("advanced_nodes_micro_star_light", RenderSetup.builder(PIPELINE).withTexture("Sampler0", TEXTURE).createRenderSetup())
    val SOLID: RenderType = RenderTypes.entitySolid(TEXTURE)

    fun register(event: RegisterRenderPipelinesEvent) {
        event.registerPipeline(PIPELINE)
        if (HAS_IRIS) IrisSupport.assign(PIPELINE)
    }

    private val HAS_IRIS = ModList.get().isLoaded("iris")

    /** Whether shadows are being drawn for a shader pack. Light has none. */
    val isInShadowPass: Boolean get() = HAS_IRIS && IrisSupport.isInShadowPass
}

/** Only to be touched when Iris is there. */
private object IrisSupport {
    /** Shader packs replace the game's shaders, and Iris has to know with which one. The one for glowing eyes only adds
     *  light. Others, such as the one for beacon beams, can make it many times brighter and its soft edges hard. */
    fun assign(pipeline: RenderPipeline) = IrisApi.getInstance().assignPipeline(pipeline, IrisProgram.EMISSIVE_ENTITIES)

    val isInShadowPass: Boolean get() = IrisApi.getInstance().isRenderingShadowPass
}

/** Points in a row, kept from frame to frame so drawing leaves nothing to clean up. */
class StarPath(size: Int) {
    private val at = FloatArray(size * 3)
    /** How many points it has now. */
    var size = 0

    fun x(i: Int) = at[i * 3]
    fun y(i: Int) = at[i * 3 + 1]
    fun z(i: Int) = at[i * 3 + 2]
    fun set(i: Int, x: Float, y: Float, z: Float) {
        at[i * 3] = x
        at[i * 3 + 1] = y
        at[i * 3 + 2] = z
    }
}

/** Draws flat shapes for the render types in [StarLight]. Positions are from the center of the cube, and so is [eye]. */
class StarCanvas(private val pose: PoseStack.Pose, private val vertices: VertexConsumer, private val eye: Vector3f, facing: Quaternionf) {
    private val right = Vector3f(1f, 0f, 0f).rotate(facing)
    private val up = Vector3f(0f, 1f, 0f).rotate(facing)
    private val moved = Vector3f()

    private fun point(x: Float, y: Float, z: Float, color: Int, u: Float, v: Float) {
        pose.pose().transformPosition(x, y, z, moved)
        vertices.addVertex(moved.x, moved.y, moved.z, color, u, v, OverlayTexture.NO_OVERLAY, FULL_BRIGHT, 0f, 1f, 0f)
    }

    /** A point without any texture, for shapes that only have colors. */
    fun plain(x: Float, y: Float, z: Float, color: Int) = point(x, y, z, color, STRIPE_U, 0.5f)

    /** A point on a plane through [at] that faces the player. */
    fun facing(at: Vector3f, x: Float, y: Float, color: Int) =
        plain(at.x + right.x * x + up.x * y, at.y + right.y * x + up.y * y, at.z + right.z * x + up.z * y, color)

    /** A soft round glow. */
    fun glow(x: Float, y: Float, z: Float, radius: Float, color: Int) {
        val ax = (right.x + up.x) * radius
        val ay = (right.y + up.y) * radius
        val az = (right.z + up.z) * radius
        val bx = (right.x - up.x) * radius
        val by = (right.y - up.y) * radius
        val bz = (right.z - up.z) * radius
        point(x - ax, y - ay, z - az, color, GLOW_LOW_U, GLOW_HIGH_V)
        point(x + bx, y + by, z + bz, color, GLOW_HIGH_U, GLOW_HIGH_V)
        point(x + ax, y + ay, z + az, color, GLOW_HIGH_U, GLOW_LOW_V)
        point(x - bx, y - by, z - bz, color, GLOW_LOW_U, GLOW_LOW_V)
    }

    /** A ring that faces the player, or a disc with an [inner] radius of 0. */
    fun ring(at: Vector3f, inner: Float, outer: Float, innerColor: Int, outerColor: Int) {
        for (i in 0 until RING_SIDES) {
            val (x0, y0) = CIRCLE[i]
            val (x1, y1) = CIRCLE[i + 1]
            facing(at, x0 * inner, y0 * inner, innerColor)
            facing(at, x0 * outer, y0 * outer, outerColor)
            facing(at, x1 * outer, y1 * outer, outerColor)
            facing(at, x1 * inner, y1 * inner, innerColor)
        }
    }

    /** What looks like a black ball, which is the same from everywhere. It is where the front of the ball is, and smaller
     *  for that, so it hides what is inside. */
    fun blackBall(at: Vector3f, radius: Float) {
        val toEye = Vector3f(eye).sub(at)
        val distance = toEye.length()
        val closer = minOf(radius, distance * 0.5f)
        ring(toEye.mul(closer / distance).add(at), 0f, radius * (distance - closer) / distance, BLACK, BLACK)
    }

    /** A line with soft edges along [path], as wide from everywhere. [width] and [color] get how far along it is, from 0 to 1. */
    inline fun ribbon(path: StarPath, width: (Float) -> Float, color: (Float) -> Int) {
        begin(path)
        for (i in 0 until path.size) {
            val share = i / (path.size - 1f)
            next(path, i, width(share), color(share))
        }
    }

    // The two ends of the last cut through the ribbon.
    private var lastColor = 0
    private val low = Vector3f()
    private val high = Vector3f()
    private val side = Vector3f()

    fun begin(path: StarPath) {
        side.set(0f, 0f, 0f)
        require(path.size > 1)
    }

    fun next(path: StarPath, i: Int, width: Float, color: Int) {
        val x = path.x(i)
        val y = path.y(i)
        val z = path.z(i)
        val a = maxOf(i - 1, 0)
        val b = minOf(i + 1, path.size - 1)
        val alongX = path.x(b) - path.x(a)
        val alongY = path.y(b) - path.y(a)
        val alongZ = path.z(b) - path.z(a)
        val viewX = eye.x - x
        val viewY = eye.y - y
        val viewZ = eye.z - z
        val sideX = viewY * alongZ - viewZ * alongY
        val sideY = viewZ * alongX - viewX * alongZ
        val sideZ = viewX * alongY - viewY * alongX
        val length = Mth.sqrt(sideX * sideX + sideY * sideY + sideZ * sideZ)
        // Straight towards the player it has no side of its own.
        if (length > 1e-6f) side.set(sideX / length, sideY / length, sideZ / length)
        val dx = side.x * width
        val dy = side.y * width
        val dz = side.z * width
        if (i > 0) {
            point(low.x, low.y, low.z, lastColor, STRIPE_U, 1f)
            point(x - dx, y - dy, z - dz, color, STRIPE_U, 1f)
            point(x + dx, y + dy, z + dz, color, STRIPE_U, 0f)
            point(high.x, high.y, high.z, lastColor, STRIPE_U, 0f)
        }
        low.set(x - dx, y - dy, z - dz)
        high.set(x + dx, y + dy, z + dz)
        lastColor = color
    }

    private companion object {
        const val BLACK = 0xFF shl 24
        const val FULL_BRIGHT = 0xF000F0
        const val STRIPE_U = 0.75f
        // Half a pixel inside, or the stripe next to it would show along the edge.
        const val GLOW_LOW_U = 0.5f / 128
        const val GLOW_HIGH_U = 63.5f / 128
        const val GLOW_LOW_V = 0.5f / 64
        const val GLOW_HIGH_V = 63.5f / 64
        const val RING_SIDES = 28
        val CIRCLE = List(RING_SIDES + 1) { (Mth.TWO_PI * (it % RING_SIDES) / RING_SIDES).toDouble().let { a -> Mth.cos(a) to Mth.sin(a) } }
    }
}
