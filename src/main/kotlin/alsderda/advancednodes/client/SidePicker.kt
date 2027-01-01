package alsderda.advancednodes.client

import damien.nodeworks.compat.drawString
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.ChannelPickerWidget
import damien.nodeworks.screen.widget.FacePickerWidget
import damien.nodeworks.screen.widget.RelDir
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.world.item.DyeColor

/** A button beside the window that opens the pop-up of one of Nodeworks' pickers. Only the pop-up of [picker] is used,
 *  the button shows what is chosen itself, with a [mark] to tell two of them apart. */
class SidePicker private constructor(
    x: Int, y: Int, label: Component, private val mark: SideMark, val picker: AbstractWidget,
    private val icon: (GuiGraphicsExtractor, Int, Int) -> Unit,
) : AbstractWidget(x, y, SideToggle.SIZE, SideToggle.SIZE, label) {

    init {
        // Keeps the channel picker from adding its own tooltip, see AnScreen.
        picker.visible = false
    }

    override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        (if (isHovered) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, x, y, width, height)
        icon(graphics, x + INSET, y + INSET)
        mark.draw(graphics, x, y)
    }

    override fun onClick(event: MouseButtonEvent, doubleClick: Boolean) = picker.onClick(event, doubleClick)

    override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)

    companion object {
        private const val INSET = 2

        fun channel(x: Int, y: Int, label: Component, mark: SideMark, color: () -> DyeColor, pick: (DyeColor) -> Unit): SidePicker {
            val picker = ChannelPickerWidget(x + INSET, y + INSET, color()) { if (it != null) pick(it) }
            return SidePicker(x, y, label, mark, picker) { graphics, ix, iy ->
                // Someone else may have changed it.
                if (!picker.expanded && picker.currentColor != color()) picker.setColor(color())
                Icons.WHITE_WOOL.drawTinted(graphics, ix, iy, color().textureDiffuseColor and 0xFFFFFF)
            }
        }

        /** [none] draws the icon for no side. */
        fun face(x: Int, y: Int, label: Component, mark: SideMark, chosen: () -> RelDir?, none: (GuiGraphicsExtractor, Int, Int) -> Unit, pick: (RelDir?) -> Unit): SidePicker =
            SidePicker(x, y, label, mark, FacePickerWidget(x + INSET, y + INSET, chosen(), pick)) { graphics, ix, iy ->
                val face = chosen()
                if (face == null) none(graphics, ix, iy)
                else {
                    when (face) {
                        RelDir.UP -> Icons.FACE_TOP
                        RelDir.DOWN -> Icons.FACE_BOTTOM
                        RelDir.FRONT -> Icons.FACE_FRONT
                        RelDir.BACK, RelDir.LEFT, RelDir.RIGHT -> Icons.FACE_SIDE
                    }.draw(graphics, ix, iy)
                    // Clear of the mark.
                    graphics.drawString(Minecraft.getInstance().font, face.letter, ix + 3, iy + 2, 0xFFFFFFFF.toInt(), true)
                }
            }
    }
}
