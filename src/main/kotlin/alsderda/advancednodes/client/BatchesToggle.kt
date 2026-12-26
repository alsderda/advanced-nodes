package alsderda.advancednodes.client

import alsderda.advancednodes.network.SetWorkInBatchesPayload
import alsderda.advancednodes.policy.worksInBatches
import alsderda.advancednodes.text
import alsderda.advancednodes.trLines
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.Icons
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.renderer.Rect2i
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component

/** The button beside the screens of Nodeworks' own Handlers that sets whether they work in batches. */
class BatchesToggle(windowLeft: Int, windowTop: Int, containerId: Int, private val pos: BlockPos) :
    SideToggle(area(windowLeft, windowTop).x, area(windowLeft, windowTop).y, Icons.FILTER_RECIPES, text("handler.batches"), { isOn(pos) }, {
        PlatformServices.clientNetworking.sendToServer(SetWorkInBatchesPayload(containerId, !isOn(pos)))
    }) {

    private var shown: Boolean? = null

    override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.extractWidgetRenderState(graphics, mouseX, mouseY, partialTick)
        val now = isOn(pos)
        if (now == shown) return
        shown = now
        setTooltip(Tooltip.create(Component.literal(trLines(if (now) "handler.batches.on.tip" else "handler.batches.off.tip").joinToString("\n"))))
    }

    companion object {
        private fun isOn(pos: BlockPos): Boolean =
            (Minecraft.getInstance().level?.getBlockEntity(pos) as? ProcessingHandlerBlockEntity)?.worksInBatches == true

        /** Where it is, for a window at [windowLeft] and [windowTop]. */
        fun area(windowLeft: Int, windowTop: Int) = Rect2i(windowLeft - SIZE - TO_WINDOW, windowTop + 22, SIZE, SIZE)
    }
}
