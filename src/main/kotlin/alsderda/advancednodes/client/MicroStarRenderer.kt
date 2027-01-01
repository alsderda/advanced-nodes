package alsderda.advancednodes.client

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.star.MicroStarBlock
import alsderda.advancednodes.star.MicroStarBlockEntity
import alsderda.advancednodes.star.MicroStars
import alsderda.advancednodes.star.StarLook
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.resources.Identifier
import net.minecraft.util.Mth
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.cos
import kotlin.math.sin

/**
 * The stars that circle in a finished Micro Star Storage. The game only asks for blocks in chunk sections the player can
 * see. So one block per section draws the stars that are in that section right now, and the other blocks do nothing.
 */
class MicroStarRenderer : BlockEntityRenderer<MicroStarBlockEntity, MicroStarRenderer.State> {

    class State : BlockEntityRenderState() {
        /** From the block that draws to the center of the cube. */
        val center = Vector3f()
        val stars = ArrayList<Star>(StarLook.MAX_COUNT)
        var time = 0.0
        var seed = 0.0
        var glow = 0f
        var hasTrails = false
    }

    /** [size] is below 1 while it appears or goes out. [at] is from the center. */
    class Star(val index: Int, val size: Float, val at: Vector3f)

    override fun createRenderState() = State()

    override fun getRenderBoundingBox(entity: MicroStarBlockEntity): AABB {
        val corner = cornerFor(entity) ?: return AABB(entity.blockPos)
        return AABB.encapsulatingFullBlocks(corner, corner.offset(MicroStars.SIZE - 1, MicroStars.SIZE - 1, MicroStars.SIZE - 1))
    }

    // From the center, so all stars of a cube in several sections vanish at the same distance.
    override fun shouldRender(entity: MicroStarBlockEntity, camera: Vec3): Boolean =
        cornerFor(entity)?.let { centerOf(it).closerThan(camera, viewDistance.toDouble()) } == true

    override fun extractRenderState(entity: MicroStarBlockEntity, state: State, partialTicks: Float, camera: Vec3, breaking: ModelFeatureRenderer.CrumblingOverlay?) {
        BlockEntityRenderState.extractBase(entity, state, breaking)
        val level = entity.level ?: return
        val pos = entity.blockPos
        val corner = cornerFor(entity) ?: return
        val look = (level.getBlockEntity(corner) as? MicroStarBlockEntity)?.shown ?: return
        val now = level.gameTime + partialTicks.toDouble()
        look.update(now)

        state.center.set((corner.x - pos.x + HALF).toFloat(), (corner.y - pos.y + HALF).toFloat(), (corner.z - pos.z + HALF).toFloat())
        state.time = now
        state.seed = (Mth.getSeed(corner) and 0xFFFF) / 1000.0
        state.glow = look.brightness
        state.hasTrails = centerOf(corner).closerThan(camera, TRAIL_DISTANCE)
        for (index in 0 until StarLook.MAX_COUNT) {
            val size = (look.count - index).coerceIn(0f, 1f)
            if (size == 0f) break
            val at = StarOrbits.at(index, now, state.seed, Vector3f())
            fun isHere(corner: Int, offset: Float, own: Int) =
                SectionPos.blockToSectionCoord(Mth.floor(corner + HALF + offset.toDouble())) == SectionPos.blockToSectionCoord(own)
            if (isHere(corner.x, at.x, pos.x) && isHere(corner.y, at.y, pos.y) && isHere(corner.z, at.z, pos.z)) state.stars += Star(index, size, at)
        }
    }

    private fun cornerFor(entity: MicroStarBlockEntity) =
        entity.level?.takeIf { MicroStarBlock.isFirstInSection(entity.blockState, entity.blockPos) }?.let { MicroStarBlock.cornerOf(it, entity.blockPos) }

    override fun submit(state: State, pose: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        if (state.stars.isEmpty()) return
        pose.pushPose()
        pose.translate(state.center.x, state.center.y, state.center.z)
        collector.submitCustomGeometry(pose, CORE) { at, vertices -> for (star in state.stars) core(at, vertices, state, star) }
        val eye = Vector3f(
            (camera.pos.x - state.blockPos.x).toFloat(), (camera.pos.y - state.blockPos.y).toFloat(), (camera.pos.z - state.blockPos.z).toFloat(),
        ).sub(state.center)
        // Adds light and leaves the depth alone. It is drawn before the glass, which would hide it otherwise.
        collector.submitCustomGeometry(pose, RenderTypes.dragonRays()) { at, vertices ->
            for (star in state.stars) {
                halo(at, vertices, state, star, camera.orientation)
                if (state.hasTrails) trail(at, vertices, state, star, eye)
            }
        }
        pose.popPose()
    }

    /** Two cubes through each other, tumbling. */
    private fun core(pose: PoseStack.Pose, vertices: VertexConsumer, state: State, star: Star) {
        val half = Mth.lerp(state.glow, 0.08f, 0.12f) * star.size
        val tumble = (state.time * 0.04 + star.index).rem(Math.PI * 2).toFloat()
        val color = coreColor(TINTS[star.index], state.glow)
        val turn = Quaternionf()
        val corner = Vector3f()
        for (cube in 0..1) {
            turn.rotationXYZ(tumble, tumble * 2, 0f)
            if (cube == 1) turn.rotateXYZ(QUARTER, QUARTER, 0f)
            for (i in CUBE.indices step 3) {
                corner.set(CUBE[i], CUBE[i + 1], CUBE[i + 2]).mul(half).rotate(turn).add(star.at)
                val of = i / 3 % 4
                vertices.addVertex(pose, corner.x, corner.y, corner.z).setColor(color)
                    .setUv(if (of == 1 || of == 2) 1f else 0f, if (of >= 2) 1f else 0f)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(pose, 0f, 1f, 0f)
            }
        }
    }

    private fun halo(pose: PoseStack.Pose, vertices: VertexConsumer, state: State, star: Star, facing: Quaternionf) {
        val tint = TINTS[star.index]
        val pulse = 1f + 0.08f * sin(state.time * 0.11 + star.index * 1.9).toFloat()
        val radius = Mth.lerp(state.glow, 0.34f, 0.65f) * star.size * pulse
        val bright = Mth.lerp(state.glow, 0.3f, 0.85f)
        val right = Vector3f(1f, 0f, 0f).rotate(facing)
        val up = Vector3f(0f, 1f, 0f).rotate(facing)
        // In front of the core, which would cut it in half.
        val middle = Vector3f(0f, 0f, 0.21f * star.size).rotate(facing).add(star.at)

        fun point(x: Float, y: Float, alpha: Float) {
            vertices.addVertex(
                pose, middle.x + right.x * x + up.x * y, middle.y + right.y * x + up.y * y, middle.z + right.z * x + up.z * y,
            ).setColor(withAlpha(tint, alpha))
        }
        val inner = radius * 0.35f
        val dim = bright * 0.32f
        for (i in 0 until HALO_SIDES) {
            val (x0, y0) = CIRCLE[i]
            val (x1, y1) = CIRCLE[i + 1]
            point(0f, 0f, bright); point(x0 * inner, y0 * inner, dim); point(x1 * inner, y1 * inner, dim)
            point(x0 * inner, y0 * inner, dim); point(x0 * radius, y0 * radius, 0f); point(x1 * radius, y1 * radius, 0f)
            point(x0 * inner, y0 * inner, dim); point(x1 * radius, y1 * radius, 0f); point(x1 * inner, y1 * inner, dim)
        }
        // The rays of a Nether Star.
        val ray = radius * 1.25f
        val width = radius * 0.07f
        for (i in 0..3) {
            val x = if (i == 0) 1f else if (i == 2) -1f else 0f
            val y = if (i == 1) 1f else if (i == 3) -1f else 0f
            point(y * width, -x * width, bright); point(x * ray, y * ray, 0f); point(-y * width, x * width, bright)
        }
    }

    /** Where it just was, which shows the orbit it is on. */
    private fun trail(pose: PoseStack.Pose, vertices: VertexConsumer, state: State, star: Star, eye: Vector3f) {
        val tint = TINTS[star.index]
        val length = Mth.lerp(state.glow, 22f, 46f)
        val bright = Mth.lerp(state.glow, 0.2f, 0.6f) * star.size
        val width = Mth.lerp(state.glow, 0.045f, 0.075f) * star.size
        var from = star.at
        var fromSide: Vector3f? = null
        for (i in 1..TRAIL_PARTS) {
            val to = StarOrbits.at(star.index, state.time - length * i / TRAIL_PARTS, state.seed, Vector3f())
            // Flat towards the eye, so it is as wide from everywhere.
            val side = Vector3f(eye).sub(to).cross(Vector3f(to).sub(from)).normalize()
            val start = fromSide ?: side
            val near = 1f - (i - 1f) / TRAIL_PARTS
            val far = 1f - i.toFloat() / TRAIL_PARTS
            val origin = from
            fun point(at: Vector3f, side: Vector3f, share: Float, way: Float) {
                vertices.addVertex(pose, at.x + side.x * width * share * way, at.y + side.y * width * share * way, at.z + side.z * width * share * way)
                    .setColor(withAlpha(tint, bright * share * share))
            }
            point(origin, start, near, -1f); point(to, side, far, -1f); point(to, side, far, 1f)
            point(origin, start, near, -1f); point(to, side, far, 1f); point(origin, start, near, 1f)
            from = to
            fromSide = side
        }
    }

    private companion object {
        const val HALF = MicroStars.SIZE / 2
        val CORE = RenderTypes.beaconBeam(Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, "textures/block/micro_star.png"), false)
        const val FULL_BRIGHT = 0xF000F0
        const val QUARTER = (Math.PI / 4).toFloat()
        /** Further away nobody sees them. */
        const val TRAIL_DISTANCE = 32.0
        const val TRAIL_PARTS = 14
        const val HALO_SIDES = 12
        val CIRCLE = List(HALO_SIDES + 1) { (Math.PI * 2 * it / HALO_SIDES).let { a -> cos(a).toFloat() to sin(a).toFloat() } }
        val TINTS = intArrayOf(0xFFE08A, 0x6FC4FF, 0xB07AFF, 0x6CFFCB, 0xFF9460, 0xFF7AC2)

        /** The corners of each side of a cube, in the order that faces outwards. */
        val CUBE = floatArrayOf(
            -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f, 1f, -1f, 1f, 1f,
            1f, -1f, -1f, -1f, -1f, -1f, -1f, 1f, -1f, 1f, 1f, -1f,
            1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f, 1f, 1f,
            -1f, -1f, -1f, -1f, -1f, 1f, -1f, 1f, 1f, -1f, 1f, -1f,
            -1f, 1f, 1f, 1f, 1f, 1f, 1f, 1f, -1f, -1f, 1f, -1f,
            -1f, -1f, -1f, 1f, -1f, -1f, 1f, -1f, 1f, -1f, -1f, 1f,
        )

        fun centerOf(corner: BlockPos): Vec3 = Vec3.atLowerCornerOf(corner.offset(HALF, HALF, HALF))

        fun withAlpha(rgb: Int, alpha: Float): Int = (alpha * 255).toInt().coerceIn(0, 255) shl 24 or rgb

        /** A dim ember of its color while the storage is empty, nearly white when it is full. */
        fun coreColor(rgb: Int, glow: Float): Int {
            fun channel(shift: Int): Int {
                val full = rgb shr shift and 0xFF
                return Mth.lerp(glow, full * 0.6f, 255 - (255 - full) * 0.2f).toInt() shl shift
            }
            return 0xFF shl 24 or channel(16) or channel(8) or channel(0)
        }
    }
}
