package alsderda.advancednodes.client

import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.render.ProcessingStorageRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.world.phys.Vec3

/** Nodeworks' Processing Storage renderer, with the light at the bottom always blue. In the network's
 *  color it would hide the blue of the texture, the only thing that tells the Advanced one apart. */
class AdvancedStorageRenderer(context: BlockEntityRendererProvider.Context) : ProcessingStorageRenderer(context) {

    override fun extractConnectable(
        blockEntity: ProcessingStorageBlockEntity, state: RenderState, partialTicks: Float,
        cameraPosition: Vec3, breakProgress: ModelFeatureRenderer.CrumblingOverlay?,
    ) {
        super.extractConnectable(blockEntity, state, partialTicks, cameraPosition, breakProgress)
        state.networkColor = LIGHT
    }

    private companion object {
        const val LIGHT = 0x3030D8
    }
}
