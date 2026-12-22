package alsderda.advancednodes.client

import alsderda.advancednodes.network.StockActionPayload
import alsderda.advancednodes.stock.Craftable
import alsderda.advancednodes.stock.StockAction
import alsderda.advancednodes.stock.StockManagerMenu
import alsderda.advancednodes.stock.StockRules
import alsderda.advancednodes.stock.StockState
import alsderda.advancednodes.stock.StockView
import damien.nodeworks.compat.AcsCompat
import damien.nodeworks.compat.buttonNum
import damien.nodeworks.compat.drawString
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderItem
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.ScrollableCountField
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
 * The Stock Manager. The main page has a grid of what the network can craft and no group has
 * yet, over the list of groups: drag an item from the grid onto a group to add it. A click on
 * a group opens its page, with its name, numbers and items, and a field that suggests items to add.
 */
class StockManagerScreen(menu: StockManagerMenu, inventory: Inventory, title: Component) :
    AnScreen<StockManagerMenu>(menu, inventory, title, StockLayout.SMALLEST.width, StockLayout.SMALLEST.height) {

    companion object {
        private const val PAD = StockLayout.PAD
        private const val CELL = StockLayout.CELL
        private const val SEARCH_Y = 24
        private const val GRID_Y = StockLayout.GRID_Y
        private const val GROUP_H = StockLayout.GROUP_H

        private const val NAME_Y = 24
        private const val NUMBERS_Y = 43
        private const val ADD_Y = 62
        private const val ITEMS_Y = StockLayout.ITEMS_Y
        private const val ITEM_H = StockLayout.ITEM_H
        private const val SUGGESTIONS = 6
        private const val SUGGESTION_H = 18

        private const val GREEN = 0xFF7BD88F.toInt()
        private const val BLUE = 0xFF8CA6FF.toInt()

        /** Kept for the session, as the terminal keeps its own. */
        private var searchGroups = false
    }

    private class Entry(val craftable: Craftable) {
        val stack: ItemStack = craftable.item.create()
        val name: String = stack.hoverName.string
        val search = name.lowercase()
    }

    private val names = HashMap<ItemStackTemplate, Pair<ItemStack, String>>()
    private fun shown(item: ItemStackTemplate) = names.getOrPut(item) { item.create().let { it to it.hoverName.string } }

    private var layout = StockLayout.SMALLEST
    private val grid = ScrollPane(CELL)
    private val groupList = ScrollPane(GROUP_H)
    private val itemList = ScrollPane(ITEM_H)
    override val panes get() = if (page == null) listOf(grid, groupList) else listOf(itemList)

    private var seenNews = -1
    private var search = ""
    /** Craftable and in no group, by name. */
    private var free: List<Entry> = emptyList()
    private var gridItems: List<Entry> = emptyList()
    private var groups: List<StockView.Group> = emptyList()

    /** The group whose page is open. */
    private var page: Int? = null
    /** The highest group id when "+" was pressed: the page of the next one opens when it arrives. */
    private var awaitingNewer: Int? = null
    private var deleteAsked = false
    private var dragged: Entry? = null

    private val maxCpus = SyncedNumber()
    private var cpuField: ScrollableCountField? = null

    private var addField: EditBox? = null
    private var addText = ""
    private var suggestOpen = false
    private var suggestions: List<Entry> = emptyList()
    private var suggested = 0

    private fun send(action: StockAction, group: Int = 0, name: String = "", number: Int = 0, batch: Int = 0, item: ItemStack = ItemStack.EMPTY) =
        PlatformServices.clientNetworking.sendToServer(StockActionPayload(menu.containerId, action, group, name, number, batch, item))

    private fun group(id: Int?) = menu.view.groups.firstOrNull { it.group.id == id }

    // ---- Layout -------------------------------------------------------------

    override fun init() {
        val topItem = grid.first * layout.columns
        layout = StockLayout.of(width, height)
        AcsCompat.setImageSize(this, layout.width, layout.height)
        super.init()
        // Another number of columns moves the items to other rows.
        grid.first = topItem / layout.columns
    }

    override fun build() {
        addField = null
        cpuField = null
        val group = group(page)
        if (group == null) {
            page = null
            buildMain()
        } else buildGroup(group)
        refresh()
    }

    private fun buildMain() {
        textField(PAD, SEARCH_Y, layout.inner - 18, "Search", search) {
            search = it
            grid.first = 0
            groupList.first = 0
            filter()
        }
        add(ChoiceButton(leftPos + PAD + layout.inner - 16, topPos + SEARCH_Y - 1, 16, 16, "G", searchGroups) {
            searchGroups = !searchGroups
            rebuildWidgets()
        }) {
            if (searchGroups) listOf("Searches groups too", "Shows the groups with a matching name or item") else listOf("Searches only the items above", "Click to search the groups too")
        }
        grid.place(leftPos + PAD, topPos + GRID_Y, layout.inner, layout.gridRows)
        // Hidden until the server sent the number, which is after the screen opened.
        cpuField = add(ScrollableCountField(font, leftPos + PAD + 58, topPos + layout.barY + 1, 24, 14, maxCpus.value ?: 1) {
            if (maxCpus.edit(it)) send(StockAction.CPUS, number = it)
        }.also {
            it.setValueBounds(1, StockRules.MAX_CPUS)
            it.visible = maxCpus.value != null
        }) {
            listOf("CPUs it may use at once", "Orders running: ${menu.view.running}", "Crafting CPUs on the network: ${menu.view.cpus}")
        }
        add(ChoiceButton(leftPos + PAD + layout.inner - 60, topPos + layout.barY, 60, 16, "+ Group") {
            awaitingNewer = menu.view.groups.maxOfOrNull { it.group.id } ?: 0
            send(StockAction.NEW)
        }.also { it.active = menu.view.groups.size < StockRules.MAX_GROUPS }) { listOf("Add a group") }
        groupList.place(leftPos + PAD, topPos + layout.groupsY, layout.inner, layout.groupRows)
    }

    private fun buildGroup(group: StockView.Group) {
        val g = group.group
        var name = g.name
        var stock = g.stock
        var batch = g.batch
        fun edit() = send(StockAction.EDIT, g.id, name, stock, batch)
        textField(PAD, NAME_Y, layout.inner - 42, "Name", name, StockRules.MAX_NAME) { if (it != name) { name = it; edit() } }
        add(ChoiceButton(leftPos + PAD + layout.inner - 40, topPos + NAME_Y - 1, 40, 16, if (g.enabled) "On" else "Off", g.enabled) {
            send(StockAction.TOGGLE, g.id)
        }) { listOf(if (g.enabled) "On" else "Off", "Click to turn this group ${if (g.enabled) "off" else "on"}") }
        add(ScrollableCountField(font, leftPos + PAD + 30, topPos + NUMBERS_Y, 50, 14, stock) { if (it != stock) { stock = it; edit() } }.also {
            it.setValueBounds(1, StockRules.MAX_STOCK)
        }) { listOf("Keep this many of each item", "Scroll to change it") }
        add(ScrollableCountField(font, leftPos + PAD + layout.inner - 50, topPos + NUMBERS_Y, 50, 14, batch) { if (it != batch) { batch = it; edit() } }.also {
            it.setValueBounds(1, StockRules.MAX_BATCH)
        }) { listOf("Craft this many at a time", "One batch is ordered whenever there are fewer than to keep") }
        addField = textField(PAD, ADD_Y, layout.inner, "Add an item", addText) {
            addText = it
            suggested = 0
            suggestOpen = true
            suggest()
        }
        itemList.place(leftPos + PAD, topPos + ITEMS_Y, layout.inner, layout.itemRows)
        add(ChoiceButton(leftPos + PAD, topPos + layout.buttonsY, 60, 16, "Back") { open(null) })
        add(ChoiceButton(leftPos + PAD + layout.inner - 80, topPos + layout.buttonsY, 80, 16, if (deleteAsked) "Really delete?" else "Delete group", deleteAsked) {
            if (deleteAsked) {
                send(StockAction.DELETE, g.id)
                open(null)
            } else {
                deleteAsked = true
                rebuildWidgets()
            }
        })
    }

    private fun open(id: Int?) {
        page = id
        deleteAsked = false
        addText = ""
        suggestOpen = false
        itemList.first = 0
        rebuildWidgets()
    }

    // ---- What to show -------------------------------------------------------

    override fun containerTick() {
        super.containerTick()
        syncCpus()
        if (seenNews == menu.news) return
        val newer = awaitingNewer?.let { before -> menu.view.groups.firstOrNull { it.group.id > before } }
        when {
            newer != null -> {
                awaitingNewer = null
                open(newer.group.id)
            }
            page != null && group(page) == null -> open(null)
            // The on and off button is the only widget that shows what the server says. The
            // fields are left alone, someone may be typing in them.
            page != null && group(page)?.group?.enabled != shownEnabled && focused !is EditBox -> rebuildWidgets()
            else -> refresh()
        }
    }

    private fun syncCpus() {
        if (!menu.loaded) return
        maxCpus.tick(menu.view.maxCpus)
        val field = cpuField ?: return
        // Someone may be typing in it.
        if (field.isFocused) return
        maxCpus.value?.let { field.setCurrentValue(it) }
        field.visible = true
    }

    private var shownEnabled: Boolean? = null

    private fun refresh() {
        seenNews = menu.news
        shownEnabled = group(page)?.group?.enabled
        val grouped = menu.view.groups.flatMapTo(HashSet()) { g -> g.items.map { it.item } }
        free = menu.craftables.filter { it.item !in grouped }.map { Entry(it) }.sortedBy { it.search }
        filter()
        suggest()
        itemList.rows = group(page)?.items?.size ?: 0
    }

    private fun filter() {
        val query = search.lowercase().trim()
        gridItems = if (query.isEmpty()) free else free.filter { StockRules.matches(it.search, query) }
        grid.rows = (gridItems.size + layout.columns - 1) / layout.columns
        groups = if (query.isEmpty() || !searchGroups) menu.view.groups else menu.view.groups.filter { g ->
            StockRules.matches(g.group.name.lowercase(), query) || g.items.any { found(it, query) }
        }
        groupList.rows = groups.size
    }

    private fun found(item: StockView.Item, query: String) = StockRules.matches(shown(item.item).second.lowercase(), query)

    private fun suggest() {
        val query = addText.lowercase().trim()
        suggestions = free.filter { StockRules.matches(it.search, query) }
            .sortedBy { if (it.search.startsWith(query)) 0 else 1 }.take(SUGGESTIONS)
        suggested = suggested.coerceIn(0, (suggestions.size - 1).coerceAtLeast(0))
    }

    // ---- Drawing ------------------------------------------------------------

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (page == null) drawMain(graphics, mouseX, mouseY) else group(page)?.let { drawGroup(graphics, it, mouseX, mouseY) }
    }

    private fun count(graphics: GuiGraphicsExtractor, n: Long, x: Int, y: Int) {
        val text = short(n)
        // Half size in the lower right corner, as terminals do.
        val pose = graphics.pose()
        pose.pushMatrix()
        pose.translate(x + 16.5f - font.width(text) * 0.5f, y + 12f)
        pose.scale(0.5f, 0.5f)
        graphics.drawString(font, text, 0, 0, WHITE)
        pose.popMatrix()
    }

    private fun short(n: Long): String = when {
        n >= 1_000_000_000 -> "${n / 1_000_000_000}B"
        n >= 1_000_000 -> "${n / 1_000_000}M"
        n >= 10_000 -> "${n / 1_000}K"
        else -> n.toString()
    }

    private fun drawMain(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        NineSlice.drawSlotGrid(graphics, grid.x, grid.y, layout.columns, layout.gridRows)
        grid.forEachShown { row, y ->
            for (column in 0 until layout.columns) {
                val entry = gridItems.getOrNull(row * layout.columns + column) ?: break
                val x = grid.x + column * CELL + 1
                if (entry.craftable.item == dragged?.craftable?.item) continue
                graphics.renderItem(entry.stack, x, y + 1)
            }
        }
        if (gridItems.isEmpty()) {
            val text = when {
                search.isNotBlank() -> "No matches"
                menu.craftables.isEmpty() -> "Nothing to craft on this network"
                else -> "Everything is in a group"
            }
            graphics.drawString(font, text, grid.x + (grid.w - font.width(text)) / 2, grid.y + grid.h / 2 - 4, LABEL_GRAY)
        }
        grid.drawBar(graphics, mouseX, mouseY)
        gridAt(mouseX, mouseY)?.let { entry ->
            if (dragged == null) tooltip(listOf(entry.name, "In storage: ${entry.craftable.stored}", "Drag onto a group to keep it in stock"))
        }

        label(graphics, "Max CPUs", PAD + 1, layout.barY + 5)

        NineSlice.PANEL_INSET.draw(graphics, groupList.x - 1, groupList.y - 1, groupList.w + 2, groupList.h + 2)
        val hovered = groupList.rowAt(mouseX, mouseY)
        groupList.forEachShown { i, y -> drawGroupRow(graphics, groups[i], i, y, i == hovered, mouseX) }
        if (groups.isEmpty()) {
            val text = if (menu.view.groups.isEmpty()) "Add a group to start" else "No matches"
            graphics.drawString(font, text, groupList.x + (groupList.w - font.width(text)) / 2, groupList.y + groupList.h / 2 - 4, LABEL_GRAY)
        }
        groupList.drawBar(graphics, mouseX, mouseY)
    }

    private fun drawGroupRow(graphics: GuiGraphicsExtractor, g: StockView.Group, i: Int, y: Int, hovered: Boolean, mouseX: Int) {
        val x = groupList.x
        (if (i % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).draw(graphics, x, y, groupList.w, GROUP_H)
        NineSlice.SLOT.draw(graphics, x + 3, y + 5, 12, 12)
        if (g.group.enabled) Icons.CHECKMARK.draw(graphics, x + 4, y + 6, 10)
        val query = search.lowercase().trim()
        val items = if (query.isEmpty() || !searchGroups) g.items else g.items.sortedBy { if (found(it, query)) 0 else 1 }
        val icons = items.take(layout.columns - 5)
        val iconsX = x + groupList.w - 2 - icons.size * 17
        icons.forEachIndexed { n, item -> graphics.renderItem(shown(item.item).first, iconsX + n * 17, y + 3) }
        val width = iconsX - x - 22
        graphics.drawString(font, fit(g.group.name.ifEmpty { "Unnamed" }, width), x + 19, y + 3, if (g.group.enabled) WHITE else LABEL_GRAY)
        val problems = g.items.count { it.state == StockState.PROBLEM }
        val crafting = g.items.count { it.state == StockState.CRAFTING }
        val (text, color) = when {
            !g.group.enabled -> "Off" to LABEL_GRAY
            g.items.isEmpty() -> "No items" to LABEL_GRAY
            problems > 0 -> "Problems: $problems" to PROBLEM
            crafting > 0 -> "Crafting: $crafting" to BLUE
            else -> "Keep ${short(g.group.stock.toLong())}" to LABEL_GRAY
        }
        graphics.drawString(font, fit(text, width), x + 19, y + 12, color)
        if (!hovered) return
        graphics.fill(x, y, x + groupList.w, y + GROUP_H, if (dragged != null) 0x507A86FF else 0x22FFFFFF)
        if (dragged != null) return
        if (mouseX < x + 17) tooltip(listOf(if (g.group.enabled) "On" else "Off", "Click to turn it ${if (g.group.enabled) "off" else "on"}"))
        else tooltip(listOf(g.group.name.ifEmpty { "Unnamed" }, "Keeps ${g.group.stock} of each item, crafts ${g.group.batch} at a time", "Items: ${g.items.size}", "Click to edit") +
            g.items.filter { it.state == StockState.PROBLEM }.take(3).map { "${shown(it.item).second}: ${it.problem}".take(80) })
    }

    private fun drawGroup(graphics: GuiGraphicsExtractor, g: StockView.Group, mouseX: Int, mouseY: Int) {
        label(graphics, "Keep", PAD + 1, NUMBERS_Y + 4)
        label(graphics, "Batch", PAD + layout.inner - 82, NUMBERS_Y + 4)
        NineSlice.PANEL_INSET.draw(graphics, itemList.x - 1, itemList.y - 1, itemList.w + 2, itemList.h + 2)
        val hovered = if (dropdownRow(mouseX, mouseY) == null) itemList.rowAt(mouseX, mouseY) else null
        itemList.forEachShown { i, y ->
            val item = g.items.getOrNull(i) ?: return@forEachShown
            val (stack, name) = shown(item.item)
            val x = itemList.x
            (if (i % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).draw(graphics, x, y, itemList.w, ITEM_H)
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
        if (g.items.isEmpty()) {
            val text = "Type an item's name above to add it"
            graphics.drawString(font, fit(text, itemList.w - 4), itemList.x + 2, itemList.y + itemList.h / 2 - 4, LABEL_GRAY)
        }
        itemList.drawBar(graphics, mouseX, mouseY)
    }

    override fun drawOver(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (page == null) {
            // Over the item icons.
            grid.forEachShown { row, y ->
                for (column in 0 until layout.columns) {
                    val entry = gridItems.getOrNull(row * layout.columns + column) ?: break
                    if (entry.craftable.item != dragged?.craftable?.item && entry.craftable.stored > 0) count(graphics, entry.craftable.stored, grid.x + column * CELL + 1, y + 1)
                }
            }
            dragged?.let { graphics.renderItem(it.stack, mouseX - 8, mouseY - 8) }
            return
        }
        if (addField?.isFocused == true && !suggestOpen && addText.isEmpty()) suggestOpen = true
        if (!suggestOpen) return
        val x = leftPos + PAD
        val top = topPos + ADD_Y + 15
        val rows = suggestions.size.coerceAtLeast(1)
        graphics.nextStratum()
        NineSlice.TOOLTIP.draw(graphics, x, top, itemList.w, rows * SUGGESTION_H + 2)
        dropdownRow(mouseX, mouseY)?.let { if (it < suggestions.size) suggested = it }
        if (suggestions.isEmpty()) {
            graphics.drawString(font, if (free.isEmpty()) "Nothing left to add" else "No craftable item matches", x + 5, top + 6, LABEL_GRAY)
        }
        suggestions.forEachIndexed { i, entry ->
            val y = top + 1 + i * SUGGESTION_H
            if (i == suggested) graphics.fill(x + 1, y, x + itemList.w - 1, y + SUGGESTION_H, 0x407A86FF)
            graphics.renderItem(entry.stack, x + 3, y + 1)
            graphics.drawString(font, fit(entry.name, itemList.w - 28), x + 23, y + 5, WHITE)
        }
    }

    // ---- Input --------------------------------------------------------------

    private fun gridAt(mx: Int, my: Int): Entry? {
        val row = grid.rowAt(mx, my) ?: return null
        return gridItems.getOrNull(row * layout.columns + (mx - grid.x) / CELL)
    }

    /** The line of the open suggestion list at the mouse. */
    private fun dropdownRow(mx: Int, my: Int): Int? {
        if (!suggestOpen || page == null) return null
        val y = my - (topPos + ADD_Y + 16)
        if (mx !in leftPos + PAD until leftPos + PAD + itemList.w || y < 0) return null
        return (y / SUGGESTION_H).takeIf { it < suggestions.size.coerceAtLeast(1) }
    }

    private fun addSuggested(index: Int) {
        val entry = suggestions.getOrNull(index) ?: return
        val id = page ?: return
        send(StockAction.ADD, id, item = entry.stack)
        click()
        addField?.value = ""
        suggestOpen = true
        addField?.let { setFocused(it) }
    }

    override fun panelClicked(event: MouseButtonEvent): Boolean {
        val mx = event.mouseX.toInt()
        val my = event.mouseY.toInt()
        if (page != null) return groupClicked(mx, my)
        gridAt(mx, my)?.let {
            if (event.buttonNum == 0) dragged = it
            return true
        }
        val g = groupList.rowAt(mx, my)?.let { groups[it] } ?: return false
        click()
        if (mx < groupList.x + 17) send(StockAction.TOGGLE, g.group.id) else open(g.group.id)
        return true
    }

    private fun groupClicked(mx: Int, my: Int): Boolean {
        dropdownRow(mx, my)?.let {
            addSuggested(it)
            return true
        }
        if (suggestOpen && addField?.isMouseOver(mx.toDouble(), my.toDouble()) != true) {
            suggestOpen = false
            return itemList.contains(mx, my)
        }
        val item = itemList.rowAt(mx, my)?.let { group(page)?.items?.getOrNull(it) } ?: return false
        if (mx < itemList.x + itemList.w - 16) return false
        click()
        send(StockAction.REMOVE, page!!, item = shown(item.item).first)
        return true
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean =
        dragged != null || super.mouseDragged(event, dragX, dragY)

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        val entry = dragged ?: return super.mouseReleased(event)
        dragged = null
        groupList.rowAt(event.mouseX.toInt(), event.mouseY.toInt())?.let {
            send(StockAction.ADD, groups[it].group.id, item = entry.stack)
            click()
        }
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (suggestOpen && focused != null && focused === addField) when (event.key) {
            GLFW.GLFW_KEY_DOWN -> { suggested = (suggested + 1).coerceAtMost((suggestions.size - 1).coerceAtLeast(0)); return true }
            GLFW.GLFW_KEY_UP -> { suggested = (suggested - 1).coerceAtLeast(0); return true }
            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_TAB -> { addSuggested(suggested); return true }
            GLFW.GLFW_KEY_ESCAPE -> { suggestOpen = false; setFocused(null); return true }
        }
        // Escape on a group's page goes back to the groups first.
        if (page != null && event.key == GLFW.GLFW_KEY_ESCAPE && focused !is EditBox) {
            open(null)
            return true
        }
        return super.keyPressed(event)
    }
}
