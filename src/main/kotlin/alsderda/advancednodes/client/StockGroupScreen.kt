package alsderda.advancednodes.client

import alsderda.advancednodes.stock.StockAction
import alsderda.advancednodes.stock.StockRules
import alsderda.advancednodes.stock.StockState
import alsderda.advancednodes.stock.StockView
import damien.nodeworks.compat.drawString
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderItem
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.ScrollableCountField
import damien.nodeworks.screen.widget.SlicedButton
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import org.lwjgl.glfw.GLFW

/**
 * A group of the Stock Manager: its name, numbers and items, and a field that suggests items
 * to add. It is shown in front of the terminal screen [panel] is in, on the same menu and with
 * the same size, the way JEI shows recipes.
 */
class StockGroupScreen(
    private val panel: StockPanel, private val id: Int, menu: InventoryTerminalMenu, inventory: Inventory, title: Component, width: Int, height: Int,
) : AnScreen<InventoryTerminalMenu>(menu, inventory, title, width, height) {

    companion object {
        private const val PAD = 7
        private const val NAME_Y = 24
        private const val NUMBERS_Y = 43
        private const val ADD_Y = 62
        private const val ITEMS_Y = 80
        private const val ITEM_H = 20
        private const val SUGGESTIONS = 6
        private const val SUGGESTION_H = 18

        private const val GREEN = 0xFF7BD88F.toInt()
        private const val BLUE = 0xFF8CA6FF.toInt()

        /** What the filter button goes through, null for everything. */
        private val FILTERS = listOf(null, StockState.PROBLEM, StockState.WAITING, StockState.CRAFTING, StockState.STOCKED)

        // Kept for the session, for all groups.
        private var byStatus = false
        private var only: StockState? = null
    }

    private val inner get() = imageWidth - 2 * PAD
    private val buttonsY get() = imageHeight - PAD - 20
    private val itemRows get() = (buttonsY - 5 - ITEMS_Y) / ITEM_H

    private val itemList = ScrollPane(ITEM_H)
    override val panes get() = listOf(itemList)

    /** The group's items in the order they are listed. */
    private var rows: List<StockView.Item> = emptyList()
    private var known: Set<ItemStackTemplate> = emptySet()
    private var mouseOnList = false

    private var deleteAsked = false
    private var shownEnabled: Boolean? = null
    private var addField: EditBox? = null
    private var addText = ""
    private var suggestOpen = false
    private var suggestions: List<ItemStack> = emptyList()
    private var suggested = 0

    private fun back() = panel.showGroups()

    override fun build() {
        addField = null
        panel.group(id)?.let { buildGroup(it) }
        refresh()
    }

    private fun buildGroup(group: StockView.Group) {
        val g = group.group
        var name = g.name
        var stock = g.stock
        var batch = g.batch
        fun edit() = panel.send(StockAction.EDIT, g.id, name, stock, batch)
        textField(PAD, NAME_Y, inner - 42, "Name", name, StockRules.MAX_NAME) { if (it != name) { name = it; edit() } }
        add(ChoiceButton(leftPos + PAD + inner - 40, topPos + NAME_Y - 1, 40, 16, if (g.enabled) "On" else "Off", g.enabled) {
            panel.send(StockAction.TOGGLE, g.id)
        }) { listOf(if (g.enabled) "On" else "Off", "Click to turn this group ${if (g.enabled) "off" else "on"}") }
        add(ScrollableCountField(font, leftPos + PAD + 30, topPos + NUMBERS_Y, 50, 14, stock) { if (it != stock) { stock = it; edit() } }.also {
            it.setValueBounds(1, StockRules.MAX_STOCK)
        }) { listOf("Keep this many of each item", "Scroll to change it") }
        add(ScrollableCountField(font, leftPos + PAD + inner - 50, topPos + NUMBERS_Y, 50, 14, batch) { if (it != batch) { batch = it; edit() } }.also {
            it.setValueBounds(1, StockRules.MAX_BATCH)
        }) { listOf("Craft this many at a time", "One batch is ordered whenever there are fewer than to keep") }
        addField = textField(PAD, ADD_Y, inner, "Add an item", addText) {
            addText = it
            suggested = 0
            suggestOpen = true
            suggest()
        }
        // At the left like the terminal's own buttons.
        sideButton(0, if (byStatus) Icons.CHECKMARK else Icons.SORT_ALPHA, { byStatus = !byStatus }) {
            listOf("Sort: ${if (byStatus) "Status" else "Name"}")
        }
        val filterIcon = when (only) {
            StockState.PROBLEM -> Icons.WARNING
            StockState.WAITING -> Icons.CRAFTING_IN_PROGRESS
            StockState.CRAFTING -> Icons.FILTER_RECIPES
            StockState.STOCKED -> Icons.FILTER_STORAGE
            else -> Icons.FILTER_BOTH
        }
        sideButton(1, filterIcon, { only = FILTERS[(FILTERS.indexOf(only) + 1) % FILTERS.size] }) {
            val group = panel.group(id)
            listOf("Filter: ${only?.text ?: "All"}", when {
                group?.group?.enabled == false -> "The group is off, so all items are shown"
                else -> "Showing ${rows.size} of ${group?.items?.size ?: 0} items"
            })
        }
        itemList.place(leftPos + PAD, topPos + ITEMS_Y, inner, itemRows)
        add(ChoiceButton(leftPos + PAD, topPos + buttonsY, 60, 16, "Back") { back() })
        add(ChoiceButton(leftPos + PAD + inner - 80, topPos + buttonsY, 80, 16, if (deleteAsked) "Really delete?" else "Delete group", deleteAsked) {
            if (deleteAsked) {
                panel.send(StockAction.DELETE, g.id)
                back()
            } else {
                deleteAsked = true
                rebuildWidgets()
            }
        })
    }

    private fun sideButton(index: Int, icon: Icons, change: () -> Unit, tip: () -> List<String>) {
        add(SlicedButton.create(leftPos - 24, topPos + 24 + index * 22, 20, 20, "", icon) {
            change()
            itemList.first = 0
            arrange()
            rebuildWidgets()
        }, tip)
    }

    /** List the items anew. An item's status can change at any moment, so while the mouse is on
     *  the list the rows stay where they are, or a click would hit another item. */
    private fun arrange(hold: Boolean = false) {
        val group = panel.group(id)
        val items = group?.items.orEmpty()
        val now = items.associateBy { it.item }
        rows = if (hold && now.keys == known) rows.mapNotNull { now[it.item] }
        else StockRules.arrange(items, byStatus && group?.group?.enabled == true, only.takeIf { group?.group?.enabled == true }, { panel.shown(it.item).name }, { it.state })
        known = now.keys
        itemList.rows = rows.size
    }

    override fun containerTick() {
        super.containerTick()
        val group = panel.group(id) ?: return back()
        // The on and off button is the only widget that shows what the server says. The
        // fields are left alone, someone may be typing in them.
        if (group.group.enabled != shownEnabled && focused !is EditBox) rebuildWidgets() else refresh()
    }

    private fun refresh() {
        val group = panel.group(id)
        if (focused !is EditBox) shownEnabled = group?.group?.enabled
        arrange(hold = mouseOnList)
        if (suggestOpen) suggest()
    }

    private fun suggest() {
        suggestions = panel.suggest(addText, SUGGESTIONS)
        suggested = suggested.coerceIn(0, (suggestions.size - 1).coerceAtLeast(0))
    }

    // ---- Drawing ------------------------------------------------------------

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        panel.group(id)?.let { drawGroup(graphics, it, mouseX, mouseY) }
    }

    private fun drawGroup(graphics: GuiGraphicsExtractor, g: StockView.Group, mouseX: Int, mouseY: Int) {
        label(graphics, "Keep", PAD + 1, NUMBERS_Y + 4)
        label(graphics, "Batch", PAD + inner - 82, NUMBERS_Y + 4)
        NineSlice.PANEL_INSET.drawStretched(graphics, itemList.x - 1, itemList.y - 1, itemList.w + 2, itemList.h + 2)
        mouseOnList = itemList.contains(mouseX, mouseY)
        val hovered = if (dropdownRow(mouseX, mouseY) == null) itemList.rowAt(mouseX, mouseY) else null
        itemList.forEachShown { i, y ->
            val item = rows.getOrNull(i) ?: return@forEachShown
            val (stack, name) = panel.shown(item.item).let { it.stack to it.name }
            val x = itemList.x
            (if (i % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).drawStretched(graphics, x, y, itemList.w, ITEM_H)
            graphics.renderItem(stack, x + 2, y + 2)
            val removeX = x + itemList.w - 14
            Icons.X.draw(graphics, removeX, y + 4, 12)
            graphics.drawString(font, fit(name, removeX - x - 26), x + 22, y + 2, WHITE)
            val (text, color) = when {
                !g.group.enabled -> "Off" to LABEL_GRAY
                item.state == StockState.PROBLEM -> item.problem to PROBLEM
                item.state == StockState.UNKNOWN -> item.state.text to LABEL_GRAY
                else -> "${item.stored} / ${g.group.stock}  ${item.state.text}" to when (item.state) {
                    StockState.STOCKED -> GREEN
                    StockState.CRAFTING -> BLUE
                    else -> LABEL_GRAY
                }
            }
            graphics.drawString(font, fit(text, removeX - x - 26), x + 22, y + 11, color)
            if (i == hovered) {
                graphics.fill(x, y, x + itemList.w, y + ITEM_H, 0x22FFFFFF)
                if (mouseX >= removeX - 2) tooltip(listOf("Remove from the group"))
                else tooltip(listOf(name, "In storage: ${item.stored}") + if (item.state == StockState.PROBLEM) item.problem.chunked(60) else emptyList())
            }
        }
        if (rows.isEmpty()) {
            val text = if (g.items.isEmpty()) "Type an item's name above to add it" else "No items with this status"
            graphics.drawString(font, fit(text, itemList.w - 4), itemList.x + 2, itemList.y + itemList.h / 2 - 4, LABEL_GRAY)
        }
        itemList.drawBar(graphics, mouseX, mouseY)
    }

    override fun drawOver(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (addField?.isFocused == true && !suggestOpen && addText.isEmpty()) { suggestOpen = true; suggest() }
        if (!suggestOpen) return
        val x = leftPos + PAD
        val top = topPos + ADD_Y + 15
        val rows = suggestions.size.coerceAtLeast(1)
        graphics.nextStratum()
        NineSlice.TOOLTIP.draw(graphics, x, top, itemList.w, rows * SUGGESTION_H + 2)
        dropdownRow(mouseX, mouseY)?.let { if (it < suggestions.size) suggested = it }
        if (suggestions.isEmpty()) {
            graphics.drawString(font, if (addText.isBlank()) "Nothing left to add" else "No craftable item matches", x + 5, top + 6, LABEL_GRAY)
        }
        suggestions.forEachIndexed { i, stack ->
            val y = top + 1 + i * SUGGESTION_H
            if (i == suggested) graphics.fill(x + 1, y, x + itemList.w - 1, y + SUGGESTION_H, 0x407A86FF)
            graphics.renderItem(stack, x + 3, y + 1)
            graphics.drawString(font, fit(stack.hoverName.string, itemList.w - 28), x + 23, y + 5, WHITE)
        }
    }

    // ---- Input --------------------------------------------------------------

    /** The line of the open suggestion list at the mouse. */
    private fun dropdownRow(mx: Int, my: Int): Int? {
        if (!suggestOpen) return null
        val y = my - (topPos + ADD_Y + 16)
        if (mx !in leftPos + PAD until leftPos + PAD + itemList.w || y < 0) return null
        return (y / SUGGESTION_H).takeIf { it < suggestions.size.coerceAtLeast(1) }
    }

    private fun addSuggested(index: Int) {
        val stack = suggestions.getOrNull(index) ?: return
        panel.send(StockAction.ADD, id, item = stack)
        click()
        addField?.value = ""
        suggestOpen = true
        addField?.let { setFocused(it) }
    }

    override fun panelClicked(event: MouseButtonEvent): Boolean = groupClicked(event.mouseX.toInt(), event.mouseY.toInt())

    private fun groupClicked(mx: Int, my: Int): Boolean {
        dropdownRow(mx, my)?.let {
            addSuggested(it)
            return true
        }
        if (suggestOpen && addField?.isMouseOver(mx.toDouble(), my.toDouble()) != true) {
            suggestOpen = false
            return itemList.contains(mx, my)
        }
        val item = itemList.rowAt(mx, my)?.let { rows.getOrNull(it) } ?: return false
        if (mx < itemList.x + itemList.w - 16) return false
        click()
        panel.send(StockAction.REMOVE, id, item = panel.shown(item.item).stack)
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (suggestOpen && focused != null && focused === addField) when (event.key) {
            GLFW.GLFW_KEY_DOWN -> { suggested = (suggested + 1).coerceAtMost((suggestions.size - 1).coerceAtLeast(0)); return true }
            GLFW.GLFW_KEY_UP -> { suggested = (suggested - 1).coerceAtLeast(0); return true }
            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_TAB -> { addSuggested(suggested); return true }
            GLFW.GLFW_KEY_ESCAPE -> { suggestOpen = false; setFocused(null); return true }
        }
        // Escape on a group's page goes back to the groups.
        if (event.key == GLFW.GLFW_KEY_ESCAPE && focused !is EditBox) {
            back()
            return true
        }
        return super.keyPressed(event)
    }
}
