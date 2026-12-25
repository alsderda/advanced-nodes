package alsderda.advancednodes.client

import alsderda.advancednodes.network.SetToolPayload
import alsderda.advancednodes.tool.NetworkTool
import alsderda.advancednodes.tool.ToolMenu
import alsderda.advancednodes.tool.ToolSettings
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
import damien.nodeworks.compat.hasControlDownCompat
import damien.nodeworks.compat.hasShiftDownCompat
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderItem
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.ScrollableCountField
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStackTemplate

/** The settings of a building tool: the blocks to scroll through, how many to order at once and when. */
class ToolScreen(menu: ToolMenu, inventory: Inventory, title: Component) :
    AnScreen<ToolMenu>(menu, inventory, title, WIDTH, GRID_Y + rowsOf(menu) * SLOT + PAD + 1) {

    companion object {
        private const val WIDTH = 176
        private const val PAD = 7
        private const val SLOT = 18
        private const val COLUMNS = 9
        private const val STATUS_Y = 25
        private const val BATCH_Y = 38
        private const val ORDER_Y = 56
        private const val NODE_Y = 74
        private const val GRID_Y = 98
        private const val STEP = 14
        private const val FIELD_W = 44
        private const val FIELD_X = WIDTH - PAD - STEP - 2 - FIELD_W
        private const val CONNECTED = 0xFF55E055.toInt()
        private const val ON = 0xFF3FBF4F.toInt()
        private const val OFF = 0xFFD03A3A.toInt()
        private const val HOVER = 0x60FFFFFF

        private fun rowsOf(menu: ToolMenu) = (NetworkTool.PARTS.size + COLUMNS - 1) / COLUMNS
    }

    private var settings = menu.data.settings
    private var sent = settings
    private val blocks get() = NetworkTool.parts(settings)

    /** The cell the mouse went down on, null while no button is held. */
    private var pressed: Int? = null
    /** Whether the mouse has left [pressed] since, which makes it a drag and not a click. */
    private var dragging = false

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

    private fun isShown(block: ItemStackTemplate) = NetworkTool.idOf(block) !in settings.hidden

    private fun toggle(block: ItemStackTemplate) {
        val id = NetworkTool.idOf(block)
        change(settings.copy(hidden = if (id in settings.hidden) settings.hidden - id else settings.hidden + id))
    }

    override fun build() {
        amount(BATCH_Y, settings.batch, 1, "tool.batch.tip") { settings = settings.copy(batch = it) }
        amount(ORDER_Y, settings.orderAt, 0, "tool.order_at.tip") { settings = settings.copy(orderAt = it) }
        for ((i, advanced) in listOf(false, true).withIndex()) {
            val node = NetworkTool.nodeOf(advanced).create()
            add(ItemIconButton(leftPos + WIDTH - PAD - 18 * (2 - i), topPos + NODE_Y, 18, node, node.hoverName, settings.advancedNodes == advanced) {
                change(settings.copy(advancedNodes = advanced))
                rebuildWidgets()
            }) { listOf(node.hoverName.string) + trLines("tool.node.tip") }
        }
    }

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
    private fun cellY(i: Int) = topPos + GRID_Y + i / COLUMNS * SLOT
    private fun cellAt(mx: Int, my: Int): Int? = NetworkTool.PARTS.indices.firstOrNull { mx in cellX(it) until cellX(it) + SLOT && my in cellY(it) until cellY(it) + SLOT }

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val problem = menu.data.problem
        label(graphics, fit(if (problem.isEmpty()) tr("tool.connected") else tr("tool.problem.$problem"), WIDTH - 2 * PAD), PAD, STATUS_Y, if (problem.isEmpty()) CONNECTED else PROBLEM)
        label(graphics, tr("tool.batch"), PAD, BATCH_Y + 3)
        label(graphics, tr("tool.order_at"), PAD, ORDER_Y + 3)
        label(graphics, tr("tool.node"), PAD, NODE_Y + 5)

        val hovered = cellAt(mouseX, mouseY)
        val from = pressed
        if (from != null && hovered != from) dragging = true
        // While a block is dragged the others already make room for it.
        val blocks = NetworkTool.parts(if (from != null && dragging && hovered != null) NetworkTool.moved(settings, from, hovered) else settings)
        val gap = if (dragging) hovered ?: from else null
        for ((i, block) in blocks.withIndex()) {
            val x = cellX(i)
            val y = cellY(i)
            NineSlice.SLOT.draw(graphics, x, y, SLOT, SLOT)
            if (i != gap) graphics.renderItem(block.create(), x + 1, y + 1)
        }
        // Over the items, which are drawn above everything of their stratum.
        graphics.nextStratum()
        for ((i, block) in blocks.withIndex()) {
            val x = cellX(i)
            val y = cellY(i)
            // Leaves a gap to the next one, or red and green would share an edge.
            frame(graphics, x, y, if (isShown(block)) ON else OFF)
            if (i == hovered) graphics.fill(x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, HOVER)
        }
        if (hovered != null && !dragging) tooltip(listOf(blocks[hovered].create().hoverName.string) + trLines("tool.block.tip"))
    }

    private fun frame(graphics: GuiGraphicsExtractor, x: Int, y: Int, color: Int) {
        val right = x + SLOT - 1
        val bottom = y + SLOT - 1
        graphics.fill(x, y, right, y + 1, color)
        graphics.fill(x, bottom - 1, right, bottom, color)
        graphics.fill(x, y + 1, x + 1, bottom - 1, color)
        graphics.fill(right - 1, y + 1, right, bottom - 1, color)
    }

    override fun panelClicked(event: MouseButtonEvent): Boolean {
        val cell = cellAt(event.mouseX.toInt(), event.mouseY.toInt()) ?: return false
        pressed = cell
        dragging = false
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        val from = pressed ?: return super.mouseReleased(event)
        val to = cellAt(event.mouseX.toInt(), event.mouseY.toInt())
        when {
            // A quick drag can be over before a frame saw it.
            to != null && to != from -> change(NetworkTool.moved(settings, from, to))
            to == from && !dragging -> toggle(blocks[from])
        }
        if (to != null) click()
        pressed = null
        dragging = false
        return true
    }

    override fun drawOver(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val from = pressed ?: return
        if (!dragging) return
        graphics.nextStratum()
        graphics.renderItem(blocks[from].create(), mouseX - 8, mouseY - 8)
    }
}
