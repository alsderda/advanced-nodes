package alsderda.advancednodes.client

import alsderda.advancednodes.AdvancedNodes
import damien.nodeworks.compat.blit
import damien.nodeworks.compat.renderItem
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.NineSlice
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack

/** What a button beside the window says with a small sign in its lower right corner. */
enum class SideMark(private val color: Int, private vararg val rows: String) {
    ON(0xFF55E055.toInt(), "......#", ".....##", "#...##.", "##.##..", ".###...", "..#...."),
    OFF(0xFFFF5050.toInt(), "##..##", ".####.", "..##..", ".####.", "##..##"),
    /** On, but for one recipe on each card. */
    PER_CARD(0xFFFFC040.toInt(), "####.", "#####", "#...#", "#####", "#####"),
    HALF(0xFFFFC040.toInt(), "#####", "#...#", "#...#", "#####", "#####"),
    IN(0xFFFFFFFF.toInt(), "..#..", "..#..", "#####", ".###.", "..#.."),
    OUT(0xFFFFFFFF.toInt(), "..#..", ".###.", "#####", "..#..", "..#..");

    /** On the button at [x] and [y], with a dark edge to stand out from the icon. */
    fun draw(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
        val left = x + SideToggle.SIZE - 2 - rows[0].length
        val top = y + SideToggle.SIZE - 2 - rows.size
        fun each(draw: (Int, Int) -> Unit) = rows.forEachIndexed { dy, row -> row.forEachIndexed { dx, c -> if (c == '#') draw(left + dx, top + dy) } }
        each { px, py -> graphics.fill(px - 1, py - 1, px + 2, py + 2, EDGE) }
        each { px, py -> graphics.fill(px, py, px + 1, py + 1, color) }
    }

    private companion object {
        const val EDGE = 0xFF101010.toInt()
    }
}

/** The add-on's own icons for buttons beside the window. */
enum class SideIcon {
    PARALLEL, DISTRIBUTED, FAILED_CRAFTS, SHARED_TIMEOUT, REFILL;

    fun draw(graphics: GuiGraphicsExtractor, x: Int, y: Int) =
        graphics.blit(TEXTURE, x, y, ordinal * 16f, 0f, 16, 16, entries.size * 16, 16)

    private companion object {
        val TEXTURE: Identifier = Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, "textures/gui/side_icons.png")
    }
}

/** A button beside the window as the Inventory Terminal has them, pressed while it is on, faded while [SideMark.OFF]. */
open class SideToggle(x: Int, y: Int, private val icon: (GuiGraphicsExtractor, Int, Int) -> Unit, label: Component, private val state: () -> SideMark, private val onPress: () -> Unit) :
    AbstractWidget(x, y, SIZE, SIZE, label) {

    constructor(x: Int, y: Int, icon: Icons, label: Component, on: () -> Boolean, onPress: () -> Unit) :
        this(x, y, { graphics, ix, iy -> icon.draw(graphics, ix, iy) }, label, { if (on()) SideMark.ON else SideMark.OFF }, onPress)

    override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        val mark = state()
        val off = mark == SideMark.OFF
        val slice = if (!off) NineSlice.BUTTON_ACTIVE else if (isHovered && active) NineSlice.BUTTON_HOVER else NineSlice.BUTTON
        slice.draw(graphics, x, y, width, height)
        icon(graphics, x + (SIZE - 16) / 2, y + (SIZE - 16) / 2)
        if (off) graphics.fill(x + 2, y + 2, x + SIZE - 2, y + SIZE - 2, FADE)
        mark.draw(graphics, x, y)
        if (!active) graphics.fill(x, y, x + SIZE, y + SIZE, FADE)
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

/** A button beside the window like a [SideToggle], for a setting whose icon shows what is set. */
class SideButton(x: Int, y: Int, label: Component, private val icon: (GuiGraphicsExtractor, Int, Int) -> Unit, private val onPress: () -> Unit) :
    AbstractWidget(x, y, SideToggle.SIZE, SideToggle.SIZE, label) {

    override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        (if (isHovered && active) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, x, y, width, height)
        icon(graphics, x + (width - 16) / 2, y + (height - 16) / 2)
        if (!active) graphics.fill(x + 2, y + 2, x + width - 2, y + height - 2, LOCKED)
    }

    override fun onClick(event: MouseButtonEvent, doubleClick: Boolean) = onPress()

    override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)

    private companion object {
        const val LOCKED = 0x50202020
    }
}

/** A square Nodeworks-style button showing an item, drawn pressed while [selected]. */
class ItemIconButton(
    x: Int, y: Int, size: Int,
    private val drawIcon: (GuiGraphicsExtractor) -> Unit,
    label: Component,
    var selected: Boolean = false,
    private val onPress: () -> Unit,
) : AbstractWidget(x, y, size, size, label) {

    constructor(x: Int, y: Int, size: Int, icon: ItemStack, label: Component, selected: Boolean = false, onPress: () -> Unit) :
        this(x, y, size, { it.renderItem(icon, 0, 0) }, label, selected, onPress)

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
        drawIcon(graphics)
        graphics.pose().popMatrix()
    }

    override fun onClick(event: MouseButtonEvent, doubleClick: Boolean) = onPress()

    override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
}

/** A square Nodeworks-style button for a setting, its small [icon] shows what is set. */
class SettingButton(x: Int, y: Int, size: Int, label: Component, private val icon: () -> Icons, private val onPress: () -> Unit) :
    AbstractWidget(x, y, size, size, label) {

    override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        (if (isHovered && active) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, x, y, width, height)
        icon().drawTopLeft(graphics, x + (width - ICON) / 2, y + (height - ICON) / 2, ICON, ICON)
    }

    override fun onClick(event: MouseButtonEvent, doubleClick: Boolean) = onPress()

    override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)

    private companion object {
        const val ICON = 9
    }
}
