package alsderda.advancednodes.client

import alsderda.advancednodes.network.SetToolPayload
import alsderda.advancednodes.tool.FreeTool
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
import net.minecraft.client.renderer.Rect2i
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate

/** The settings of a building tool: the blocks to scroll through, how many to order at once and when. The
 *  Advanced Network Tool has a list to choose from, the Advanced Building Tool slots to fill. */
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
        private const val PICKUP_Y = 86
        private const val NODE_Y = 102
        /** The Advanced Building Tool turns no pipes into anything. */
        private fun gridY(menu: ToolMenu) = if (menu.data.tool is FreeTool) 102 else 126
        private const val STEP = 14
        private const val FIELD_W = 44
        private const val TOGGLE_W = 28
        private const val FIELD_X = WIDTH - PAD - STEP - 2 - FIELD_W
        private const val CONNECTED = 0xFF55E055.toInt()
        private const val ON = 0xFF3FBF4F.toInt()
        private const val OFF = 0xFFD03A3A.toInt()
        private const val HOVER = 0x60FFFFFF

        private fun cellsOf(menu: ToolMenu) = if (menu.data.tool is FreeTool) ToolSettings.SLOTS else NetworkTool.PARTS.size
        private fun heightOf(menu: ToolMenu) = if (menu.data.tool is FreeTool) ToolMenu.INVENTORY_Y + 82
            else gridY(menu) + (cellsOf(menu) + COLUMNS - 1) / COLUMNS * SLOT + PAD + 1
    }

    private var settings = menu.data.settings
    private var sent = settings
    private val free = menu.data.tool is FreeTool

    /** The cell the mouse went down on, null while no button is held. */
    private var pressed: Int? = null
    /** Whether the mouse has left [pressed] since, which makes it a drag and not a click. */
    private var dragging = false

    private fun cells() = 0 until cellsOf(menu)
    /** What is in each cell. */
    private fun blocks(settings: ToolSettings = this.settings): List<ItemStackTemplate?> = if (free) cells().map(settings.slots::get) else NetworkTool.parts(settings)
    private fun moved(from: Int, to: Int) = if (free) settings.withSwapped(from, to) else NetworkTool.moved(settings, from, to)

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
        toggle(INSTANT_Y, settings.instant, "tool.instant.tip") { settings.copy(instant = it) }
        toggle(PICKUP_Y, settings.pickup, "tool.pickup.tip") { settings.copy(pickup = it) }
        if (!free) for ((i, advanced) in listOf(false, true).withIndex()) {
            val node = NetworkTool.nodeOf(advanced).create()
            add(ItemIconButton(leftPos + WIDTH - PAD - 18 * (2 - i), topPos + NODE_Y, 18, node, node.hoverName, settings.advancedNodes == advanced) {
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

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val problem = menu.data.problem
        label(graphics, fit(if (problem.isEmpty()) tr("tool.connected") else tr("tool.problem.$problem"), WIDTH - 2 * PAD), PAD, STATUS_Y, if (problem.isEmpty()) CONNECTED else PROBLEM)
        label(graphics, tr("tool.batch"), PAD, BATCH_Y + 3)
        label(graphics, tr("tool.order_at"), PAD, ORDER_Y + 3)
        label(graphics, tr("tool.instant"), PAD, INSTANT_Y + 3)
        label(graphics, tr("tool.pickup"), PAD, PICKUP_Y + 3)
        if (!free) label(graphics, tr("tool.node"), PAD, NODE_Y + 5)

        val hovered = cellAt(mouseX, mouseY)
        val from = pressed
        if (from != null && hovered != from) dragging = true
        // While a block is dragged the others already make room for it.
        val blocks = blocks(if (from != null && dragging && hovered != null) moved(from, hovered) else settings)
        val gap = if (dragging) hovered ?: from else null
        for ((i, block) in blocks.withIndex()) {
            NineSlice.SLOT.draw(graphics, cellX(i), cellY(i), SLOT, SLOT)
            if (i != gap && block != null) graphics.renderItem(block.create(), cellX(i) + 1, cellY(i) + 1)
        }
        // Over the items, which are drawn above everything of their stratum.
        graphics.nextStratum()
        for (i in cells()) {
            val x = cellX(i)
            val y = cellY(i)
            // Leaves a gap to the next one, or red and green would share an edge.
            if (!free) frame(graphics, x, y, if (blocks[i]?.let(::isShown) == true) ON else OFF)
            if (i == hovered) graphics.fill(x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, HOVER)
        }
        if (hovered != null && !dragging && menu.carried.isEmpty) {
            val block = blocks[hovered]
            tooltip(if (block == null) trLines("tool.slot.empty.tip") else listOf(block.create().hoverName.string) + trLines(if (free) "tool.slot.tip" else "tool.block.tip"))
        }
        if (free) {
            label(graphics, playerInventoryTitle.string, PAD, ToolMenu.INVENTORY_Y - 12)
            NineSlice.drawPlayerInventory(graphics, leftPos + ToolMenu.INVENTORY_X - 1, topPos + ToolMenu.INVENTORY_Y - 1, 4)
        }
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
        // Shift-clicking an item below adds it, the item stays where it is.
        val below = hoveredSlot
        if (free && hasShiftDownCompat() && below != null) {
            if (below.hasItem()) add(below.item)
            return true
        }
        val cell = cellAt(event.mouseX.toInt(), event.mouseY.toInt()) ?: return false
        if (free && !menu.carried.isEmpty) {
            fill(cell, menu.carried)
            click()
        } else if (blocks()[cell] != null) {
            pressed = cell
            dragging = false
        }
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        val from = pressed ?: return super.mouseReleased(event)
        val to = cellAt(event.mouseX.toInt(), event.mouseY.toInt())
        when {
            // A quick drag can be over before a frame saw it.
            to != null && to != from -> change(moved(from, to))
            to == from && !dragging -> if (free) change(settings.withSlot(from, null)) else blocks()[from]?.let(::toggle)
        }
        if (to != null) click()
        pressed = null
        dragging = false
        return true
    }

    override fun drawOver(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val block = pressed?.let(blocks()::get) ?: return
        if (!dragging) return
        graphics.nextStratum()
        graphics.renderItem(block.create(), mouseX - 8, mouseY - 8)
    }

    /** Puts the block of [stack] in [cell]. */
    fun fill(cell: Int, stack: ItemStack) {
        val block = ItemStackTemplate.fromNonEmptyStack(stack.copyWithCount(1))
        if (FreeTool.takes(block, minecraft.player!!.registryAccess())) change(settings.withSlot(cell, block))
    }

    /** In the first empty slot, unless it is there already. */
    private fun add(stack: ItemStack) {
        val blocks = blocks()
        if (ItemStackTemplate.fromNonEmptyStack(stack.copyWithCount(1)) in blocks || null !in blocks) return
        fill(blocks.indexOf(null), stack)
        click()
    }

    /** The slots JEI may drop a block in. */
    fun dropAreas(): List<Rect2i> = if (free) cells().map { Rect2i(cellX(it) + 1, cellY(it) + 1, 16, 16) } else emptyList()
}
