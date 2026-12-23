package alsderda.advancednodes.client

import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.meter.AdvancedMeterMenu
import alsderda.advancednodes.meter.MeterSettings
import alsderda.advancednodes.network.SetStorageMeterPayload
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
import damien.nodeworks.block.entity.StorageMeterBlockEntity
import damien.nodeworks.compat.hasControlDownCompat
import damien.nodeworks.compat.hasShiftDownCompat
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderItem
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.ChannelPickerWidget
import damien.nodeworks.screen.widget.JobStatusIndicator
import damien.nodeworks.screen.widget.ScrollableCountField
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.renderer.Rect2i
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.material.Fluid
import java.text.NumberFormat

/** Nodeworks' Storage Meter screen, whose slot also takes a fluid, with a button between a bucket and the fluid in it. */
class AdvancedMeterScreen(menu: AdvancedMeterMenu, inventory: Inventory, title: Component) :
    AnScreen<AdvancedMeterMenu>(menu, inventory, title, WIDTH, HEIGHT) {

    companion object {
        private const val WIDTH = 176
        private const val LABEL_Y = 25
        private const val ROW_Y = 37
        private const val SLOT = 18
        private const val SLOT_X = 9
        private const val TOGGLE = 14
        private const val TOGGLE_X = SLOT_X + SLOT + 2
        private const val STEP = 14
        private const val MINUS_X = TOGGLE_X + TOGGLE + 6
        private const val FIELD_X = MINUS_X + STEP + 2
        private const val FIELD_W = 64
        private const val PLUS_X = FIELD_X + FIELD_W + 2
        private const val PICKER_X = PLUS_X + STEP + 6
        private const val STATUS_Y = 59
        private const val AUTOCRAFT_Y = 71
        private const val AUTOCRAFT_W = 48
        private const val TOP_H = 92
        private const val INVENTORY_PANEL_Y = TOP_H + 2
        private const val HEIGHT = INVENTORY_PANEL_Y + 94
        private const val GAP = 6
        private const val FADED = 0xFF777777.toInt()
        private const val HOVER = 0x80FFFFFF.toInt()
        /** Ticks without a change until a typed or scrolled amount is sent, so the meter doesn't switch on every step. */
        private const val SETTLE = 10
    }

    private var settings = menu.data.settings
    private var sent = settings
    private var unchanged = 0
    private lateinit var amount: ScrollableCountField
    private val status = JobStatusIndicator(0, 0, WIDTH - SLOT_X - GAP)
    private val meter get() = Minecraft.getInstance().level?.getBlockEntity(menu.data.pos) as? StorageMeterBlockEntity

    private fun change(next: MeterSettings) {
        settings = next
        send()
    }

    private fun send() {
        if (settings == sent) return
        sent = settings
        PlatformServices.clientNetworking.sendToServer(SetStorageMeterPayload(menu.containerId, settings))
    }

    fun watch(item: ItemStack) = target(settings.of(item))

    fun watch(fluid: Fluid) = target(settings.of(fluid))

    private fun target(next: MeterSettings) {
        change(next)
        rebuildWidgets()
    }

    /** The slot for what to watch, where JEI may drop something. */
    fun targetArea() = Rect2i(leftPos + SLOT_X + 1, topPos + ROW_Y, 16, 16)

    override fun containerTick() {
        super.containerTick()
        if (++unchanged >= SETTLE) send()
        val meter = meter
        status.setConnected(meter?.networkId != null)
        status.setActive(meter?.hasActiveJob == true)
        status.setErrors(meter?.errorLines ?: emptyList())
        status.setEmittingSignal(meter?.isBelowThreshold == true)
    }

    override fun build() {
        amount = ScrollableCountField(font, leftPos + FIELD_X, topPos + ROW_Y + 1, FIELD_W, STEP, settings.threshold) {
            unchanged = 0
            settings = settings.copy(threshold = it)
        }
        val max = MeterSettings.maxThreshold(settings.isFluid)
        amount.setMaxLength(max.toString().length)
        amount.setValueBounds(0, max)
        add(amount) { trLines(if (settings.isFluid) "meter.amount.fluid.tip" else "meter.amount.tip") }
        add(ChoiceButton(leftPos + MINUS_X, topPos + ROW_Y + 1, STEP, STEP, "-") { step(false) })
        add(ChoiceButton(leftPos + PLUS_X, topPos + ROW_Y + 1, STEP, STEP, "+") { step(true) })

        val color = (ChannelFilter.fromNbtInt(settings.channel) as? ChannelFilter.Color)?.color
        add(ChannelPickerWidget(leftPos + PICKER_X, topPos + ROW_Y, color ?: DyeColor.WHITE, canBeNone = true, initialIsNone = color == null,
            tooltipPrefix = tr("meter.channel")) { picked ->
            change(settings.copy(channel = (picked?.let { ChannelFilter.Color(it) } ?: ChannelFilter.All).toNbtInt()))
        })

        status.x = leftPos + SLOT_X
        status.y = topPos + STATUS_Y
        add(ToggleButton(leftPos + autocraftX() + font.width(tr("meter.autocraft")) + GAP, topPos + AUTOCRAFT_Y, tr("meter.autocraft"),
            settings.autocraft && !settings.isFluid) { change(settings.copy(autocraft = it)) }.also { it.active = !settings.isFluid }) {
            trLines(if (settings.isFluid) "meter.autocraft.fluid.tip" else "meter.autocraft.tip")
        }
    }

    private fun step(up: Boolean) {
        if (settings.isFluid) return amount.stepFluid(up)
        val step = if (hasControlDownCompat()) 64 else if (hasShiftDownCompat()) 10 else 1
        amount.setCurrentValue(amount.currentValue + if (up) step else -step)
    }

    private fun autocraftX() = (WIDTH - font.width(tr("meter.autocraft")) - GAP - AUTOCRAFT_W) / 2

    override fun drawFrame(graphics: GuiGraphicsExtractor) {
        NineSlice.WINDOW_FRAME.draw(graphics, leftPos, topPos, WIDTH, TOP_H)
        NineSlice.WINDOW_FRAME.draw(graphics, leftPos, topPos + INVENTORY_PANEL_Y, WIDTH, HEIGHT - INVENTORY_PANEL_Y)
    }

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        tr(if (settings.isFluid) "meter.amount.fluid" else "meter.amount").let { label(graphics, it, (WIDTH - font.width(it)) / 2, LABEL_Y) }

        val slot = targetArea()
        NineSlice.SLOT.draw(graphics, slot.x - 1, slot.y - 1, SLOT, SLOT)
        drawTarget(graphics, settings, slot.x, slot.y, 16)
        if (over(slot, mouseX, mouseY)) {
            graphics.fill(slot.x, slot.y, slot.x + 16, slot.y + 16, HOVER)
            tooltip(targetTip())
        }
        settings.counterpart()?.let { other ->
            val button = toggleArea()
            val hover = over(button, mouseX, mouseY)
            (if (hover) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, button.x, button.y, TOGGLE, TOGGLE)
            drawTarget(graphics, other, button.x + 2, button.y + 2, TOGGLE - 4)
            if (hover) tooltip(trLines(if (other.isFluid) "meter.to_fluid.tip" else "meter.to_bucket.tip", nameOf(other)))
        }

        status.render(graphics, font)
        label(graphics, tr("meter.autocraft"), autocraftX(), AUTOCRAFT_Y + 4, if (settings.isFluid) FADED else LABEL_GRAY)

        label(graphics, playerInventoryTitle.string, AdvancedMeterMenu.INVENTORY_X - 1, INVENTORY_PANEL_Y + 4)
        NineSlice.drawPlayerInventory(graphics, leftPos + AdvancedMeterMenu.INVENTORY_X - 1, topPos + AdvancedMeterMenu.INVENTORY_Y - 1, 4)
    }

    private fun drawTarget(graphics: GuiGraphicsExtractor, target: MeterSettings, x: Int, y: Int, size: Int) {
        if (target.fluid != null) return PlatformServices.fluidRenderer.render(graphics, FluidRules.idOf(target.fluid), x, y, size)
        if (target.item.isEmpty) return
        graphics.pose().pushMatrix()
        graphics.pose().translate(x.toFloat(), y.toFloat())
        graphics.pose().scale(size / 16f, size / 16f)
        graphics.renderItem(target.item, 0, 0)
        graphics.pose().popMatrix()
    }

    private fun nameOf(target: MeterSettings): Component = target.fluid?.let(FluidRules::nameOf) ?: target.item.hoverName

    private fun targetTip(): List<String> {
        if (!settings.isFluid && settings.item.isEmpty) return trLines("meter.empty.tip")
        // It doesn't count while it is off.
        val count = meter?.takeIf { it.threshold > 0 }?.displayCount ?: return listOf(nameOf(settings).string)
        return listOf(nameOf(settings).string, tr(if (settings.isFluid) "meter.stored.fluid" else "meter.stored", NumberFormat.getIntegerInstance().format(count)))
    }

    override fun drawOver(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) = status.renderTooltip(graphics, font, mouseX, mouseY)

    private fun toggleArea() = Rect2i(leftPos + TOGGLE_X, topPos + ROW_Y + 1, TOGGLE, TOGGLE)

    private fun over(area: Rect2i, mouseX: Int, mouseY: Int) = area.contains(mouseX, mouseY)

    override fun panelClicked(event: MouseButtonEvent): Boolean {
        val mx = event.mouseX.toInt()
        val my = event.mouseY.toInt()
        val below = hoveredSlot
        val other = settings.counterpart()
        when {
            // Shift-clicking an item below watches it, the item stays where it is.
            hasShiftDownCompat() && below != null -> if (below.hasItem()) watch(below.item)
            over(targetArea(), mx, my) -> watch(menu.carried)
            other != null && over(toggleArea(), mx, my) -> target(other)
            else -> return false
        }
        click()
        return true
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean =
        (settings.isFluid && amount.scrollFluid(mouseX, mouseY, scrollY)) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

    /** An amount left empty or too large shows the one that counts. */
    override fun setFocused(focused: GuiEventListener?) {
        val left = this.focused === amount && focused !== amount
        super.setFocused(focused)
        if (left) amount.setCurrentValue(settings.threshold)
    }

    override fun onClose() {
        send()
        super.onClose()
    }
}
