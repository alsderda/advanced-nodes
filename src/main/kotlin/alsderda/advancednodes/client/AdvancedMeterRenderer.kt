package alsderda.advancednodes.client

import alsderda.advancednodes.meter.AdvancedMeter
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import damien.nodeworks.block.StorageMeterBlock
import damien.nodeworks.block.entity.StorageMeterBlockEntity
import damien.nodeworks.render.EmissiveCubeRenderer
import damien.nodeworks.render.StorageMeterRenderer
import damien.nodeworks.platform.FluidStacks
import damien.nodeworks.resource.FluidIds
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.util.FormattedCharSequence
import net.minecraft.world.phys.Vec3

/** Nodeworks' Storage Meter renderer, with the fluid and its count where that draws the item and its count. */
class AdvancedMeterRenderer(context: BlockEntityRendererProvider.Context) : BlockEntityRenderer<StorageMeterBlockEntity, AdvancedMeterRenderer.State> {

    private val meter = StorageMeterRenderer(context)
    private val font = context.font()

    class State : BlockEntityRenderState() {
        val meter = StorageMeterRenderer.MeterState()
        var facing = Direction.NORTH
        var sprite: TextureAtlasSprite? = null
        var tint = 0
        var count: FormattedCharSequence? = null
    }

    override fun createRenderState() = State()

    override fun extractRenderState(entity: StorageMeterBlockEntity, state: State, partialTicks: Float, camera: Vec3, breaking: ModelFeatureRenderer.CrumblingOverlay?) {
        BlockEntityRenderState.extractBase(entity, state, breaking)
        meter.extractRenderState(entity, state.meter, partialTicks, camera, breaking)
        state.facing = entity.blockState.getValue(StorageMeterBlock.FACING)
        state.sprite = null
        state.count = null
        if (!entity.hasController) return
        val fluid = AdvancedMeter.fluidOf(entity) ?: return
        showFluid(entity, state, fluid)
        if (entity.threshold > 0) state.count = Component.literal("${short(entity.displayCount)}/${short(entity.threshold.toLong())}").visualOrderText
    }

    private fun showFluid(entity: StorageMeterBlockEntity, state: State, id: String) {
        val fluid = FluidIds.fluid(id) ?: return
        val model = Minecraft.getInstance().modelManager.fluidStateModelSet.get(fluid.defaultFluidState())
        state.sprite = model.stillMaterial().sprite()
        val level = Minecraft.getInstance().level
        val source = model.fluidTintSource()
        val fluidState = fluid.defaultFluidState()
        state.tint = when {
            source == null -> -1
            FluidIds.hasData(id) -> FluidStacks.of(id, 1000)?.let(source::colorAsStack) ?: -1
            level == null -> source.color(fluidState)
            else -> source.colorInWorld(fluidState, fluidState.createLegacyBlock(), level, entity.blockPos)
        }
    }

    override fun submit(state: State, pose: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        meter.submit(state.meter, pose, collector, camera)
        val sprite = state.sprite ?: return
        pose.pushPose()
        pose.translate(0.5, 0.5, 0.5)
        // South is where nothing has to be turned.
        pose.mulPose(Axis.YP.rotationDegrees(-state.facing.toYRot()))
        val tint = state.tint
        collector.submitCustomGeometry(pose, EmissiveCubeRenderer.BLOCK_ATLAS_TRANSLUCENT_RENDER_TYPE) { at, vertices ->
            fun corner(x: Float, y: Float, u: Float, v: Float) {
                vertices.addVertex(at, x, y, ICON_Z).setUv(u, v).setColor((tint shr 16) and 0xFF, (tint shr 8) and 0xFF, tint and 0xFF, 255)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(at, 0f, 0f, 1f)
            }
            corner(-ICON, ICON, sprite.u0, sprite.v0)
            corner(-ICON, -ICON, sprite.u0, sprite.v1)
            corner(ICON, -ICON, sprite.u1, sprite.v1)
            corner(ICON, ICON, sprite.u1, sprite.v0)
        }
        state.count?.let { count ->
            // Where Nodeworks writes an item's count.
            pose.translate(0.17, -0.10, 0.502)
            pose.scale(0.01f, -0.01f, 0.01f)
            collector.submitText(pose, -font.width(count).toFloat(), 0f, count, true, Font.DisplayMode.POLYGON_OFFSET, FULL_BRIGHT, -1, 0, 0)
        }
        pose.popPose()
    }

    /** As Nodeworks shortens the count of an item. */
    private fun short(count: Long): String = when {
        count >= 1_000_000 -> "%.1fM".format(count / 1_000_000.0)
        count >= 1_000 -> "%.1fK".format(count / 1_000.0)
        else -> count.toString()
    }

    private companion object {
        /** Half the size of the item icon. */
        const val ICON = 0.17f
        const val ICON_Z = 0.501f
        const val FULL_BRIGHT = 0xF000F0
    }
}
