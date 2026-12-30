package alsderda.advancednodes.client

import alsderda.advancednodes.client.StockPanel.Companion.BLUE
import alsderda.advancednodes.client.StockPanel.Companion.DROP
import alsderda.advancednodes.client.StockPanel.Companion.GRAY
import alsderda.advancednodes.client.StockPanel.Companion.HOVERED
import alsderda.advancednodes.client.StockPanel.Companion.RED
import alsderda.advancednodes.client.StockPanel.Companion.W
import alsderda.advancednodes.client.StockPanel.Companion.WHITE
import alsderda.advancednodes.client.StockPanel.Companion.short
import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.stock.StockAction
import alsderda.advancednodes.stock.StockRules
import alsderda.advancednodes.stock.StockState
import alsderda.advancednodes.stock.StockView
import alsderda.advancednodes.text
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
import damien.nodeworks.compat.drawString
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.ScrollableCountField
import net.minecraft.client.gui.GuiGraphicsExtractor

/** The groups by name, with how each is doing. */
internal class StockGroupList(panel: StockPanel) : StockPage(panel) {
    override val pane = ScrollPane(ROW_H)
    private var groups: List<StockView.Group> = emptyList()
    /** The search [groups] were looked up with, null to look them up again. */
    private var filteredBy: String? = null

    private val maxCpus = SyncedNumber()
    private var cpuField: ScrollableCountField? = null

    /** The highest group id when a group was added: the next one opens when it arrives. */
    private var awaitingNewer: Int? = null

    override fun build() {
        // Hidden until the server sent the number, which is after the screen opened.
        cpuField = panel.add(ScrollableCountField(panel.font, panel.x + CPUS_X, panel.y + 1, 26, 14, maxCpus.value ?: 1) {
            if (maxCpus.edit(it)) panel.send(StockAction.CPUS, number = it)
        }.also {
            it.setValueBounds(1, AnServerConfig.stockManager.maxCpus)
            it.visible = maxCpus.value != null
        }) { trLines("stock.cpus.tip", panel.view.running, panel.view.cpus) }
        panel.add(ChoiceButton(panel.x + W - 60, panel.y, 60, 16, tr("stock.add_group")) { addGroup() }) {
            trLines(if (hasRoom()) "stock.add_group.tip" else "stock.groups_full")
        }
        place(pane, panel.gridY, panel.bottom)
    }

    private fun hasRoom() = panel.view.groups.size < AnServerConfig.stockManager.maxGroups

    private fun addGroup() {
        if (!hasRoom()) return
        val groups = panel.view.groups.map { it.group }
        awaitingNewer = groups.maxOfOrNull { it.id } ?: 0
        panel.send(StockAction.NEW, name = StockRules.newName(groups.map { it.name }) { tr("stock.new_group", it) })
    }

    override fun update() {
        filteredBy = null
        val before = awaitingNewer ?: return
        val newer = panel.view.groups.firstOrNull { it.group.id > before } ?: return
        awaitingNewer = null
        panel.open(newer.group.id)
    }

    override fun tick() {
        maxCpus.tick(panel.view.maxCpus)
        val field = cpuField ?: return
        // Someone may be typing in it.
        if (field.isFocused) return
        maxCpus.value?.let { field.setCurrentValue(it) }
        field.visible = true
    }

    private fun filter() {
        val query = panel.groupSearch
        if (query == filteredBy) return
        if (filteredBy != null) pane.first = 0
        filteredBy = query
        groups = panel.view.groups.filter { g ->
            query.isEmpty() || StockRules.matches(g.group.name.lowercase(), query.lowercase()) || g.items.any { panel.found(it, query) }
        }.sortedBy { StockRules.sortKey(it.group.name) }
        pane.rows = groups.size
    }

    override fun draw(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        filter()
        graphics.drawString(panel.font, panel.font.fit(tr("stock.max_cpus"), CPUS_X - 2), panel.x + 1, panel.y + 4, GRAY)
        drawInset(graphics)
        val hovered = pane.rowAt(mouseX, mouseY)
        pane.forEachShown { i, y ->
            drawRow(graphics, i, y)
            drawGroup(graphics, groups[i], y)
            if (i == hovered) {
                graphics.fill(pane.x, y, pane.x + pane.w, y + ROW_H, if (panel.dragging) DROP else HOVERED)
                panel.tooltip = tooltipOf(groups[i], overSwitch(mouseX))
            }
        }
        if (panel.loaded && groups.isEmpty()) panel.note(graphics, pane, listOf(tr(if (panel.view.groups.isEmpty()) "stock.no_groups" else "no_matches")))
        pane.drawBar(graphics, mouseX, mouseY)
    }

    private fun drawGroup(graphics: GuiGraphicsExtractor, g: StockView.Group, y: Int) {
        val x = pane.x
        val font = panel.font
        NineSlice.SLOT.draw(graphics, x + 3, y + 5, 12, 12)
        if (g.group.enabled) Icons.CHECKMARK.draw(graphics, x + 4, y + 6, 10)
        val query = filteredBy.orEmpty()
        val items = if (query.isEmpty()) g.items else g.items.filter { panel.found(it, query) }.ifEmpty { g.items }
        val icons = items.take(ICONS)
        val iconsX = x + pane.w - 2 - icons.size * 17
        icons.forEachIndexed { n, item -> IngredientIcons.draw(graphics, panel.shown(item.item).icon, iconsX + n * 17, y + 3) }
        val width = iconsX - x - 22
        graphics.drawString(font, font.fit(nameOf(g), width), x + 19, y + 3, if (g.group.enabled) WHITE else GRAY)
        val problems = g.items.count { it.state == StockState.PROBLEM }
        val crafting = g.items.count { it.state == StockState.CRAFTING }
        val (text, color) = when {
            !g.group.enabled -> tr("stock.off") to GRAY
            g.items.isEmpty() -> tr("stock.no_items") to GRAY
            problems > 0 -> tr("stock.problems", problems) to RED
            crafting > 0 -> tr("stock.crafting", crafting) to BLUE
            else -> tr("stock.keeps", short(g.group.stock.toLong())) to GRAY
        }
        graphics.drawString(font, font.fit(text, width), x + 19, y + 12, color)
    }

    private fun nameOf(g: StockView.Group) = g.group.name.ifEmpty { tr("stock.unnamed") }

    private fun overSwitch(mouseX: Int) = mouseX < pane.x + 17

    private fun tooltipOf(g: StockView.Group, onSwitch: Boolean): List<String> =
        if (onSwitch) trLines(if (g.group.enabled) "stock.on.tip" else "stock.off.tip")
        else trLines("stock.group.tip", nameOf(g), g.group.stock, g.group.batch, g.items.size) +
            g.items.filter { it.problem != null }.take(PROBLEMS).map { tr("stock.item_problem", panel.shown(it.item).name, it.problem!!.title).take(80) }

    override fun clickedRow(row: Int, mouseX: Int) {
        val id = groups[row].group.id
        click()
        if (overSwitch(mouseX)) panel.send(StockAction.TOGGLE, id) else panel.open(id)
    }

    override fun dropTarget(mouseX: Int, mouseY: Int): Int? = pane.rowAt(mouseX, mouseY)?.let { groups[it].group.id }

    private companion object {
        const val ROW_H = 22
        const val CPUS_X = 54
        /** Icons on a group's row. */
        const val ICONS = 4
        /** Problems in a group's tooltip. */
        const val PROBLEMS = 3
    }
}
