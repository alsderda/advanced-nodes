package alsderda.advancednodes.client

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.star.MicroStarBlock
import alsderda.advancednodes.star.MicroStarBlockEntity
import alsderda.advancednodes.star.MicroStars
import alsderda.advancednodes.star.StarLook
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.resources.Identifier
import net.minecraft.util.Mth
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Vector3f

/**
 * The stars that circle in a finished Micro Star Storage. The game only asks for blocks in chunk sections the player can
 * see. So one block per section draws the stars that are in that section right now, and the other blocks do nothing.
 */
class MicroStarRenderer : BlockEntityRenderer<MicroStarBlockEntity, MicroStarRenderer.State> {

    class State : BlockEntityRenderState() {
        /** From the block that draws to the center of the cube. */
        val center = Vector3f()
        var view: StarView? = null
        var style = StarStyle.SUNS
    }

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
        val now = StarClock.now(partialTicks)
        look.update(now)
        val preview = StarStyleCommand.preview
        val style = StarStyleCommand.style
        val seed = (Mth.getSeed(corner) and 0xFFFF) / 1000.0

        fun isHere(at: Vector3f): Boolean {
            fun same(corner: Int, offset: Float, own: Int) =
                SectionPos.blockToSectionCoord(Mth.floor(corner + HALF + offset.toDouble())) == SectionPos.blockToSectionCoord(own)
            return same(corner.x, at.x, pos.x) && same(corner.y, at.y, pos.y) && same(corner.z, at.z, pos.z)
        }
        val count = preview?.first?.toFloat() ?: look.count
        val stars = (0 until StarLook.MAX_COUNT).filter { it < count }.map { index ->
            val at = style.place(seed, index, now)
            ShownStar(index, (count - index).coerceAtMost(1f), at, isHere(at))
        }
        val hasCenter = isHere(Vector3f())
        if (!hasCenter && stars.none { it.isHere }) return
        state.style = style
        state.center.set((corner.x - pos.x + HALF).toFloat(), (corner.y - pos.y + HALF).toFloat(), (corner.z - pos.z + HALF).toFloat())
        state.view = StarView(stars, hasCenter, now, seed, preview?.second ?: look.brightness, centerOf(corner).closerThan(camera, DETAIL_DISTANCE))
    }

    private fun cornerFor(entity: MicroStarBlockEntity) =
        entity.level?.takeIf { MicroStarBlock.isFirstInSection(entity.blockState, entity.blockPos) }?.let { MicroStarBlock.cornerOf(it, entity.blockPos) }

    override fun submit(state: State, pose: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        val view = state.view ?: return
        val eye = Vector3f(
            (camera.pos.x - state.blockPos.x).toFloat(), (camera.pos.y - state.blockPos.y).toFloat(), (camera.pos.z - state.blockPos.z).toFloat(),
        ).sub(state.center)
        pose.pushPose()
        pose.translate(state.center.x, state.center.y, state.center.z)
        collector.submitCustomGeometry(pose, SOLID) { at, vertices -> state.style.solid(view, SolidCanvas(at, vertices, eye)) }
        // Adds light and leaves the depth alone. It is drawn before the glass, which would hide it otherwise.
        collector.order(1).submitCustomGeometry(pose, RenderTypes.dragonRays()) { at, vertices -> state.style.light(view, LightCanvas(at, vertices, eye, camera.orientation)) }
        pose.popPose()
    }

    private companion object {
        const val HALF = MicroStars.SIZE / 2
        val SOLID = RenderTypes.beaconBeam(Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, "textures/block/micro_star.png"), false)
        /** Further away nobody sees the small parts. */
        const val DETAIL_DISTANCE = 32.0

        fun centerOf(corner: BlockPos): Vec3 = Vec3.atLowerCornerOf(corner.offset(HALF, HALF, HALF))
    }
}
