package alsderda.advancednodes.client

import damien.nodeworks.compat.renderItem
import damien.nodeworks.screen.NineSlice
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack

/** A square Nodeworks-style button showing an item, drawn pressed while [selected]. */
class ItemIconButton(
    x: Int, y: Int, size: Int,
    var icon: ItemStack,
    label: Component,
    var selected: Boolean = false,
    private val onPress: () -> Unit,
) : AbstractWidget(x, y, size, size, label) {

    override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        val slice = when {
            selected -> NineSlice.BUTTON_ACTIVE
            isHovered && active -> NineSlice.BUTTON_HOVER
            else -> NineSlice.BUTTON
        }
        slice.draw(graphics, x, y, width, height)
        val scale = (width - 4) / 16f
        graphics.pose().pushMatrix()
        graphics.pose().translate(x + 2f, y + 2f)
        graphics.pose().scale(scale, scale)
        graphics.renderItem(icon, 0, 0)
        graphics.pose().popMatrix()
    }

    override fun onClick(event: MouseButtonEvent, doubleClick: Boolean) = onPress()

    override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
}
