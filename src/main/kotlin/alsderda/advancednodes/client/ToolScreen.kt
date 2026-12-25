package alsderda.advancednodes.client

import alsderda.advancednodes.network.SetToolPayload
import alsderda.advancednodes.tool.NetworkTool
import alsderda.advancednodes.tool.ToolMenu
import alsderda.advancednodes.tool.ToolSettings
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
import damien.nodeworks.compat.buttonNum
import damien.nodeworks.compat.drawString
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
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStackTemplate

/** The settings of a building tool: the blocks to scroll through, when to order more of each, and how many. */
class ToolScreen(menu: ToolMenu, inventory: Inventory, title: Component) :
    AnScreen<ToolMenu>(menu, inventory, title, WIDTH, GRID_Y + rowsOf(menu) * SLOT + BELOW) {

    companion object {
        private const val WIDTH = 176
        private const val PAD = 7
        private const val SLOT = 18
        private const val COLUMNS = 9
        private const val STATUS_Y = 25
        private const val BATCH_Y = 38
        private const val NODE_Y = 58
        private const val GRID_Y = 80
        private const val STEP = 14
        private const val FIELD_W = 44
        private const val FIELD_X = WIDTH - PAD - STEP - 2 - FIELD_W
        /** The name and the settings of the block being edited, under the grid. */
        private const val BELOW = 48
        private const val CONNECTED = 0xFF55E055.toInt()
        private const val ON = 0xFF3FBF4F.toInt()
        private const val OFF = 0xFFD03A3A.toInt()
        private const val EDITING = 0x50FFFFFF
        private const val HOVER = 0x60FFFFFF
        private const val LEVEL = 0xFFFFD766.toInt()

        private fun rowsOf(menu: ToolMenu) = (NetworkTool.PARTS.size + COLUMNS - 1) / COLUMNS
    }

    private var settings = menu.data.settings
    private var sent = settings
    private val blocks = NetworkTool.PARTS
    private var editing: ItemStackTemplate = (menu.data.tool as NetworkTool).selected(settings) ?: blocks.first()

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

    private fun isShown(block: ItemStackTemplate) = BuiltInRegistries.ITEM.getKey(block.item().value()) !in settings.hidden

    private fun toggle(block: ItemStackTemplate) {
        val id = BuiltInRegistries.ITEM.getKey(block.item().value())
        change(settings.copy(hidden = if (id in settings.hidden) settings.hidden - id else settings.hidden + id))
    }

    private val belowY get() = imageHeight - BELOW + 4

    override fun build() {
        amount(BATCH_Y, settings.batch, 1, "tool.batch.tip") { settings = settings.copy(batch = it) }
        for ((i, advanced) in listOf(false, true).withIndex()) {
            val node = NetworkTool.nodeOf(advanced).create()
            add(ItemIconButton(leftPos + WIDTH - PAD - 18 * (2 - i), topPos + NODE_Y, 18, node, node.hoverName, settings.advancedNodes == advanced) {
                change(settings.copy(advancedNodes = advanced))
                rebuildWidgets()
            }) { listOf(node.hoverName.string) + trLines("tool.node.tip") }
        }
        amount(belowY + 20, settings.orderAt(editing), 0, "tool.order_at.tip") { settings = settings.withOrderAt(editing, it) }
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
    private fun cellAt(mx: Int, my: Int): Int? = blocks.indices.firstOrNull { mx in cellX(it) until cellX(it) + SLOT && my in cellY(it) until cellY(it) + SLOT }

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val problem = menu.data.problem
        label(graphics, fit(if (problem.isEmpty()) tr("tool.connected") else tr("tool.problem.$problem"), WIDTH - 2 * PAD), PAD, STATUS_Y, if (problem.isEmpty()) CONNECTED else PROBLEM)
        label(graphics, tr("tool.batch"), PAD, BATCH_Y + 3)
        label(graphics, tr("tool.node"), PAD, NODE_Y + 5)

        val hovered = cellAt(mouseX, mouseY)
        for ((i, block) in blocks.withIndex()) {
            val x = cellX(i)
            val y = cellY(i)
            NineSlice.SLOT.draw(graphics, x, y, SLOT, SLOT)
            graphics.renderItem(block.create(), x + 1, y + 1)
        }
        // Over the items, which are drawn above everything of their stratum.
        graphics.nextStratum()
        for ((i, block) in blocks.withIndex()) {
            val x = cellX(i)
            val y = cellY(i)
            if (block == editing) graphics.fill(x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, EDITING)
            // Leaves a gap to the next one, or red and green would share an edge.
            frame(graphics, x, y, if (isShown(block)) ON else OFF)
            drawLevel(graphics, block, x, y)
            if (i == hovered) graphics.fill(x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, HOVER)
        }
        if (hovered != null) tooltip(listOf(blocks[hovered].create().hoverName.string) + trLines("tool.block.tip"))

        label(graphics, fit(editing.create().hoverName.string, WIDTH - 2 * PAD), PAD, belowY + 4, WHITE)
        label(graphics, tr("tool.order_at"), PAD, belowY + 23)
    }

    /** At how many left more are ordered, small in the corner. */
    private fun drawLevel(graphics: GuiGraphicsExtractor, block: ItemStackTemplate, x: Int, y: Int) {
        val level = settings.orderAt(block)
        if (level == 0) return
        val text = level.toString()
        graphics.pose().pushMatrix()
        graphics.pose().translate(x + SLOT - 1 - font.width(text) * 0.5f, y + SLOT - 5.5f)
        graphics.pose().scale(0.5f, 0.5f)
        graphics.drawString(font, text, 0, 0, LEVEL, true)
        graphics.pose().popMatrix()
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
        if (event.buttonNum == 0) toggle(blocks[cell])
        editing = blocks[cell]
        click()
        rebuildWidgets()
        return true
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        val cell = cellAt(mouseX.toInt(), mouseY.toInt()) ?: return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        val scroll = if (scrollY != 0.0) scrollY else -scrollX
        editing = blocks[cell]
        settings = settings.withOrderAt(editing, settings.orderAt(editing) + if (scroll > 0) step() else -step())
        rebuildWidgets()
        return true
    }
}
