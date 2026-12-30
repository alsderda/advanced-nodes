package alsderda.advancednodes.client

import alsderda.advancednodes.client.StockPanel.Companion.BLUE
import alsderda.advancednodes.client.StockPanel.Companion.DROP
import alsderda.advancednodes.client.StockPanel.Companion.GRAY
import alsderda.advancednodes.client.StockPanel.Companion.GREEN
import alsderda.advancednodes.client.StockPanel.Companion.HOVERED
import alsderda.advancednodes.client.StockPanel.Companion.RED
import alsderda.advancednodes.client.StockPanel.Companion.W
import alsderda.advancednodes.client.StockPanel.Companion.WHITE
import alsderda.advancednodes.client.StockPanel.Companion.short
import alsderda.advancednodes.config.AnClientConfig
import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.stock.StockAction
import alsderda.advancednodes.stock.StockGroup
import alsderda.advancednodes.stock.StockRules
import alsderda.advancednodes.stock.StockState
import alsderda.advancednodes.stock.StockView
import alsderda.advancednodes.text
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
import damien.nodeworks.compat.drawString
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.widget.ScrollableCountField
import damien.nodeworks.screen.widget.SlicedButton
import net.minecraft.ChatFormatting
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox

/** An open group: its name, numbers and items. */
internal class StockGroupPage(panel: StockPanel, val id: Int) : StockPage(panel) {
    override val pane = ScrollPane(ROW_H)
    /** The items in the order they are listed. */
    private var rows: List<StockView.Item> = emptyList()
    private var known: Set<CraftTarget> = emptySet()
    private var mouseOnList = false
    private var deleteAsked = false
    /** Kept while the page is laid out anew, which can be before the server knows of an edit. */
    private val stock = SyncedNumber()
    private val batch = SyncedNumber()
    private var enabledButton: ChoiceButton? = null
    private var addButton: ChoiceButton? = null

    private val group get() = panel.group(id)
    private val enabled get() = group?.group?.enabled == true

    // ---- Items ----

    override fun update() {
        // The fields are left alone, someone may be typing in them.
        enabledButton?.text = enabledText()
        enabledButton?.selected = enabled
        arrange(hold = mouseOnList)
    }

    override fun tick() {
        group?.group?.let {
            stock.tick(it.stock)
            batch.tick(it.batch)
        }
        if (!mouseOnList) arrange()
    }

    /** List the items anew. An item's status can change at any moment, so while the mouse is on
     *  the list the rows stay where they are, or a click would hit another item. */
    private fun arrange(hold: Boolean = false) {
        val items = group?.items.orEmpty()
        val now = items.associateBy { it.item }
        rows = if (hold && now.keys == known) rows.mapNotNull { now[it.item] }
        else StockRules.arrange(items, byStatus && enabled, only.takeIf { enabled }, { panel.shown(it.item).name }, { it.state })
        known = now.keys
        pane.rows = rows.size
    }

    /** How many more items the group takes. */
    private fun room() = (AnServerConfig.stockManager.maxItems - (group?.items?.size ?: 0)).coerceAtLeast(0)

    // ---- Layout ----

    override fun build() {
        val group = group?.group ?: return
        val (x, y) = panel.x to panel.y
        var name = group.name
        panel.add(ChoiceButton(x, y, 34, 16, tr("stock.back")) { panel.open(null) }) { trLines("stock.back.tip") }
        panel.add(EditBox(panel.font, x + 37, y + 1, W - 37 - 31, 14, text("stock.name")).also {
            it.setMaxLength(StockRules.MAX_NAME)
            it.setTextColor(WHITE)
            it.setHint(text("stock.name").withStyle(ChatFormatting.DARK_GRAY))
            it.value = name
            it.setResponder { to -> if (to != name) { name = to; panel.send(StockAction.NAME, id, name = to) } }
        })
        enabledButton = panel.add(ChoiceButton(x + W - 28, y, 28, 16, enabledText(), enabled) { panel.send(StockAction.TOGGLE, id) }) {
            trLines(if (enabled) "stock.on.tip" else "stock.off.tip")
        }
        panel.add(ScrollableCountField(panel.font, x + W - NUMBER_W, keepY + 1, NUMBER_W, 14, stock.value ?: group.stock) { if (stock.edit(it)) panel.send(StockAction.STOCK, id, number = it) }.also {
            it.setValueBounds(1, AnServerConfig.stockManager.maxKeep)
        }) { trLines("stock.keep.tip") }
        panel.add(ScrollableCountField(panel.font, x + W - NUMBER_W, batchY + 1, NUMBER_W, 14, batch.value ?: group.batch) { if (batch.edit(it)) panel.send(StockAction.BATCH, id, number = it) }.also {
            it.setValueBounds(1, AnServerConfig.stockManager.maxBatch)
        }) { trLines("stock.batch.tip") }
        listButton(0, if (byStatus) Icons.CHECKMARK else Icons.SORT_ALPHA, { byStatus = !byStatus }) {
            trLines(if (byStatus) "stock.sort.status" else "stock.sort.name")
        }
        listButton(1, filterIcon(), { only = FILTERS[(FILTERS.indexOf(only) + 1) % FILTERS.size] }) {
            listOf(
                tr("stock.filter", only?.let(::textOf) ?: tr("stock.filter.all")),
                if (enabled) tr("stock.filter.shown", rows.size, known.size) else tr("stock.filter.off"),
            )
        }
        val end = panel.bottom - 16
        addButton = panel.add(ChoiceButton(x, end, W - DELETE_W - 3, 16, "") { addFound() }) { addTip() }
        showAddButton()
        panel.add(ChoiceButton(x + W - DELETE_W, end, DELETE_W, 16, tr(if (deleteAsked) "stock.delete.sure" else "stock.delete"), deleteAsked) { delete() })
        place(pane, batchY + 19, end - 3)
        arrange()
    }

    private val keepY get() = panel.gridY
    private val batchY get() = keepY + 17

    private fun enabledText() = tr(if (enabled) "stock.on" else "stock.off")

    private fun filterIcon() = when (only) {
        StockState.PROBLEM -> Icons.WARNING
        StockState.WAITING -> Icons.CRAFTING_IN_PROGRESS
        StockState.CRAFTING -> Icons.FILTER_RECIPES
        StockState.STOCKED -> Icons.FILTER_STORAGE
        else -> Icons.FILTER_BOTH
    }

    /** Button [n] from the top at the right of the window, as large and as far out as the
     *  terminal's at its left. */
    private fun listButton(n: Int, icon: Icons, change: () -> Unit, tip: () -> List<String>) {
        panel.add(SlicedButton.create(panel.sideX, panel.gridY - 22 + n * SIDE_STEP, SIDE, SIDE, "", icon) {
            change()
            pane.first = 0
            panel.rebuild()
        }, tip)
    }

    private fun delete() {
        if (deleteAsked) {
            panel.send(StockAction.DELETE, id)
            panel.open(null)
        } else {
            deleteAsked = true
            panel.rebuild()
        }
    }

    // ---- Adding what the search finds ----

    private fun addFound() {
        val items = panel.foundInGrid().take(room())
        if (items.isNotEmpty()) panel.send(StockAction.ADD, id, items = items)
    }

    private fun addTip(): List<String> {
        val found = panel.foundInGrid().size
        val room = room()
        return listOf(tr("stock.add.tip"), when {
            room == 0 -> tr("stock.add.full")
            panel.repo.searchText.isBlank() -> tr("stock.add.no_search")
            found == 0 -> tr("stock.add.none")
            found > room -> tr("stock.add.some", room, found)
            else -> tr("stock.items", found)
        })
    }

    /** Greyed out while there is nothing to add. */
    private fun showAddButton() {
        val button = addButton ?: return
        val repo = panel.repo
        repo.ensureUpdated()
        val count = if (repo.searchText.isBlank() || repo.isLoadingFullSync) 0 else minOf(repo.viewSize, room())
        button.active = count > 0
        button.text = when {
            room() == 0 -> tr("stock.full")
            count == 0 -> tr("stock.add_matches")
            count == 1 -> tr("stock.add_match")
            else -> tr("stock.add_n_matches", count)
        }
    }

    // ---- Drawing ----

    override fun draw(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val g = group ?: return
        val font = panel.font
        showAddButton()
        graphics.drawString(font, font.fit(tr("stock.keep"), W - NUMBER_W - 5), panel.x + 1, keepY + 4, GRAY)
        graphics.drawString(font, font.fit(tr("stock.batch"), W - NUMBER_W - 5), panel.x + 1, batchY + 4, GRAY)
        drawInset(graphics)
        mouseOnList = pane.contains(mouseX, mouseY)
        val hovered = if (panel.dragging) null else pane.rowAt(mouseX, mouseY)
        pane.forEachShown { i, y ->
            drawRow(graphics, i, y)
            drawItem(graphics, g.group, rows[i], y)
            if (i == hovered) {
                graphics.fill(pane.x, y, pane.x + pane.w, y + ROW_H, HOVERED)
                panel.tooltip = if (overRemove(mouseX)) trLines("stock.remove.tip")
                else trLines("stock.item.tip", panel.shown(rows[i].item).name, amount(rows[i].item, rows[i].stored.toString())) + rows[i].problem?.lines().orEmpty()
            }
        }
        if (rows.isEmpty()) panel.note(graphics, pane, trLines(if (g.items.isEmpty()) "stock.empty_group" else "stock.none_with_status"))
        if (panel.dragging && panel.contains(mouseX, mouseY)) graphics.fill(pane.x, pane.y, pane.x + pane.w, pane.y + pane.h, DROP)
        pane.drawBar(graphics, mouseX, mouseY)
    }

    private fun overRemove(mouseX: Int) = mouseX >= pane.x + pane.w - 16

    private fun drawItem(graphics: GuiGraphicsExtractor, group: StockGroup, item: StockView.Item, y: Int) {
        val x = pane.x
        val font = panel.font
        val shown = panel.shown(item.item)
        IngredientIcons.draw(graphics, shown.icon, x + 2, y + 2)
        val removeX = x + pane.w - 14
        Icons.X.draw(graphics, removeX, y + 4, 12)
        graphics.drawString(font, font.fit(shown.name, removeX - x - 26), x + 22, y + 2, WHITE)
        val (text, color) = when {
            !group.enabled -> tr("stock.off") to GRAY
            item.state == StockState.PROBLEM -> (item.problem?.title?.string ?: textOf(item.state)) to RED
            item.state == StockState.UNKNOWN -> textOf(item.state) to GRAY
            else -> tr("stock.stored", short(item.stored), amount(item.item, short(item.item.amountOf(group.stock))), textOf(item.state)) to when (item.state) {
                StockState.STOCKED -> GREEN
                StockState.CRAFTING -> BLUE
                else -> GRAY
            }
        }
        graphics.drawString(font, font.fit(text, removeX - x - 26), x + 22, y + 11, color)
    }

    private fun amount(item: CraftTarget, number: String) = item.resource?.let { "$number ${it.type.unit}" } ?: number

    private fun textOf(state: StockState) = tr("stock.state.${state.name.lowercase()}")

    // ---- Input ----

    override fun clickedRow(row: Int, mouseX: Int) {
        if (!overRemove(mouseX)) return
        click()
        panel.send(StockAction.REMOVE, id, items = listOf(rows[row].item))
    }

    override fun dropTarget(mouseX: Int, mouseY: Int): Int? = id.takeIf { panel.contains(mouseX, mouseY) }

    private companion object {
        const val ROW_H = 20
        /** Room for ten digits. */
        const val NUMBER_W = 68
        const val SIDE = 20
        const val SIDE_STEP = 22
        const val DELETE_W = 80

        /** What the filter button goes through, null for everything. */
        val FILTERS = listOf(null, StockState.PROBLEM, StockState.WAITING, StockState.CRAFTING, StockState.STOCKED)

        var byStatus by AnClientConfig::stockByStatus
        var only by AnClientConfig::stockFilter
    }
}
