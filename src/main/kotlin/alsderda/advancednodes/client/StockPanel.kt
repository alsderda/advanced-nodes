package alsderda.advancednodes.client

import alsderda.advancednodes.config.AnClientConfig
import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.network.StockActionPayload
import alsderda.advancednodes.network.StockViewPayload
import alsderda.advancednodes.stock.StockAction
import alsderda.advancednodes.stock.StockManagerBlock
import alsderda.advancednodes.stock.StockView
import alsderda.advancednodes.text
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
import damien.nodeworks.compat.buttonNum
import damien.nodeworks.compat.drawString
import damien.nodeworks.compat.hasAltDownCompat
import damien.nodeworks.compat.hasShiftDownCompat
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderComponentTooltip
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.platform.CraftWarning
import damien.nodeworks.platform.ItemInfo
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.resource.FluidResourceType
import damien.nodeworks.resource.Resource
import damien.nodeworks.screen.InventoryRepo
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.screen.InventoryTerminalScreen
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.ChannelPickerWidget
import damien.nodeworks.screen.widget.ScrollableCountField
import damien.nodeworks.screen.widget.SlicedButton
import damien.nodeworks.script.RecipeIngredient
import java.util.function.Predicate
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.renderer.Rect2i
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import org.lwjgl.glfw.GLFW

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
 * the list of groups ([StockGroupList]), or the group that was clicked ([StockGroupPage]).
 * Items and fluids are dragged from the grid onto a group in the list or into the open one.
 *
 * `StockManagerScreenMixin` drives it.
 */
class StockPanel(private val screen: InventoryTerminalScreen, private val host: StockTerminalHost, internal val repo: InventoryRepo) {

    companion object {
        /** How much wider the panel makes the terminal's window. */
        const val WIDTH = 188
        /** Rows the grid gets on top of the layout's own, in place of the crafting grid and inventory. */
        const val MORE_ROWS = 7
        internal const val W = WIDTH - 8
        private const val CELL = 18
        private const val NOTE_H = 11

        internal const val WHITE = AnScreen.WHITE
        internal const val GRAY = AnScreen.LABEL_GRAY
        internal const val RED = AnScreen.PROBLEM
        internal const val GREEN = 0xFF7BD88F.toInt()
        internal const val BLUE = 0xFF8CA6FF.toInt()
        internal const val HOVERED = 0x22FFFFFF
        /** Where a dragged item would go. */
        internal const val DROP = 0x507A86FF

        private var searchGroups by AnClientConfig::stockSearchGroups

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

        internal fun short(n: Long): String = when {
            n >= 1_000_000_000_000 -> "${n / 1_000_000_000_000}T"
            n >= 1_000_000_000 -> "${n / 1_000_000_000}B"
            n >= 1_000_000 -> "${n / 1_000_000}M"
            n >= 10_000 -> "${n / 1_000}K"
            else -> n.toString()
        }
    }

    /** An item and its data or a fluid, the way both the terminal and the groups can be asked for it. */
    private data class Key(val id: String, val components: DataComponentPatch, val fluid: Boolean) {
        constructor(entry: InventoryRepo.RepoEntry) : this(entry.info.itemId, entry.info.componentsPatch, entry.isFluid)
    }
    internal class Shown(val icon: RecipeIngredient, val name: String, val entry: InventoryRepo.RepoEntry)

    internal val font = Minecraft.getInstance().font
    private val repoHooks = repo as StockRepo

    internal var view = StockView(emptyList(), 1, 0, 0)
        private set
    /** The server sent the groups. */
    internal var loaded = false
        private set
    private var grouped: Set<Key> = emptySet()
    private val shownItems = HashMap<CraftTarget, Shown>()

    // Where it is on the screen.
    internal var x = 0
        private set
    internal var y = 0
        private set
    internal var bottom = 0
        private set
    private var gridX = 0
    internal var gridY = 0
        private set
    private var columns = 9
    private var gridRows = 5

    private val list = StockGroupList(this)
    /** The group that is open. */
    private var opened: StockGroupPage? = null
    private val page: StockPage get() = opened ?: list

    private var dragged: CraftTarget? = null
    internal val dragging: Boolean get() = dragged != null
    /** The item in the grid that was clicked last. */
    private var lastClicked: Key? = null

    private val widgets = ArrayList<Pair<AbstractWidget, () -> List<String>>>()
    /** Shown at the mouse, set by whatever row is under it. */
    internal var tooltip: List<String> = emptyList()

    /** The search, for the box the terminal makes anew. */
    val keptSearch: String get() = repo.searchText
    /** The search as far as it is for the groups too. */
    internal val groupSearch: String get() = if (searchGroups) repo.searchText.trim() else ""

    init {
        limit()
    }

    internal fun send(action: StockAction, group: Int = 0, name: String = "", number: Int = 0, items: List<CraftTarget> = emptyList()) =
        PlatformServices.clientNetworking.sendToServer(StockActionPayload(screen.menu.containerId, action, group, name, number, items))

    internal fun group(id: Int): StockView.Group? = view.groups.firstOrNull { it.group.id == id }

    // ---- The terminal's item list ----

    /** Free to put in a group. The terminal also calls items craftable that nothing would make. */
    private fun free(entry: InventoryRepo.RepoEntry): Boolean =
        entry.info.isCraftable && entry.info.craftWarning == CraftWarning.NONE &&
            Key(entry) !in grouped

    private fun limit() {
        repo.filterMode = InventoryRepo.FilterMode.RECIPES
        repoHooks.advancedNodesOnly { free(it) }
    }

    private fun targetOf(entry: InventoryRepo.RepoEntry): CraftTarget? {
        if (entry.isFluid) return CraftTarget(Resource(FluidResourceType, entry.info.itemId))
        val item = Identifier.tryParse(entry.info.itemId)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) } ?: return null
        return CraftTarget.of(ItemStack(item).also { it.applyComponents(entry.info.componentsPatch) })
    }

    internal fun shown(item: CraftTarget): Shown = shownItems.getOrPut(item) {
        val stack = item.stack()
        val name = item.name().string
        val info = ItemInfo(item.resource?.id ?: item.id, name, 0, stack.maxStackSize, false, true, stack.componentsPatch)
        Shown(item.ingredient(), name, InventoryRepo.RepoEntry(-1, info, kind = if (item.resource != null) 1 else 0))
    }

    internal fun found(item: StockView.Item, query: String) = repoHooks.advancedNodesMatches(shown(item.item).entry, query)

    /** What the grid lists for the search. */
    internal fun foundInGrid(): List<CraftTarget> {
        repo.ensureUpdated()
        return repo.view.mapNotNull { targetOf(it) }
    }

    // ---- News from the server ----

    private fun receive(to: StockView) {
        view = to
        loaded = true
        val now = to.groups.flatMapTo(HashSet()) { g -> g.items.map { Key(shown(it.item).entry) } }
        if (now != grouped) {
            grouped = now
            limit()
        }
        if (opened?.let { group(it.id) == null } == true) open(null)
        list.update()
        opened?.update()
    }

    fun tick() {
        if (!loaded) return
        channel.tick(view.channel.toNbtInt())
        showChannel()
        list.tick()
        opened?.tick()
    }

    // ---- Channel ----

    /** As a [ChannelFilter.toNbtInt]. */
    private val channel = SyncedNumber()
    private var channelPicker: ChannelPickerWidget? = null
    /** Its colors hang over the grid, and get the mouse and keys first. */
    val pickingChannel: Boolean get() = channelPicker?.expanded == true

    /** The Stock Manager's own channel, in place of the one a terminal shows. */
    fun channelPicker(x: Int, y: Int): ChannelPickerWidget =
        ChannelPickerWidget(x, y, DyeColor.WHITE, canBeNone = true, initialIsNone = true, tooltipPrefix = tr("stock.channel")) { picked ->
            val to = (picked?.let { ChannelFilter.Color(it) } ?: ChannelFilter.All).toNbtInt()
            if (channel.edit(to)) send(StockAction.CHANNEL, number = to)
        }.also {
            channelPicker = it
            showChannel()
        }

    private fun showChannel() {
        val picker = channelPicker ?: return
        when (val now = ChannelFilter.fromNbtInt(channel.value ?: return)) {
            ChannelFilter.All -> picker.setNone()
            is ChannelFilter.Color -> picker.setColor(now.color)
        }
    }

    // ---- Layout ----

    /** Of the terminal's own buttons, keep the layout, sorting, auto-focus and JEI sync, and
     *  the place of the channel. The grid only has craftable items, so there is no filter or kind to choose. */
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

    internal fun rebuild() {
        val focused = screen.focused
        for ((widget, _) in widgets) {
            if (widget === focused) screen.setFocused(null)
            host.advancedNodesRemove(widget)
        }
        widgets.clear()
        build()
    }

    internal fun <T : AbstractWidget> add(widget: T, tip: () -> List<String> = { emptyList() }): T {
        host.advancedNodesAdd(widget)
        widgets += widget to tip
        return widget
    }

    private fun build() {
        // Next to the search, in the room the terminal's search box gave up.
        add(ChoiceButton(gridX + columns * CELL + 10 - 16, gridY - 21, 16, 16, tr("stock.search_groups"), searchGroups, GREEN) {
            searchGroups = !searchGroups
            rebuild()
        }) { trLines(if (searchGroups) "stock.search_groups.on.tip" else "stock.search_groups.off.tip") }
        page.build()
    }

    internal fun open(id: Int?) {
        opened = id?.let { StockGroupPage(this, it) }
        rebuild()
    }

    /** Where there are buttons at the right of the window, for JEI to keep its items away from just those. */
    fun sideAreas(): List<Rect2i> = widgets.map { it.first }.filter { it.x == sideX }.map { Rect2i(it.x, it.y, it.width, it.height) }
    internal val sideX get() = x + W + 8 + 4

    // ---- Drawing ----

    private fun centered(graphics: GuiGraphicsExtractor, text: String, x: Int, y: Int, w: Int, h: Int) =
        font.fit(text, w - 4).let { graphics.drawString(font, it, x + (w - font.width(it)) / 2, y + h / 2 - 4, GRAY) }

    /** [lines] in the middle of an empty [pane]. */
    internal fun note(graphics: GuiGraphicsExtractor, pane: ScrollPane, lines: List<String>) {
        val top = pane.y + (pane.h - lines.size * NOTE_H) / 2
        lines.forEachIndexed { i, line -> centered(graphics, line, pane.x, top + i * NOTE_H, pane.w, NOTE_H) }
    }

    /** Behind the widgets. [active] is false while the terminal's craft dialogue is open. */
    fun draw(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, active: Boolean) {
        tooltip = emptyList()
        // Every element is compared with all before it in its stratum, and the terminal drew hundreds.
        graphics.nextStratum()
        page.draw(graphics, if (active) mouseX else -1, mouseY)
    }

    /** Over everything the terminal draws. */
    fun drawOver(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (pickingChannel) return
        if (loaded && repo.viewSize == 0 && !repo.isLoadingFullSync) {
            val text = tr(when {
                repoHooks.advancedNodesEntries().any { free(it) } -> "no_matches"
                grouped.isEmpty() -> "stock.nothing_to_craft"
                else -> "stock.all_grouped"
            })
            // The terminal keeps its first row for running crafts.
            centered(graphics, text, gridX, gridY + CELL, columns * CELL, (gridRows - 1) * CELL)
        }
        dragged?.let {
            graphics.nextStratum()
            IngredientIcons.draw(graphics, shown(it).icon, mouseX - 8, mouseY - 8)
            return
        }
        widgets.firstOrNull { (widget, _) -> widget.visible && over(widget, mouseX, mouseY) }?.let { tooltip = it.second() }
        if (tooltip.isEmpty()) return
        val lines = tooltip.mapIndexed { i, s -> Component.literal(s).also { if (i > 0) it.withStyle(ChatFormatting.GRAY) } }
        graphics.renderComponentTooltip(font, lines, mouseX, mouseY)
    }

    private fun over(widget: AbstractWidget, mx: Int, my: Int) = mx in widget.x until widget.x + widget.width && my in widget.y until widget.y + widget.height

    // ---- Input ----

    internal fun contains(mx: Int, my: Int) = mx in x until x + W && my in y until bottom

    /** True when the click was the panel's. [scroll] is the grid's first row. */
    fun clicked(event: MouseButtonEvent, doubleClick: Boolean, scroll: Int): Boolean {
        val mx = event.mouseX.toInt()
        val my = event.mouseY.toInt()
        // The mouse's back button, as in a browser.
        if (event.buttonNum == GLFW.GLFW_MOUSE_BUTTON_4 && opened != null && contains(mx, my)) {
            click()
            open(null)
            return true
        }
        (screen.focused as? EditBox)?.let { box -> if (widgets.any { it.first === box } && !over(box, mx, my)) screen.setFocused(null) }
        if (gridClicked(event, doubleClick, mx, my, scroll)) return true
        lastClicked = null
        if (page.pane.clicked(mx, my)) return true
        page.clickedRow(page.pane.rowAt(mx, my) ?: return false, mx)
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
        val target = targetOf(entry) ?: return false
        val key = Key(entry)
        val open = opened
        // An added item leaves the grid and the next one takes its place, so a third quick
        // click is on another item and must not add that.
        if (doubleClick && open != null && key == lastClicked) {
            lastClicked = null
            send(StockAction.ADD, open.id, items = listOf(target))
            click()
            return true
        }
        lastClicked = key
        dragged = target
        return true
    }

    fun dragged(event: MouseButtonEvent): Boolean = dragging || page.pane.dragged(event.mouseY.toInt())

    fun released(event: MouseButtonEvent): Boolean {
        list.pane.released()
        page.pane.released()
        val target = dragged ?: return false
        dragged = null
        page.dropTarget(event.mouseX.toInt(), event.mouseY.toInt())?.let {
            send(StockAction.ADD, it, items = listOf(target))
            click()
        }
        return true
    }

    fun scrolled(mx: Double, my: Double, byX: Double, by: Double): Boolean {
        val field = widgets.firstOrNull { it.first is ScrollableCountField && it.first.isMouseOver(mx, my) }?.first
        if (field != null) return field.mouseScrolled(mx, my, byX, by)
        // The terminal scrolls its grid wherever the mouse is.
        return page.pane.scrolled(mx.toInt(), my.toInt(), by) || contains(mx.toInt(), my.toInt())
    }

    fun keyPressed(event: KeyEvent): Boolean {
        val box = (screen.focused as? EditBox)?.takeIf { f -> widgets.any { it.first === f } }
        if (box == null) {
            // Escape in a group goes back to the groups first.
            if (opened == null || event.key != GLFW.GLFW_KEY_ESCAPE) return false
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

/** What the panel shows, the list of groups or one of them. */
internal abstract class StockPage(protected val panel: StockPanel) {
    abstract val pane: ScrollPane

    /** Add the widgets, called whenever the screen is laid out. */
    abstract fun build()

    /** [StockPanel.view] changed. */
    abstract fun update()
    abstract fun tick()
    abstract fun draw(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int)
    abstract fun clickedRow(row: Int, mouseX: Int)

    /** The group an item let go of there goes to. */
    abstract fun dropTarget(mouseX: Int, mouseY: Int): Int?

    /** [pane] in an inset from [top] to [end]. */
    protected fun place(pane: ScrollPane, top: Int, end: Int) =
        (end - top - 2).let { pane.place(panel.x + 1, top + 1, StockPanel.W - 1, it / pane.rowH, it) }

    protected fun drawInset(graphics: GuiGraphicsExtractor) =
        NineSlice.PANEL_INSET.drawStretched(graphics, pane.x - 1, pane.y - 1, pane.w + 2, pane.h + 2)

    protected fun drawRow(graphics: GuiGraphicsExtractor, i: Int, y: Int) =
        (if (i % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).drawStretched(graphics, pane.x, y, pane.w, pane.rowH)
}
