package alsderda.advancednodes.client

import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.network.SetToolPayload
import alsderda.advancednodes.text
import alsderda.advancednodes.tool.BuildTool
import alsderda.advancednodes.tool.NetworkTool
import alsderda.advancednodes.tool.ToolMenu
import alsderda.advancednodes.tool.ToolSettings
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
import damien.nodeworks.compat.buttonNum
import damien.nodeworks.compat.drawString
import damien.nodeworks.compat.drawWordWrap
import damien.nodeworks.compat.hasControlDownCompat
import damien.nodeworks.compat.hasShiftDownCompat
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderItem
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.ScrollableCountField
import net.minecraft.ChatFormatting
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.renderer.Rect2i
import net.minecraft.network.chat.Component
import net.minecraft.util.Mth
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.Items
import org.lwjgl.glfw.GLFW

/** The settings of a building tool: the blocks to scroll through, how many to order at once and when.
 *  A click on an empty slot lists the blocks that can go in it. */
class ToolScreen(menu: ToolMenu, inventory: Inventory, title: Component) :
    AnScreen<ToolMenu>(menu, inventory, title, WIDTH, heightOf(menu)) {

    companion object {
        private const val WIDTH = 176
        private const val PAD = 7
        private const val SLOT = 18
        private const val COLUMNS = 9
        private const val STATUS_Y = 25
        private const val BATCH_Y = 38
        private const val ORDER_Y = 54
        private const val INSTANT_Y = 70
        private const val ROW_H = 16
        private val hasInstant get() = AnServerConfig.buildingTools.allowInstant
        private val pickupY get() = if (hasInstant) INSTANT_Y + ROW_H else INSTANT_Y
        private val nodeY get() = pickupY + ROW_H
        /** The Advanced Building Tool turns no pipes into anything. */
        private fun gridY(menu: ToolMenu) = if (menu.data.tool is NetworkTool) nodeY + 24 else nodeY
        /** What the explanation of the configuration mode needs. */
        private const val CONFIGURATION_H = 152
        private const val STEP = 14
        private const val FIELD_W = 44
        private const val TOGGLE_W = 28
        private const val FIELD_X = WIDTH - PAD - STEP - 2 - FIELD_W
        private const val ACTION = 0xFF55FFFF.toInt()
        private const val CONNECTED = 0xFF55E055.toInt()
        private const val HOVER = 0x60FFFFFF
        /** The name of a block that already has a slot. */
        private const val USED = 0xFF888888.toInt()

        private const val LIST_Y = 25

        private fun heightOf(menu: ToolMenu): Int {
            val height = gridY(menu) + Mth.positiveCeilDiv(menu.data.slots, COLUMNS) * SLOT + PAD + 1
            return if (menu.data.tool is NetworkTool) maxOf(height, CONFIGURATION_H) else height
        }
    }

    private var settings = menu.data.settings
    private var sent = settings
    private val tool = menu.data.tool as BuildTool

    /** The empty cell a block is chosen for, null while the list is closed. */
    private var choosing: Int? = null
    private var choices: List<ItemStackTemplate> = emptyList()
    private val list = ScrollPane(SLOT)
    /** Whether the last click opened or closed the list. */
    private var switched = false
    override val panes get() = if (choosing == null) emptyList() else listOf(list)

    /** The cell the mouse went down on, null while no button is held. */
    private var pressed: Int? = null
    /** Whether the mouse has left [pressed] since, which makes it a drag and not a click. */
    private var dragging = false

    private fun cells() = if (settings.configuring) IntRange.EMPTY else 0 until menu.data.slots

    private fun send() {
        if (settings == sent) return
        sent = settings
        PlatformServices.clientNetworking.sendToServer(SetToolPayload(menu.containerId, settings))
    }

    private fun change(next: ToolSettings) {
        settings = next
        send()
    }

    override fun containerTick() {
        super.containerTick()
        // Amounts are sent once a tick, not on every step of the wheel.
        send()
    }

    override fun onClose() {
        send()
        super.onClose()
    }

    private fun choose(cell: Int?) {
        choosing = cell
        switched = true
        if (cell != null) {
            choices = tool.choices(minecraft.player!!.inventory)
            list.rows = choices.size
            list.first = 0
        }
        click()
        rebuildWidgets()
    }

    override fun build() {
        list.place(leftPos + PAD, topPos + LIST_Y, WIDTH - 2 * PAD, (imageHeight - LIST_Y - PAD) / SLOT)
        if (choosing != null) return
        if (tool is NetworkTool) {
            val mode = if (settings.configuring) "tool.configuration" else "tool.building"
            val bricks = ItemStack(Items.BRICKS)
            val icon: (GuiGraphicsExtractor) -> Unit = if (settings.configuring) ToolClient::drawGear else { g -> g.renderItem(bricks, 0, 0) }
            add(ItemIconButton(leftPos + WIDTH - 20, topPos + 2, 16, icon, text(mode), settings.configuring) {
                change(settings.copy(configuring = !settings.configuring))
                rebuildWidgets()
            }) { listOf(tr(mode)) + trLines("$mode.tip") }
        }
        if (settings.configuring) return
        amount(BATCH_Y, settings.batch, 1, "tool.batch.tip") { settings = settings.copy(batch = it) }
        amount(ORDER_Y, settings.orderAt, 0, "tool.order_at.tip") { settings = settings.copy(orderAt = it) }
        if (hasInstant) toggle(INSTANT_Y, settings.instant, "tool.instant.tip") { settings.copy(instant = it) }
        toggle(pickupY, settings.pickup, "tool.pickup.tip") { settings.copy(pickup = it) }
        if (tool is NetworkTool) for ((i, advanced) in listOf(false, true).withIndex()) {
            val node = NetworkTool.nodeOf(advanced).create()
            add(ItemIconButton(leftPos + WIDTH - PAD - 18 * (2 - i), topPos + nodeY, 18, node, node.hoverName, settings.advancedNodes == advanced) {
                change(settings.copy(advancedNodes = advanced))
                rebuildWidgets()
            }) { listOf(node.hoverName.string) + trLines("tool.node.tip") }
        }
    }

    private fun toggle(y: Int, on: Boolean, tip: String, changed: (Boolean) -> ToolSettings) =
        add(ChoiceButton(leftPos + WIDTH - PAD - TOGGLE_W, topPos + y, TOGGLE_W, STEP, tr(if (on) "tool.on" else "tool.off"), on, CONNECTED) {
            change(changed(!on))
            rebuildWidgets()
        }) { trLines(tip) }

    /** A number at the right edge with a button on each side. */
    private fun amount(y: Int, value: Int, min: Int, tip: String, onChange: (Int) -> Unit) {
        val field = ScrollableCountField(font, leftPos + FIELD_X, topPos + y, FIELD_W, STEP, value, onChange)
        field.setValueBounds(min, ToolSettings.MAX_AMOUNT)
        add(field) { trLines(tip) }
        fun step(up: Boolean) {
            val step = step()
            // From 1 to the round number, not one past it.
            val from = if (up && field.currentValue == 1 && step > 1) 0 else field.currentValue
            field.setCurrentValue(from + if (up) step else -step)
        }
        add(ChoiceButton(leftPos + FIELD_X - STEP - 2, topPos + y, STEP, STEP, "-") { step(false) })
        add(ChoiceButton(leftPos + FIELD_X + FIELD_W + 2, topPos + y, STEP, STEP, "+") { step(true) })
    }

    private fun step() = if (hasControlDownCompat()) 64 else if (hasShiftDownCompat()) 10 else 1

    private fun cellX(i: Int) = leftPos + PAD + i % COLUMNS * SLOT
    private fun cellY(i: Int) = topPos + gridY(menu) + i / COLUMNS * SLOT
    private fun cellAt(mx: Int, my: Int): Int? = cells().firstOrNull { mx in cellX(it) until cellX(it) + SLOT && my in cellY(it) until cellY(it) + SLOT }

    override fun drawTitle(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (choosing == null) super.drawTitle(graphics, mouseX, mouseY)
        else NineSlice.drawTitleBar(graphics, font, text("tool.choose"), leftPos, topPos, imageWidth, TITLE_H)
    }

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (choosing != null) return drawList(graphics, mouseX, mouseY)
        val problem = menu.data.problem
        label(graphics, fit(if (problem.isEmpty()) tr("tool.connected") else tr("tool.problem.$problem"), WIDTH - 2 * PAD), PAD, STATUS_Y, if (problem.isEmpty()) CONNECTED else PROBLEM)
        if (settings.configuring) {
            label(graphics, tr("tool.configuration"), PAD, 42, WHITE)
            label(graphics, tr("tool.copy_action"), PAD, 60, ACTION)
            graphics.drawWordWrap(font, text("tool.copy_help"), leftPos + PAD, topPos + 72, WIDTH - 2 * PAD, LABEL_GRAY)
            label(graphics, tr("tool.paste_action"), PAD, 99, ACTION)
            graphics.drawWordWrap(font, text("tool.paste_help"), leftPos + PAD, topPos + 111, WIDTH - 2 * PAD, LABEL_GRAY)
            return
        }
        label(graphics, tr("tool.batch"), PAD, BATCH_Y + 3)
        label(graphics, tr("tool.order_at"), PAD, ORDER_Y + 3)
        if (hasInstant) label(graphics, tr("tool.instant"), PAD, INSTANT_Y + 3)
        label(graphics, tr("tool.pickup"), PAD, pickupY + 3)
        if (tool is NetworkTool) label(graphics, tr("tool.node"), PAD, nodeY + 5)

        val hovered = cellAt(mouseX, mouseY)
        val from = pressed
        if (from != null && hovered != from) dragging = true
        // While a block is dragged the one it would swap with already moves.
        val slots = (if (from != null && dragging && hovered != null) settings.withSwapped(from, hovered) else settings).slots
        val gap = if (dragging) hovered ?: from else null
        for (i in cells()) {
            NineSlice.SLOT.draw(graphics, cellX(i), cellY(i), SLOT, SLOT)
            val block = slots[i]
            if (i != gap && block != null) graphics.renderItem(block.create(), cellX(i) + 1, cellY(i) + 1)
        }
        if (hovered == null) return
        // Over the items, which are drawn above everything of their stratum.
        graphics.nextStratum()
        graphics.fill(cellX(hovered) + 1, cellY(hovered) + 1, cellX(hovered) + SLOT - 1, cellY(hovered) + SLOT - 1, HOVER)
        if (!dragging) tooltip(slots[hovered]?.let { listOf(it.create().hoverName.string) + trLines("tool.slot.tip") } ?: trLines("tool.slot.empty.tip"))
    }

    private fun drawList(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (choices.isEmpty()) {
            graphics.drawWordWrap(font, text("tool.choose.none"), leftPos + PAD, topPos + LIST_Y, WIDTH - 2 * PAD, LABEL_GRAY)
            return
        }
        val hovered = list.rowAt(mouseX, mouseY)
        list.forEachShown { i, y ->
            val stack = choices[i].create()
            (if (i == hovered) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).draw(graphics, list.x, y, list.w, SLOT)
            graphics.renderItem(stack, list.x + 1, y + 1)
            graphics.drawString(font, fit(stack.hoverName.string, list.w - 24), list.x + 21, y + 5, if (choices[i] in settings.slots.values) USED else WHITE)
        }
        list.drawBar(graphics, mouseX, mouseY)
        val block = hovered?.let(choices::get) ?: return
        tooltipOf(getTooltipFromItem(minecraft, block.create()) +
            if (block in settings.slots.values) listOf(text("tool.choose.used.tip").withStyle(ChatFormatting.GRAY)) else emptyList())
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        // The slots and the list share their place, so a double-click would hit both.
        if (doubleClick && switched) return true
        switched = false
        return super.mouseClicked(event, doubleClick)
    }

    override fun panelClicked(event: MouseButtonEvent): Boolean {
        val mx = event.mouseX.toInt()
        val my = event.mouseY.toInt()
        val into = choosing
        if (into != null) {
            val row = list.rowAt(mx, my)
            if (row != null && event.buttonNum == 0) {
                change(settings.withSlot(into, choices[row]))
                choose(null)
            } else if (event.buttonNum == 1 || !list.contains(mx, my)) choose(null)
            return true
        }
        val cell = cellAt(mx, my) ?: return false
        if (settings.slots[cell] == null) choose(cell)
        else {
            pressed = cell
            dragging = false
        }
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (choosing == null || event.key != GLFW.GLFW_KEY_ESCAPE) return super.keyPressed(event)
        choose(null)
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        val from = pressed ?: return super.mouseReleased(event)
        val to = cellAt(event.mouseX.toInt(), event.mouseY.toInt())
        when {
            // A quick drag can be over before a frame saw it.
            to != null && to != from -> change(settings.withSwapped(from, to))
            to == from && !dragging -> change(settings.withSlot(from, null))
        }
        if (to != null) click()
        pressed = null
        dragging = false
        return true
    }

    override fun drawOver(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val block = pressed?.let(settings.slots::get) ?: return
        if (!dragging) return
        graphics.nextStratum()
        graphics.renderItem(block.create(), mouseX - 8, mouseY - 8)
    }

    private fun blockOf(stack: ItemStack) = ItemStackTemplate.fromNonEmptyStack(stack.copyWithCount(1))

    fun takes(stack: ItemStack): Boolean = !stack.isEmpty && tool.takes(blockOf(stack), minecraft.player!!.registryAccess())

    /** Puts the block of [stack] in [cell]. */
    fun fill(cell: Int, stack: ItemStack) {
        if (takes(stack)) change(settings.withSlot(cell, blockOf(stack)))
    }

    /** The slots JEI may drop a block in. */
    fun dropAreas(): List<Rect2i> = if (choosing == null) cells().map { Rect2i(cellX(it) + 1, cellY(it) + 1, 16, 16) } else emptyList()
}
