package alsderda.advancednodes.client

import alsderda.advancednodes.config.AnClientConfig
import alsderda.advancednodes.craft.CraftProblems
import alsderda.advancednodes.network.StockActionPayload
import alsderda.advancednodes.network.StockViewPayload
import alsderda.advancednodes.stock.StockAction
import alsderda.advancednodes.stock.StockManagerBlock
import alsderda.advancednodes.stock.StockRules
import alsderda.advancednodes.stock.StockState
import alsderda.advancednodes.stock.StockView
import damien.nodeworks.compat.buttonNum
import damien.nodeworks.compat.drawString
import damien.nodeworks.compat.hasAltDownCompat
import damien.nodeworks.compat.hasShiftDownCompat
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderComponentTooltip
import damien.nodeworks.compat.renderItem
import damien.nodeworks.platform.CraftWarning
import damien.nodeworks.platform.ItemInfo
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.InventoryRepo
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.screen.InventoryTerminalScreen
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.ScrollableCountField
import damien.nodeworks.screen.widget.SlicedButton
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.renderer.Rect2i
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import org.lwjgl.glfw.GLFW
import java.util.function.Predicate

/** What `StockManagerScreenMixin` adds to a terminal screen. */
interface StockTerminalHost {
    fun advancedNodesStockPanel(): StockPanel?
    fun advancedNodesAdd(widget: AbstractWidget)
    fun advancedNodesRemove(widget: AbstractWidget)
}

/** What `InventoryRepoMixin` adds to a terminal's item list. */
interface StockRepo {
    /** List only what [only] takes, instead of the kinds the terminal is set to. */
    fun advancedNodesOnly(only: Predicate<InventoryRepo.RepoEntry>)
    fun advancedNodesEntries(): Collection<InventoryRepo.RepoEntry>
    /** The terminal's own search, with its `@mod` and `#tag`. */
    fun advancedNodesMatches(entry: InventoryRepo.RepoEntry, search: String): Boolean
}

/**
 * The right half of the Stock Manager. The left half is Nodeworks' own Inventory Terminal, as
 * high as the window and limited to what the network can craft and no group has yet. This is
 * the list of groups, or the group that was clicked: its name, numbers and items. Items are
 * dragged from the grid onto a group in the list or into the open one.
 *
 * `StockManagerScreenMixin` drives it.
 */
class StockPanel(private val screen: InventoryTerminalScreen, private val host: StockTerminalHost, private val repo: InventoryRepo) {

    companion object {
        /** How much wider the panel makes the terminal's window. */
        const val WIDTH = 188
        /** Rows the grid gets on top of the layout's own, in place of the crafting grid and inventory. */
        const val MORE_ROWS = 7
        private const val W = WIDTH - 8
        private const val CELL = 18
        /** The buttons at the right of the window, as large and as far out as the terminal's at its left. */
        private const val SIDE = 20
        private const val SIDE_STEP = 22
        private const val GROUP_H = 22
        private const val ITEM_H = 20
        /** Icons on a group's row. */
        private const val ICONS = 4

        private const val WHITE = AnScreen.WHITE
        private const val GRAY = AnScreen.LABEL_GRAY
        private const val RED = AnScreen.PROBLEM
        private const val GREEN = 0xFF7BD88F.toInt()
        private const val BLUE = 0xFF8CA6FF.toInt()

        private var searchGroups by AnClientConfig::stockSearchGroups
        private var byStatus by AnClientConfig::stockByStatus
        private var only by AnClientConfig::stockFilter

        /** What the filter button goes through, null for everything. */
        private val FILTERS = listOf(null, StockState.PROBLEM, StockState.WAITING, StockState.CRAFTING, StockState.STOCKED)

        @JvmStatic
        fun isStockManager(menu: InventoryTerminalMenu): Boolean {
            val pos = menu.terminalPos ?: return false
            return !menu.hasCrystalSlot && Minecraft.getInstance().level?.getBlockState(pos)?.block is StockManagerBlock
        }

        @JvmStatic
        fun isOpen(): Boolean = (Minecraft.getInstance().screen as? StockTerminalHost)?.advancedNodesStockPanel() != null

        fun receive(payload: StockViewPayload) {
            val screen = InventoryTerminalScreen.liveScreen() ?: return
            if (screen.menu.containerId == payload.containerId) (screen as StockTerminalHost).advancedNodesStockPanel()?.receive(payload.view)
        }
    }

    /** An item and its data, the way both the terminal and the groups can be asked for it. */
    private data class Key(val id: String, val components: DataComponentPatch)
    private class Shown(val stack: ItemStack, val name: String, val entry: InventoryRepo.RepoEntry)

    private val font = Minecraft.getInstance().font
    private val repoHooks = repo as StockRepo

    private var view = StockView(emptyList(), 1, 0, 0)
    private var loaded = false
    private var grouped: Set<Key> = emptySet()
    private val shownItems = HashMap<ItemStackTemplate, Shown>()

    // Where it is on the screen.
    private var x = 0
    private var y = 0
    private var bottom = 0
    private var gridX = 0
    private var gridY = 0
    private var columns = 9
    private var gridRows = 5

    private val groupList = ScrollPane(GROUP_H)
    private val itemList = ScrollPane(ITEM_H)
    private val pane get() = if (page == null) groupList else itemList
    private var groups: List<StockView.Group> = emptyList()
    private var filteredBy: String? = null

    /** The group that is open. */
    private var page: Int? = null
    /** Its items in the order they are listed. */
    private var rows: List<StockView.Item> = emptyList()
    private var known: Set<ItemStackTemplate> = emptySet()
    private var mouseOnList = false
    private var deleteAsked = false
    private var enabledButton: ChoiceButton? = null
    private var addButton: ChoiceButton? = null

    /** The highest group id when "+ Group" was pressed: the next one opens when it arrives. */
    private var awaitingNewer: Int? = null
    private var dragged: ItemStack = ItemStack.EMPTY
    /** The item in the grid that was clicked last. */
    private var lastClicked: Key? = null

    private val widgets = ArrayList<Pair<AbstractWidget, () -> List<String>>>()
    private val maxCpus = SyncedNumber()
    private var cpuField: ScrollableCountField? = null
    private var tooltip: List<String> = emptyList()

    /** The search, for the box the terminal makes anew. */
    val keptSearch: String get() = repo.searchText

    init {
        limit()
    }

    private fun send(action: StockAction, group: Int = 0, name: String = "", number: Int = 0, batch: Int = 0, items: List<ItemStack> = emptyList()) =
        PlatformServices.clientNetworking.sendToServer(StockActionPayload(screen.menu.containerId, action, group, name, number, batch, items))

    private fun group(id: Int?) = view.groups.firstOrNull { it.group.id == id }

    // ---- The terminal's item list -------------------------------------------

    /** Free to put in a group. The terminal also calls items craftable that nothing would make. */
    private fun free(entry: InventoryRepo.RepoEntry): Boolean =
        !entry.isFluid && entry.info.isCraftable && entry.info.craftWarning == CraftWarning.NONE &&
            Key(entry.info.itemId, entry.info.componentsPatch) !in grouped

    private fun limit() {
        repo.filterMode = InventoryRepo.FilterMode.RECIPES
        repoHooks.advancedNodesOnly { free(it) }
    }

    private fun stackOf(entry: InventoryRepo.RepoEntry): ItemStack {
        val item = Identifier.tryParse(entry.info.itemId)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) } ?: return ItemStack.EMPTY
        return ItemStack(item).also { it.applyComponents(entry.info.componentsPatch) }
    }

    private fun shown(item: ItemStackTemplate): Shown = shownItems.getOrPut(item) {
        val stack = item.create()
        val name = stack.hoverName.string
        val id = BuiltInRegistries.ITEM.getKey(stack.item).toString()
        Shown(stack, name, InventoryRepo.RepoEntry(-1, ItemInfo(id, name, 0, stack.maxStackSize, false, true, stack.componentsPatch)))
    }

    // ---- News from the server -----------------------------------------------

    private fun receive(to: StockView) {
        view = to
        loaded = true
        val now = to.groups.flatMapTo(HashSet()) { g -> g.items.map { shown(it.item).entry.info.let { i -> Key(i.itemId, i.componentsPatch) } } }
        if (now != grouped) {
            grouped = now
            limit()
        }
        filteredBy = null
        val newer = awaitingNewer?.let { before -> view.groups.firstOrNull { it.group.id > before } }
        if (newer != null) {
            awaitingNewer = null
            open(newer.group.id)
        } else if (page != null && group(page) == null) open(null)
        // The fields are left alone, someone may be typing in them.
        group(page)?.group?.let { g ->
            enabledButton?.text = if (g.enabled) "On" else "Off"
            enabledButton?.selected = g.enabled
        }
        arrange(hold = mouseOnList)
    }

    /** List the open group's items anew. An item's status can change at any moment, so while the
     *  mouse is on the list the rows stay where they are, or a click would hit another item. */
    private fun arrange(hold: Boolean = false) {
        val group = group(page)
        val on = group?.group?.enabled == true
        val now = group?.items.orEmpty().associateBy { it.item }
        rows = if (hold && now.keys == known) rows.mapNotNull { now[it.item] }
        else StockRules.arrange(group?.items.orEmpty(), byStatus && on, only.takeIf { on }, { shown(it.item).name }, { it.state })
        known = now.keys
        itemList.rows = rows.size
    }

    fun tick() {
        if (!loaded) return
        if (!mouseOnList) arrange()
        maxCpus.tick(view.maxCpus)
        val field = cpuField ?: return
        // Someone may be typing in it.
        if (field.isFocused) return
        maxCpus.value?.let { field.setCurrentValue(it) }
        field.visible = true
    }

    /** The groups to list, looked up again when the search or the groups changed. */
    private fun filter() {
        val query = if (searchGroups) repo.searchText.trim() else ""
        if (query == filteredBy) return
        if (filteredBy != null) groupList.first = 0
        filteredBy = query
        groups = view.groups.filter { g ->
            query.isEmpty() || StockRules.matches(g.group.name.lowercase(), query.lowercase()) || g.items.any { found(it, query) }
        }.sortedBy { StockRules.sortKey(it.group.name) }
        groupList.rows = groups.size
    }

    private fun found(item: StockView.Item, query: String) = repoHooks.advancedNodesMatches(shown(item.item).entry, query)

    // ---- Layout -------------------------------------------------------------

    /** Of the terminal's own buttons, keep the layout, sorting, auto-focus and JEI sync. The
     *  grid only has craftable items, so there is no filter or kind to choose. */
    fun arrangeButtons(sideX: Int, sideY: Int, craftButtonsX: Int) {
        for (button in screen.children().filterIsInstance<SlicedButton>()) {
            when (button.x) {
                craftButtonsX -> host.advancedNodesRemove(button)
                sideX -> when ((button.y - sideY) / 22) {
                    2, 3 -> host.advancedNodesRemove(button)
                    4, 5 -> button.y -= 2 * 22
                }
            }
        }
    }

    /** The terminal was laid out. The panel goes right of its grid, from the search down to the
     *  end of the grid. */
    fun place(gridX: Int, gridY: Int, columns: Int, gridRows: Int) {
        this.gridX = gridX
        this.gridY = gridY
        this.columns = columns
        this.gridRows = gridRows
        x = gridX + columns * CELL + 10 + 8
        y = gridY - 21
        bottom = gridY + gridRows * CELL
        widgets.clear()
        build()
    }

    private fun rebuild() {
        val focused = screen.focused
        for ((widget, _) in widgets) {
            if (widget === focused) screen.setFocused(null)
            host.advancedNodesRemove(widget)
        }
        widgets.clear()
        build()
    }

    private fun <T : AbstractWidget> add(widget: T, tip: () -> List<String> = { emptyList() }): T {
        host.advancedNodesAdd(widget)
        widgets += widget to tip
        return widget
    }

    private fun build() {
        cpuField = null
        enabledButton = null
        addButton = null
        // Next to the search, in the room the terminal's search box gave up.
        add(ChoiceButton(gridX + columns * CELL + 10 - 16, gridY - 21, 16, 16, "G", searchGroups, GREEN) {
            searchGroups = !searchGroups
            rebuild()
        }) {
            if (searchGroups) listOf("Search groups: On", "Shows the groups with a matching name or item") else listOf("Search groups: Off", "Click to search the groups too")
        }
        val group = group(page)
        if (group == null) {
            page = null
            buildGroups()
        } else buildGroup(group.group.id, group)
    }

    private fun buildGroups() {
        // Hidden until the server sent the number, which is after the screen opened.
        cpuField = add(ScrollableCountField(font, x + 54, y + 1, 26, 14, maxCpus.value ?: 1) {
            if (maxCpus.edit(it)) send(StockAction.CPUS, number = it)
        }.also {
            it.setValueBounds(1, StockRules.MAX_CPUS)
            it.visible = maxCpus.value != null
        }) {
            listOf("CPUs it may use at once", "Orders running: ${view.running}", "Crafting CPUs on the network: ${view.cpus}")
        }
        add(ChoiceButton(x + W - 60, y, 60, 16, "+ Group") {
            if (view.groups.size < StockRules.MAX_GROUPS) {
                awaitingNewer = view.groups.maxOfOrNull { it.group.id } ?: 0
                send(StockAction.NEW)
            }
        }) { listOf(if (view.groups.size < StockRules.MAX_GROUPS) "Add a group" else "There is no room for more groups") }
        placeList(groupList, gridY, bottom)
    }

    /** In an inset from [top] to [end]. */
    private fun placeList(list: ScrollPane, top: Int, end: Int) = (end - top - 2).let { list.place(x + 1, top + 1, W - 1, it / list.rowH, it) }

    private fun buildGroup(id: Int, group: StockView.Group) {
        var name = group.group.name
        var stock = group.group.stock
        var batch = group.group.batch
        fun edit() = send(StockAction.EDIT, id, name, stock, batch)
        add(ChoiceButton(x, y, 34, 16, "Back") { open(null) }) { listOf("Back to the groups") }
        add(EditBox(font, x + 37, y + 1, W - 37 - 31, 14, Component.literal("Name")).also {
            it.setMaxLength(StockRules.MAX_NAME)
            it.setTextColor(WHITE)
            it.setHint(Component.literal("Name").withStyle(ChatFormatting.DARK_GRAY))
            it.value = name
            it.setResponder { to -> if (to != name) { name = to; edit() } }
        })
        enabledButton = add(ChoiceButton(x + W - 28, y, 28, 16, if (group.group.enabled) "On" else "Off", group.group.enabled) {
            send(StockAction.TOGGLE, id)
        }) { listOf("Click to turn this group ${if (group(id)?.group?.enabled == true) "off" else "on"}") }
        add(ScrollableCountField(font, x + 28, gridY + 1, 50, 14, stock) { if (it != stock) { stock = it; edit() } }.also {
            it.setValueBounds(1, StockRules.MAX_STOCK)
        }) { listOf("Keep this many of each item", "Scroll to change it") }
        add(ScrollableCountField(font, x + W - 50, gridY + 1, 50, 14, batch) { if (it != batch) { batch = it; edit() } }.also {
            it.setValueBounds(1, StockRules.MAX_BATCH)
        }) { listOf("Craft this many at a time", "One batch is ordered whenever there are fewer than to keep") }
        listButton(0, if (byStatus) Icons.CHECKMARK else Icons.SORT_ALPHA, { byStatus = !byStatus }) {
            listOf("Sort: ${if (byStatus) "Status" else "Name"}")
        }
        val filterIcon = when (only) {
            StockState.PROBLEM -> Icons.WARNING
            StockState.WAITING -> Icons.CRAFTING_IN_PROGRESS
            StockState.CRAFTING -> Icons.FILTER_RECIPES
            StockState.STOCKED -> Icons.FILTER_STORAGE
            else -> Icons.FILTER_BOTH
        }
        listButton(1, filterIcon, { only = FILTERS[(FILTERS.indexOf(only) + 1) % FILTERS.size] }) {
            val now = group(id)
            listOf("Filter: ${only?.text ?: "All"}", when {
                now?.group?.enabled == false -> "The group is off, so all items are shown"
                else -> "Showing ${rows.size} of ${now?.items?.size ?: 0} items"
            })
        }
        addButton = add(ChoiceButton(x, bottom - 16, W - 80 - 3, 16, "") {
            val items = found().take(room())
            if (items.isNotEmpty()) send(StockAction.ADD, id, items = items)
        }) {
            val found = found().size
            val room = room()
            listOf("Add what the search finds", when {
                room == 0 -> "This group is full"
                repo.searchText.isBlank() -> "Search for items on the left first"
                found == 0 -> "Nothing found"
                found > room -> "Adds the first $room of $found items, then the group is full"
                else -> "Items: $found"
            })
        }
        showAddButton()
        add(ChoiceButton(x + W - 80, bottom - 16, 80, 16, if (deleteAsked) "Really delete?" else "Delete group", deleteAsked) {
            if (deleteAsked) {
                send(StockAction.DELETE, id)
                open(null)
            } else {
                deleteAsked = true
                rebuild()
            }
        })
        placeList(itemList, gridY + 19, bottom - 19)
        arrange()
    }

    /** What the grid lists for the search. */
    private fun found(): List<ItemStack> {
        repo.ensureUpdated()
        return repo.view.map { stackOf(it) }.filter { !it.isEmpty }
    }

    /** How many more items the open group takes. */
    private fun room() = StockRules.MAX_ITEMS - (group(page)?.items?.size ?: 0)

    /** Greyed out while there is nothing to add. */
    private fun showAddButton() {
        val button = addButton ?: return
        repo.ensureUpdated()
        val count = if (repo.searchText.isBlank() || repo.isLoadingFullSync) 0 else minOf(repo.viewSize, room())
        button.active = count > 0
        button.text = when {
            room() == 0 -> "Group is full"
            count == 0 -> "Add matches"
            count == 1 -> "Add 1 match"
            else -> "Add $count matches"
        }
    }

    /** Where there are buttons at the right of the window, for JEI to keep its items away from just those. */
    fun sideAreas(): List<Rect2i> = widgets.map { it.first }.filter { it.x == sideX }.map { Rect2i(it.x, it.y, it.width, it.height) }
    private val sideX get() = x + W + 8 + 4
    private val sideY get() = gridY - 22

    /** Button [n] from the top at the right of the window, for what the open group lists. */
    private fun listButton(n: Int, icon: Icons, change: () -> Unit, tip: () -> List<String>) {
        add(SlicedButton.create(sideX, sideY + n * SIDE_STEP, SIDE, SIDE, "", icon) {
            change()
            itemList.first = 0
            rebuild()
        }, tip)
    }

    private fun open(id: Int?) {
        page = id
        deleteAsked = false
        mouseOnList = false
        itemList.first = 0
        rebuild()
    }

    // ---- Drawing ------------------------------------------------------------

    private fun click() = Minecraft.getInstance().soundManager.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f))

    private fun fit(text: String, width: Int): String =
        if (font.width(text) <= width) text else font.plainSubstrByWidth(text, width - font.width("...")) + "..."

    private fun short(n: Long): String = when {
        n >= 1_000_000_000 -> "${n / 1_000_000_000}B"
        n >= 1_000_000 -> "${n / 1_000_000}M"
        n >= 10_000 -> "${n / 1_000}K"
        else -> n.toString()
    }

    private fun centered(graphics: GuiGraphicsExtractor, text: String, x: Int, y: Int, w: Int, h: Int) =
        fit(text, w - 4).let { graphics.drawString(font, it, x + (w - font.width(it)) / 2, y + h / 2 - 4, GRAY) }

    /** Behind the widgets. [active] is false while the terminal's craft dialogue is open. */
    fun draw(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, active: Boolean) {
        tooltip = emptyList()
        filter()
        showAddButton()
        // Every element is compared with all before it in its stratum, and the terminal drew hundreds.
        graphics.nextStratum()
        val mx = if (active) mouseX else -1
        val group = group(page)
        if (group == null) drawGroups(graphics, mx, mouseY) else drawItems(graphics, group, mx, mouseY)
    }

    private fun drawGroups(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        graphics.drawString(font, "Max CPUs", x + 1, y + 4, GRAY)
        NineSlice.PANEL_INSET.drawStretched(graphics, groupList.x - 1, groupList.y - 1, groupList.w + 2, groupList.h + 2)
        val hovered = groupList.rowAt(mouseX, mouseY)
        groupList.forEachShown { i, y -> drawGroupRow(graphics, groups[i], i, y, i == hovered, mouseX) }
        if (loaded && groups.isEmpty()) {
            centered(graphics, if (view.groups.isEmpty()) "Add a group to start" else "No matches", groupList.x, groupList.y, groupList.w, groupList.h)
        }
        groupList.drawBar(graphics, mouseX, mouseY)
    }

    private fun drawGroupRow(graphics: GuiGraphicsExtractor, g: StockView.Group, i: Int, y: Int, hovered: Boolean, mouseX: Int) {
        val x = groupList.x
        (if (i % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).drawStretched(graphics, x, y, groupList.w, GROUP_H)
        NineSlice.SLOT.draw(graphics, x + 3, y + 5, 12, 12)
        if (g.group.enabled) Icons.CHECKMARK.draw(graphics, x + 4, y + 6, 10)
        val query = filteredBy.orEmpty()
        val items = if (query.isEmpty()) g.items else g.items.filter { found(it, query) }.ifEmpty { g.items }
        val icons = items.take(ICONS)
        val iconsX = x + groupList.w - 2 - icons.size * 17
        icons.forEachIndexed { n, item -> graphics.renderItem(shown(item.item).stack, iconsX + n * 17, y + 3) }
        val width = iconsX - x - 22
        graphics.drawString(font, fit(g.group.name.ifEmpty { "Unnamed" }, width), x + 19, y + 3, if (g.group.enabled) WHITE else GRAY)
        val problems = g.items.count { it.state == StockState.PROBLEM }
        val crafting = g.items.count { it.state == StockState.CRAFTING }
        val (text, color) = when {
            !g.group.enabled -> "Off" to GRAY
            g.items.isEmpty() -> "No items" to GRAY
            problems > 0 -> "Problems: $problems" to RED
            crafting > 0 -> "Crafting: $crafting" to BLUE
            else -> "Keep ${short(g.group.stock.toLong())}" to GRAY
        }
        graphics.drawString(font, fit(text, width), x + 19, y + 12, color)
        if (!hovered) return
        graphics.fill(x, y, x + groupList.w, y + GROUP_H, if (dragged.isEmpty) 0x22FFFFFF else 0x507A86FF)
        tooltip = if (mouseX < x + 17) listOf(if (g.group.enabled) "On" else "Off", "Click to turn it ${if (g.group.enabled) "off" else "on"}")
        else listOf(g.group.name.ifEmpty { "Unnamed" }, "Keeps ${g.group.stock} of each item, crafts ${g.group.batch} at a time", "Items: ${g.items.size}", "Click to edit") +
            g.items.filter { it.state == StockState.PROBLEM }.take(3).map { "${shown(it.item).name}: ${CraftProblems.title(it.problem)}".take(80) }
    }

    private fun drawItems(graphics: GuiGraphicsExtractor, g: StockView.Group, mouseX: Int, mouseY: Int) {
        graphics.drawString(font, "Keep", x + 1, gridY + 4, GRAY)
        graphics.drawString(font, "Batch", x + W - 80, gridY + 4, GRAY)
        NineSlice.PANEL_INSET.drawStretched(graphics, itemList.x - 1, itemList.y - 1, itemList.w + 2, itemList.h + 2)
        mouseOnList = itemList.contains(mouseX, mouseY)
        val hovered = if (dragged.isEmpty) itemList.rowAt(mouseX, mouseY) else null
        itemList.forEachShown { i, y ->
            val item = rows.getOrNull(i) ?: return@forEachShown
            val shown = shown(item.item)
            val x = itemList.x
            (if (i % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).drawStretched(graphics, x, y, itemList.w, ITEM_H)
            graphics.renderItem(shown.stack, x + 2, y + 2)
            val removeX = x + itemList.w - 14
            Icons.X.draw(graphics, removeX, y + 4, 12)
            graphics.drawString(font, fit(shown.name, removeX - x - 26), x + 22, y + 2, WHITE)
            val (text, color) = when {
                !g.group.enabled -> "Off" to GRAY
                item.state == StockState.PROBLEM -> CraftProblems.title(item.problem) to RED
                item.state == StockState.UNKNOWN -> item.state.text to GRAY
                else -> "${short(item.stored)} / ${short(g.group.stock.toLong())}  ${item.state.text}" to when (item.state) {
                    StockState.STOCKED -> GREEN
                    StockState.CRAFTING -> BLUE
                    else -> GRAY
                }
            }
            graphics.drawString(font, fit(text, removeX - x - 26), x + 22, y + 11, color)
            if (i == hovered) {
                graphics.fill(x, y, x + itemList.w, y + ITEM_H, 0x22FFFFFF)
                tooltip = if (mouseX >= removeX - 2) listOf("Remove from the group")
                else listOf(shown.name, "In storage: ${item.stored}") + if (item.state == StockState.PROBLEM) CraftProblems.lines(item.problem) else emptyList()
            }
        }
        if (rows.isEmpty()) {
            val text = if (g.items.isEmpty()) listOf("Double-click an item on the", "left or drag it in to add it") else listOf("No items with this status")
            val top = itemList.y + (itemList.h - text.size * 11) / 2
            text.forEachIndexed { i, line -> centered(graphics, line, itemList.x, top + i * 11, itemList.w, 11) }
        }
        if (!dragged.isEmpty && inPanel(mouseX, mouseY)) {
            graphics.fill(itemList.x, itemList.y, itemList.x + itemList.w, itemList.y + itemList.h, 0x507A86FF)
        }
        itemList.drawBar(graphics, mouseX, mouseY)
    }

    /** Over everything the terminal draws. */
    fun drawOver(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (loaded && repo.viewSize == 0 && !repo.isLoadingFullSync) {
            val text = when {
                repoHooks.advancedNodesEntries().any { free(it) } -> "No matches"
                grouped.isEmpty() -> "Nothing to craft on this network"
                else -> "Everything is in a group"
            }
            // The terminal keeps its first row for running crafts.
            centered(graphics, text, gridX, gridY + CELL, columns * CELL, (gridRows - 1) * CELL)
        }
        if (!dragged.isEmpty) {
            graphics.nextStratum()
            graphics.renderItem(dragged, mouseX - 8, mouseY - 8)
            return
        }
        widgets.firstOrNull { (widget, _) -> widget.visible && over(widget, mouseX, mouseY) }?.let { tooltip = it.second() }
        if (tooltip.isEmpty()) return
        val lines = tooltip.mapIndexed { i, s -> Component.literal(s).also { if (i > 0) it.withStyle(ChatFormatting.GRAY) } }
        graphics.renderComponentTooltip(font, lines, mouseX, mouseY)
    }

    private fun over(widget: AbstractWidget, mx: Int, my: Int) = mx in widget.x until widget.x + widget.width && my in widget.y until widget.y + widget.height

    // ---- Input --------------------------------------------------------------

    private fun inPanel(mx: Int, my: Int) = mx in x until x + W && my in y until bottom

    /** True when the click was the panel's. [scroll] is the grid's first row. */
    fun clicked(event: MouseButtonEvent, doubleClick: Boolean, scroll: Int): Boolean {
        val mx = event.mouseX.toInt()
        val my = event.mouseY.toInt()
        // The mouse's back button, as in a browser.
        if (event.buttonNum == GLFW.GLFW_MOUSE_BUTTON_4 && page != null && inPanel(mx, my)) {
            click()
            open(null)
            return true
        }
        (screen.focused as? EditBox)?.let { box -> if (widgets.any { it.first === box } && !over(box, mx, my)) screen.setFocused(null) }
        if (gridClicked(event, doubleClick, mx, my, scroll)) return true
        lastClicked = null
        if (pane.clicked(mx, my)) return true
        val row = pane.rowAt(mx, my) ?: return false
        val open = page
        if (open == null) {
            val g = groups[row]
            click()
            if (mx < groupList.x + 17) send(StockAction.TOGGLE, g.group.id) else open(g.group.id)
        } else if (mx >= itemList.x + itemList.w - 16) {
            val item = rows.getOrNull(row) ?: return true
            click()
            send(StockAction.REMOVE, open, items = listOf(shown(item.item).stack))
        }
        return true
    }

    /** A plain left click picks an item up for a group, a double click adds it to the open one. With Alt it is the terminal's to craft,
     *  with Shift to take into the inventory. */
    private fun gridClicked(event: MouseButtonEvent, doubleClick: Boolean, mx: Int, my: Int, scroll: Int): Boolean {
        if (mx !in gridX until gridX + columns * CELL || my !in gridY + CELL until gridY + gridRows * CELL) return false
        // The terminal takes the back and forward buttons for clicks on the item.
        if (event.buttonNum >= GLFW.GLFW_MOUSE_BUTTON_4) return true
        if (event.buttonNum != 0 || hasAltDownCompat() || hasShiftDownCompat() || !screen.menu.carried.isEmpty) return false
        repo.ensureUpdated()
        val entry = repo.getViewEntry((scroll + (my - gridY) / CELL - 1) * columns + (mx - gridX) / CELL) ?: return false
        val stack = stackOf(entry)
        if (stack.isEmpty) return false
        val key = Key(entry.info.itemId, entry.info.componentsPatch)
        val open = page
        // An added item leaves the grid and the next one takes its place, so a third quick
        // click is on another item and must not add that.
        if (doubleClick && open != null && key == lastClicked) {
            lastClicked = null
            send(StockAction.ADD, open, items = listOf(stack))
            click()
            return true
        }
        lastClicked = key
        dragged = stack
        return true
    }

    fun dragged(event: MouseButtonEvent): Boolean = !dragged.isEmpty || pane.dragged(event.mouseY.toInt())

    fun released(event: MouseButtonEvent): Boolean {
        groupList.released()
        itemList.released()
        if (dragged.isEmpty) return false
        val stack = dragged
        dragged = ItemStack.EMPTY
        val mx = event.mouseX.toInt()
        val my = event.mouseY.toInt()
        val to = if (page != null) page.takeIf { inPanel(mx, my) } else groupList.rowAt(mx, my)?.let { groups[it].group.id }
        if (to != null) {
            send(StockAction.ADD, to, items = listOf(stack))
            click()
        }
        return true
    }

    fun scrolled(mx: Double, my: Double, byX: Double, by: Double): Boolean {
        val field = widgets.firstOrNull { it.first is ScrollableCountField && it.first.isMouseOver(mx, my) }?.first
        if (field != null) return field.mouseScrolled(mx, my, byX, by)
        // The terminal scrolls its grid wherever the mouse is.
        return pane.scrolled(mx.toInt(), my.toInt(), by) || inPanel(mx.toInt(), my.toInt())
    }

    fun keyPressed(event: KeyEvent): Boolean {
        val box = (screen.focused as? EditBox)?.takeIf { f -> widgets.any { it.first === f } }
        if (box == null) {
            // Escape in a group goes back to the groups first.
            if (page == null || event.key != GLFW.GLFW_KEY_ESCAPE) return false
            open(null)
            return true
        }
        when (event.key) {
            GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> screen.setFocused(null)
            GLFW.GLFW_KEY_TAB -> return false
            // Kept here even when the field has no use for it, or E would close the screen.
            else -> box.keyPressed(event)
        }
        return true
    }
}
