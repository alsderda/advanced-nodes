package alsderda.advancednodes.client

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
 * The Stock Manager's groups, in Nodeworks' own Inventory Terminal screen. The terminal is the
 * top half, limited to what the network can craft and no group has yet. The groups are below
 * it, where other terminals have the crafting grid and the player's inventory. Drag an item
 * from the grid onto a group to add it. A click on a group opens it in the same place, with
 * its name, numbers and items, and a field that suggests items to add.
 *
 * `StockManagerScreenMixin` drives it.
 */
class StockPanel(private val screen: InventoryTerminalScreen, private val host: StockTerminalHost, private val repo: InventoryRepo) {

    companion object {
        /** Height of what the panel replaces in the terminal's window. */
        const val HEIGHT = 138
        private const val CELL = 18
        private const val GROUPS_Y = 20
        const val GROUP_H = 22
        const val GROUP_ROWS = 5
        private const val NUMBERS_Y = 18
        private const val ADD_Y = 36
        private const val ITEMS_Y = 54
        const val ITEM_H = 20
        const val ITEM_ROWS = 4
        private const val SUGGESTIONS = 4
        private const val SUGGESTION_H = 18

        private const val WHITE = AnScreen.WHITE
        private const val GRAY = AnScreen.LABEL_GRAY
        private const val RED = AnScreen.PROBLEM
        private const val GREEN = 0xFF7BD88F.toInt()
        private const val BLUE = 0xFF8CA6FF.toInt()

        /** Kept for the session, as the terminal keeps its own settings. */
        private var searchGroups = false

        @JvmStatic
        fun isStockManager(menu: InventoryTerminalMenu): Boolean {
            val pos = menu.terminalPos ?: return false
            return !menu.hasCrystalSlot && Minecraft.getInstance().level?.getBlockState(pos)?.block is StockManagerBlock
        }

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
    private var w = 0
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
    /** The highest group id when "+ Group" was pressed: the next one opens when it arrives. */
    private var awaitingNewer: Int? = null
    private var deleteAsked = false
    private var dragged: ItemStack = ItemStack.EMPTY

    private val widgets = ArrayList<Pair<AbstractWidget, () -> List<String>>>()
    private val maxCpus = SyncedNumber()
    private var cpuField: ScrollableCountField? = null
    private var enabledButton: ChoiceButton? = null
    private var addField: EditBox? = null
    private var addText = ""
    private var suggestOpen = false
    private var suggestions: List<ItemStack> = emptyList()
    private var suggested = 0
    private var tooltip: List<String> = emptyList()

    /** The search, for the box the terminal makes anew. */
    val keptSearch: String get() = repo.searchText

    init {
        limit()
    }

    private fun send(action: StockAction, group: Int = 0, name: String = "", number: Int = 0, batch: Int = 0, item: ItemStack = ItemStack.EMPTY) =
        PlatformServices.clientNetworking.sendToServer(StockActionPayload(screen.menu.containerId, action, group, name, number, batch, item))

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
        itemList.rows = group(page)?.items?.size ?: 0
    }

    fun tick() {
        if (suggestOpen) suggest()
        if (!loaded) return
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
        groups = if (query.isEmpty()) view.groups else view.groups.filter { g ->
            StockRules.matches(g.group.name.lowercase(), query.lowercase()) || g.items.any { found(it, query) }
        }
        groupList.rows = groups.size
    }

    private fun found(item: StockView.Item, query: String) = repoHooks.advancedNodesMatches(shown(item.item).entry, query)

    private fun suggest() {
        val query = addText.lowercase().trim()
        suggestions = repoHooks.advancedNodesEntries().filter { free(it) && StockRules.matches(it.info.name.lowercase(), query) }
            .sortedWith(compareBy({ !it.info.name.lowercase().startsWith(query) }, { it.info.name.lowercase() }))
            .take(SUGGESTIONS).map { stackOf(it) }.filter { !it.isEmpty }
        suggested = suggested.coerceIn(0, (suggestions.size - 1).coerceAtLeast(0))
    }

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

    /** The terminal was laid out, with room for the panel from [y] down. */
    fun place(gridX: Int, gridY: Int, y: Int, columns: Int, gridRows: Int) {
        this.gridX = gridX
        this.gridY = gridY
        this.columns = columns
        this.gridRows = gridRows
        this.x = gridX
        this.y = y
        w = columns * CELL + 10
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

    private fun textField(x: Int, y: Int, w: Int, hint: String, value: String, max: Int, onChange: (String) -> Unit) =
        EditBox(font, x, y, w, 14, Component.literal(hint)).also {
            it.setMaxLength(max)
            it.setTextColor(WHITE)
            it.setHint(Component.literal(hint).withStyle(ChatFormatting.DARK_GRAY))
            it.value = value
            it.setResponder(onChange)
        }

    private fun build() {
        cpuField = null
        addField = null
        enabledButton = null
        // Next to the search, in the room the terminal's search box gave up.
        add(ChoiceButton(x + w - 16, gridY - 21, 16, 16, "G", searchGroups, GREEN) {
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
        add(ChoiceButton(x + w - 60, y, 60, 16, "+ Group") {
            if (view.groups.size < StockRules.MAX_GROUPS) {
                awaitingNewer = view.groups.maxOfOrNull { it.group.id } ?: 0
                send(StockAction.NEW)
            }
        }) { listOf(if (view.groups.size < StockRules.MAX_GROUPS) "Add a group" else "There is no room for more groups") }
        groupList.place(x + 1, y + GROUPS_Y, w - 1, GROUP_ROWS)
    }

    private fun buildGroup(id: Int, group: StockView.Group) {
        var name = group.group.name
        var stock = group.group.stock
        var batch = group.group.batch
        fun edit() = send(StockAction.EDIT, id, name, stock, batch)
        add(ChoiceButton(x, y, 16, 16, "<") { open(null) }) { listOf("Back to the groups") }
        add(textField(x + 19, y + 1, w - 19 - 62, "Name", name, StockRules.MAX_NAME) { if (it != name) { name = it; edit() } })
        enabledButton = add(ChoiceButton(x + w - 60, y, 26, 16, if (group.group.enabled) "On" else "Off", group.group.enabled, GREEN) {
            send(StockAction.TOGGLE, id)
        }) { listOf("Click to turn this group ${if (group(id)?.group?.enabled == true) "off" else "on"}") }
        add(ChoiceButton(x + w - 32, y, 32, 16, if (deleteAsked) "Sure?" else "Del", deleteAsked) {
            if (deleteAsked) {
                send(StockAction.DELETE, id)
                open(null)
            } else {
                deleteAsked = true
                rebuild()
            }
        }) { listOf(if (deleteAsked) "Click again to delete this group" else "Delete this group") }
        add(ScrollableCountField(font, x + 28, y + NUMBERS_Y + 1, 48, 14, stock) { if (it != stock) { stock = it; edit() } }.also {
            it.setValueBounds(1, StockRules.MAX_STOCK)
        }) { listOf("Keep this many of each item", "Scroll to change it") }
        add(ScrollableCountField(font, x + w - 48, y + NUMBERS_Y + 1, 48, 14, batch) { if (it != batch) { batch = it; edit() } }.also {
            it.setValueBounds(1, StockRules.MAX_BATCH)
        }) { listOf("Craft this many at a time", "One batch is ordered whenever there are fewer than to keep") }
        addField = add(textField(x, y + ADD_Y + 1, w, "Add an item", addText, 64) {
            addText = it
            suggested = 0
            suggestOpen = true
            suggest()
        })
        itemList.place(x + 1, y + ITEMS_Y, w - 1, ITEM_ROWS)
        itemList.rows = group.items.size
    }

    private fun open(id: Int?) {
        page = id
        deleteAsked = false
        addText = ""
        suggestOpen = false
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
        val mx = if (active) mouseX else -1
        val group = group(page)
        if (group == null) drawGroups(graphics, mx, mouseY) else drawItems(graphics, group, mx, mouseY)
    }

    private fun drawGroups(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        graphics.drawString(font, "Max CPUs", x + 1, y + 4, GRAY)
        NineSlice.PANEL_INSET.draw(graphics, groupList.x - 1, groupList.y - 1, groupList.w + 2, groupList.h + 2)
        val hovered = groupList.rowAt(mouseX, mouseY)
        groupList.forEachShown { i, y -> drawGroupRow(graphics, groups[i], i, y, i == hovered, mouseX) }
        if (loaded && groups.isEmpty()) {
            centered(graphics, if (view.groups.isEmpty()) "Add a group to start" else "No matches", groupList.x, groupList.y, groupList.w, groupList.h)
        }
        groupList.drawBar(graphics, mouseX, mouseY)
    }

    private fun drawGroupRow(graphics: GuiGraphicsExtractor, g: StockView.Group, i: Int, y: Int, hovered: Boolean, mouseX: Int) {
        val x = groupList.x
        (if (i % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).draw(graphics, x, y, groupList.w, GROUP_H)
        NineSlice.SLOT.draw(graphics, x + 3, y + 5, 12, 12)
        if (g.group.enabled) Icons.CHECKMARK.draw(graphics, x + 4, y + 6, 10)
        val query = filteredBy.orEmpty()
        val items = if (query.isEmpty()) g.items else g.items.sortedBy { if (found(it, query)) 0 else 1 }
        val icons = items.take(columns - 5)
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
            g.items.filter { it.state == StockState.PROBLEM }.take(3).map { "${shown(it.item).name}: ${it.problem}".take(80) }
    }

    private fun drawItems(graphics: GuiGraphicsExtractor, g: StockView.Group, mouseX: Int, mouseY: Int) {
        graphics.drawString(font, "Keep", x + 1, y + NUMBERS_Y + 4, GRAY)
        graphics.drawString(font, "Batch", x + w - 78, y + NUMBERS_Y + 4, GRAY)
        NineSlice.PANEL_INSET.draw(graphics, itemList.x - 1, itemList.y - 1, itemList.w + 2, itemList.h + 2)
        val hovered = if (suggestionAt(mouseX, mouseY) == null) itemList.rowAt(mouseX, mouseY) else null
        itemList.forEachShown { i, y ->
            val item = g.items.getOrNull(i) ?: return@forEachShown
            val shown = shown(item.item)
            val x = itemList.x
            (if (i % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).draw(graphics, x, y, itemList.w, ITEM_H)
            graphics.renderItem(shown.stack, x + 2, y + 2)
            val removeX = x + itemList.w - 14
            Icons.X.draw(graphics, removeX, y + 4, 12)
            graphics.drawString(font, fit(shown.name, removeX - x - 26), x + 22, y + 2, WHITE)
            val (text, color) = when {
                !g.group.enabled -> "Off" to GRAY
                item.state == StockState.PROBLEM -> item.problem to RED
                item.state == StockState.UNKNOWN -> item.state.text to GRAY
                else -> "${short(item.stored)} / ${short(g.group.stock.toLong())}  ${item.state.text}" to when (item.state) {
                    StockState.STOCKED -> GREEN
                    StockState.CRAFTING -> BLUE
                    else -> GRAY
                }
            }
            graphics.drawString(font, fit(text, removeX - x - 26), x + 22, y + 11, color)
            if (i == hovered && dragged.isEmpty) {
                graphics.fill(x, y, x + itemList.w, y + ITEM_H, 0x22FFFFFF)
                tooltip = if (mouseX >= removeX - 2) listOf("Remove from the group")
                else listOf(shown.name, "In storage: ${item.stored}") + if (item.state == StockState.PROBLEM) item.problem.chunked(60) else emptyList()
            }
        }
        if (g.items.isEmpty()) centered(graphics, "Drag items here", itemList.x, itemList.y, itemList.w, itemList.h)
        if (!dragged.isEmpty && itemList.contains(mouseX, mouseY)) {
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
        if (addField?.isFocused == true && !suggestOpen && addText.isEmpty()) {
            suggestOpen = true
            suggest()
        }
        if (suggestOpen && page != null) drawSuggestions(graphics, mouseX, mouseY)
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

    private fun drawSuggestions(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val top = y + ADD_Y + 16
        val rows = suggestions.size.coerceAtLeast(1)
        graphics.nextStratum()
        NineSlice.TOOLTIP.draw(graphics, x, top, w, rows * SUGGESTION_H + 2)
        suggestionAt(mouseX, mouseY)?.let { if (it < suggestions.size) suggested = it }
        if (suggestions.isEmpty()) graphics.drawString(font, if (addText.isBlank()) "Nothing left to add" else "No craftable item matches", x + 5, top + 6, GRAY)
        suggestions.forEachIndexed { i, stack ->
            val y = top + 1 + i * SUGGESTION_H
            if (i == suggested) graphics.fill(x + 1, y, x + w - 1, y + SUGGESTION_H, 0x407A86FF)
            graphics.renderItem(stack, x + 3, y + 1)
            graphics.drawString(font, fit(stack.hoverName.string, w - 28), x + 23, y + 5, WHITE)
        }
    }

    // ---- Input --------------------------------------------------------------

    private fun inPanel(mx: Int, my: Int) = mx in x until x + w && my in y until y + HEIGHT

    /** The line of the open suggestions at the mouse. */
    private fun suggestionAt(mx: Int, my: Int): Int? {
        if (!suggestOpen || page == null) return null
        val dy = my - (y + ADD_Y + 17)
        if (mx !in x until x + w || dy < 0) return null
        return (dy / SUGGESTION_H).takeIf { it < suggestions.size.coerceAtLeast(1) }
    }

    private fun addSuggested(index: Int) {
        val stack = suggestions.getOrNull(index) ?: return
        send(StockAction.ADD, page ?: return, item = stack)
        click()
        addField?.value = ""
        suggestOpen = true
        addField?.let { screen.setFocused(it) }
    }

    /** True when the click was the panel's. [scroll] is the grid's first row. */
    fun clicked(event: MouseButtonEvent, scroll: Int): Boolean {
        val mx = event.mouseX.toInt()
        val my = event.mouseY.toInt()
        (screen.focused as? EditBox)?.let { box -> if (widgets.any { it.first === box } && !over(box, mx, my)) screen.setFocused(null) }
        suggestionAt(mx, my)?.let {
            addSuggested(it)
            return true
        }
        if (suggestOpen && addField?.let { over(it, mx, my) } != true) {
            suggestOpen = false
            if (pane.contains(mx, my)) return true
        }
        if (gridClicked(event, mx, my, scroll)) return true
        if (pane.clicked(mx, my)) return true
        val row = pane.rowAt(mx, my) ?: return false
        if (page == null) {
            val g = groups[row]
            click()
            if (mx < groupList.x + 17) send(StockAction.TOGGLE, g.group.id) else open(g.group.id)
        } else if (mx >= itemList.x + itemList.w - 16) {
            val item = group(page)?.items?.getOrNull(row) ?: return true
            click()
            send(StockAction.REMOVE, page!!, item = shown(item.item).stack)
        }
        return true
    }

    /** A plain left click picks an item up for a group. With Alt it is the terminal's to craft,
     *  with Shift to take into the inventory. */
    private fun gridClicked(event: MouseButtonEvent, mx: Int, my: Int, scroll: Int): Boolean {
        if (event.buttonNum != 0 || hasAltDownCompat() || hasShiftDownCompat() || !screen.menu.carried.isEmpty) return false
        if (mx !in gridX until gridX + columns * CELL || my !in gridY + CELL until gridY + gridRows * CELL) return false
        repo.ensureUpdated()
        val entry = repo.getViewEntry((scroll + (my - gridY) / CELL - 1) * columns + (mx - gridX) / CELL) ?: return false
        dragged = stackOf(entry)
        return !dragged.isEmpty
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
        val to = if (page != null) page.takeIf { itemList.contains(mx, my) } else groupList.rowAt(mx, my)?.let { groups[it].group.id }
        if (to != null) {
            send(StockAction.ADD, to, item = stack)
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
        if (suggestOpen && box === addField) when (event.key) {
            GLFW.GLFW_KEY_DOWN -> { suggested = (suggested + 1).coerceAtMost((suggestions.size - 1).coerceAtLeast(0)); return true }
            GLFW.GLFW_KEY_UP -> { suggested = (suggested - 1).coerceAtLeast(0); return true }
            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_TAB -> { addSuggested(suggested); return true }
            GLFW.GLFW_KEY_ESCAPE -> { suggestOpen = false; screen.setFocused(null); return true }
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
