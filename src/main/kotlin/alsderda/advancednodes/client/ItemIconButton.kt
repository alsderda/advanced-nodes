package alsderda.advancednodes.client

import damien.nodeworks.compat.renderItem
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.NineSlice
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack

/** A button beside the window as the Inventory Terminal has them, pressed while [on] and faded while not. */
class SideToggle(x: Int, y: Int, private val icon: Icons, label: Component, private val on: () -> Boolean, private val onPress: () -> Unit) :
    AbstractWidget(x, y, SIZE, SIZE, label) {

    override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        val slice = if (on()) NineSlice.BUTTON_ACTIVE else if (isHovered) NineSlice.BUTTON_HOVER else NineSlice.BUTTON
        slice.draw(graphics, x, y, width, height)
        icon.draw(graphics, x + (SIZE - 16) / 2, y + (SIZE - 16) / 2)
        if (!on()) graphics.fill(x + 2, y + 2, x + SIZE - 2, y + SIZE - 2, FADE)
    }

    override fun onClick(event: MouseButtonEvent, doubleClick: Boolean) = onPress()

    override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)

    companion object {
        const val SIZE = 20
        /** Between two of them, and to the window. */
        const val GAP = 2
        const val TO_WINDOW = 4
        private const val FADE = 0xA0202020.toInt()
    }
}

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
