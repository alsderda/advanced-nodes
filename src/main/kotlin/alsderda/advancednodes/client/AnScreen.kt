package alsderda.advancednodes.client

import damien.nodeworks.compat.drawString
import damien.nodeworks.compat.hasControlDownCompat
import damien.nodeworks.compat.hasShiftDownCompat
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderComponentTooltip
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.ChannelPickerWidget
import damien.nodeworks.screen.widget.FacePickerWidget
import damien.nodeworks.screen.widget.ScrollableCountField
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.renderer.Rect2i
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.Style
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.AbstractContainerMenu
import org.lwjgl.glfw.GLFW

/**
 * What Advanced Nodes' own screens share: Nodeworks' window, text fields that keep their
 * keys to themselves, the pop-ups of the channel and face pickers, and tooltips drawn last.
 */
abstract class AnScreen<M : AbstractContainerMenu>(menu: M, inventory: Inventory, title: Component, width: Int, height: Int) :
    AbstractContainerScreen<M>(menu, inventory, title, width, height) {

    private var tooltip: List<Component> = emptyList()
    private val channelPickers = ArrayList<ChannelPickerWidget>()
    private val facePickers = ArrayList<FacePickerWidget>()
    /** Lists that scroll with the wheel and their bar, set up by the subclass. */
    protected open val panes: List<ScrollPane> get() = emptyList()
    private val tips = ArrayList<Pair<AbstractWidget, () -> List<String>>>()

    private var beside = 0

    init {
        inventoryLabelY = -9999
        titleLabelY = -9999
    }

    override fun init() {
        super.init()
        clearWidgets()
        channelPickers.clear()
        facePickers.clear()
        tips.clear()
        beside = 0
        build()
    }

    /** Add the widgets, called whenever the screen is laid out. */
    protected abstract fun build()

    protected open fun drawFrame(graphics: GuiGraphicsExtractor) =
        NineSlice.WINDOW_FRAME.draw(graphics, leftPos, topPos, imageWidth, imageHeight)

    /** The stripe over the title bar, null for the plain one. */
    protected open val titleColor: Int? get() = null

    protected open fun drawTitle(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val color = titleColor
        if (color == null) NineSlice.drawTitleBar(graphics, font, title, leftPos, topPos, imageWidth, TITLE_H)
        else NineSlice.drawTitleBar(graphics, font, title, leftPos, topPos, imageWidth, TITLE_H, color)
    }

    /** Draw behind the slots, inside the window frame and title bar. */
    protected abstract fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int)

    internal fun <T : AbstractWidget> add(widget: T, tip: (() -> List<String>)? = null): T {
        addRenderableWidget(widget)
        if (tip != null) tips += widget to tip
        if (widget is ChannelPickerWidget) channelPickers += widget
        if (widget is FacePickerWidget) facePickers += widget
        // Not widgets of the screen themselves, only their pop-ups are needed.
        ((widget as? SidePicker)?.picker as? ChannelPickerWidget)?.let { channelPickers += it }
        ((widget as? SidePicker)?.picker as? FacePickerWidget)?.let { facePickers += it }
        return widget
    }

    /** Adds the button [make] gives for a position, under the last one to the left of the window. */
    protected fun <T : AbstractWidget> addBeside(make: (Int, Int) -> T, tip: (() -> List<String>)? = null): T {
        val x = leftPos - SideToggle.SIZE - SideToggle.TO_WINDOW
        val y = topPos + BESIDE_Y + beside++ * (SideToggle.SIZE + SideToggle.GAP)
        // Long lines would leave the screen, there is less room beside the window.
        return add(make(x, y), tip?.let { lines -> { lines().flatMap(::wrap) } })
    }

    private fun wrap(line: String): List<String> = font.splitter.splitLines(line, TIP_W, Style.EMPTY).map { it.string }

    /** Where the buttons of [addBeside] are, for JEI to keep clear of. */
    fun besideArea(): List<Rect2i> = if (beside == 0) emptyList() else
        listOf(Rect2i(leftPos - SideToggle.SIZE - SideToggle.TO_WINDOW, topPos + BESIDE_Y, SideToggle.SIZE, beside * (SideToggle.SIZE + SideToggle.GAP)))

    /** A text field that keeps [value] over a re-layout through [onChange]. */
    internal fun textField(x: Int, y: Int, w: Int, hint: String, value: String, max: Int = 64, onChange: (String) -> Unit): EditBox =
        add(EditBox(font, leftPos + x, topPos + y, w, 14, Component.literal(hint)).also {
            it.setMaxLength(max)
            it.setTextColor(WHITE)
            it.setHint(Component.literal(hint).withStyle(ChatFormatting.DARK_GRAY))
            it.value = value
            it.setResponder(onChange)
        })

    protected fun pickerOpen() = channelPickers.any { it.expanded } || facePickers.any { it.expanded }

    /** Show [lines] at the mouse, the first as the heading. */
    internal fun tooltip(lines: List<String>) {
        tooltip = lines.mapIndexed { i, s -> Component.literal(s).also { if (i > 0) it.withStyle(ChatFormatting.GRAY) } }
    }

    protected fun tooltipOf(lines: List<Component>) {
        tooltip = lines
    }

    /** [text] cut to [width] pixels. */
    protected fun fit(text: String, width: Int): String = font.fit(text, width)

    internal fun label(graphics: GuiGraphicsExtractor, text: String, x: Int, y: Int, color: Int = LABEL_GRAY) =
        graphics.drawString(font, text, leftPos + x, topPos + y, color)

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.extractBackground(graphics, mouseX, mouseY, partialTick)
        tooltip = emptyList()
        drawFrame(graphics)
        drawTitle(graphics, mouseX, mouseY)
        // Every element is compared with all before it in its stratum, and the window is many tiles.
        graphics.nextStratum()
        drawPanel(graphics, mouseX, mouseY)
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        // What a list lies over neither lights up nor shows its tooltip. A held item is drawn at
        // the mouse there, so it keeps the real one.
        val hidden = covered(mouseX, mouseY)
        if (hidden && menu.carried.isEmpty) super.extractRenderState(graphics, -1, -1, partialTick)
        else super.extractRenderState(graphics, mouseX, mouseY, partialTick)
        drawOver(graphics, mouseX, mouseY)
        for (p in channelPickers) if (p.visible || p.expanded) p.renderOverlay(graphics, mouseX, mouseY)
        for (p in facePickers) p.renderOverlay(graphics, mouseX, mouseY)
        if (pickerOpen() || hidden) return
        tips.firstOrNull { (w, _) -> w.visible && mouseX in w.x until w.x + w.width && mouseY in w.y until w.y + w.height }?.let { tooltip(it.second()) }
        if (tooltip.isNotEmpty()) graphics.renderComponentTooltip(font, tooltip, mouseX, mouseY)
    }

    /** Whether something drawn by [drawOver] is under the mouse. */
    protected open fun covered(mouseX: Int, mouseY: Int): Boolean = false

    /** Draw over widgets and slots. */
    protected open fun drawOver(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {}

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        for (p in channelPickers) if (p.expanded && p.handleOverlayClick(event.mouseX, event.mouseY)) return true
        for (p in facePickers) if (p.expanded && p.handleOverlayClick(event.mouseX, event.mouseY)) return true
        (focused as? EditBox)?.let { if (!it.isMouseOver(event.mouseX, event.mouseY)) setFocused(null) }
        if (panes.any { it.clicked(event.mouseX.toInt(), event.mouseY.toInt()) }) return true
        if (panelClicked(event)) return true
        return super.mouseClicked(event, doubleClick)
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean =
        panes.any { it.dragged(event.mouseY.toInt()) } || super.mouseDragged(event, dragX, dragY)

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        panes.forEach { it.released() }
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean =
        panes.any { it.scrolled(mouseX.toInt(), mouseY.toInt(), scrollY) } ||
            // Container screens don't pass the wheel on to their widgets.
            getChildAt(mouseX, mouseY).filter { it.mouseScrolled(mouseX, mouseY, scrollX, scrollY) }.isPresent ||
            super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

    /** A click no picker took, before widgets and slots see it. True to keep it. */
    protected open fun panelClicked(event: MouseButtonEvent): Boolean = false

    override fun keyPressed(event: KeyEvent): Boolean {
        val box = focused as? EditBox ?: return super.keyPressed(event)
        when (event.key) {
            GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> setFocused(null)
            GLFW.GLFW_KEY_TAB -> return super.keyPressed(event)
            // Kept here even when the field has no use for it, or E would close the screen.
            else -> box.keyPressed(event)
        }
        return true
    }

    companion object {
        const val TITLE_H = 20
        private const val BESIDE_Y = TITLE_H + 2
        private const val TIP_W = 220
        const val LABEL_GRAY = 0xFFAAAAAA.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        const val PROBLEM = 0xFFFF8866.toInt()
    }
}

/** [text] cut to [width] pixels. */
internal fun Font.fit(text: String, width: Int): String =
    if (width(text) <= width) text else plainSubstrByWidth(text, width - width("...")) + "..."

/** The step of an amount of fluid, one more or less is nothing for it. */
internal fun fluidStep(): Int = if (hasControlDownCompat()) 10_000 else if (hasShiftDownCompat()) 1000 else 100

internal fun ScrollableCountField.step(by: Int) = setCurrentValue((currentValue.toLong() + by).coerceIn(minValue.toLong(), maxValue.toLong()).toInt())

internal fun ScrollableCountField.stepFluid(up: Boolean) {
    // From 1 to the round number, not one past it.
    step((if (up) fluidStep() else -fluidStep()) - if (currentValue == 1) 1 else 0)
}

/** Its own scrolling is made for items. */
internal fun ScrollableCountField.scrollFluid(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
    if (!isMouseOver(mouseX, mouseY)) return false
    // macOS turns the wheel sideways while Shift is held.
    stepFluid((if (scrollY != 0.0) scrollY else -scrollX) > 0)
    return true
}

internal fun click() = Minecraft.getInstance().soundManager.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f))

/** A Nodeworks-style text button that can stay pressed. */
class ChoiceButton(x: Int, y: Int, w: Int, h: Int, var text: String, var selected: Boolean = false, private val selectedColor: Int = 0xFFFFFFFF.toInt(), private val onPress: () -> Unit) :
    AbstractWidget(x, y, w, h, Component.literal(text)) {

    override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        val slice = when {
            selected -> NineSlice.BUTTON_ACTIVE
            isHovered && active -> NineSlice.BUTTON_HOVER
            else -> NineSlice.BUTTON
        }
        slice.draw(graphics, x, y, width, height)
        val font = Minecraft.getInstance().font
        val color = if (!active) 0xFF777777.toInt() else if (selected) selectedColor else 0xFFFFFFFF.toInt()
        graphics.drawString(font, text, x + (width - font.width(text)) / 2, y + (height - font.lineHeight) / 2 + 1, color)
    }

    override fun onClick(event: MouseButtonEvent, doubleClick: Boolean) = onPress()

    override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
}

/** Nodeworks' on/off toggle. */
class ToggleButton(x: Int, y: Int, name: String, var on: Boolean, private val onChange: (Boolean) -> Unit) :
    AbstractWidget(x, y, 48, 16, Component.literal(name)) {

    override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        (if (on) NineSlice.TOGGLE_ACTIVE else NineSlice.TOGGLE_INACTIVE).draw(graphics, x, y, width, height)
        if (!active) graphics.fill(x, y, x + width, y + height, INACTIVE)
    }

    override fun onClick(event: MouseButtonEvent, doubleClick: Boolean) {
        on = !on
        onChange(on)
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)

    private companion object {
        const val INACTIVE = 0xA0202020.toInt()
    }
}
