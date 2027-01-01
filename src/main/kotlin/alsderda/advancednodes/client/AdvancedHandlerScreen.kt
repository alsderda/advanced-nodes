package alsderda.advancednodes.client

import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.handler.ParallelMode
import alsderda.advancednodes.interfaces.InterfaceHandler
import alsderda.advancednodes.network.SetDistributedPayload
import alsderda.advancednodes.network.SetParallelModePayload
import alsderda.advancednodes.network.SetTagModePayload
import alsderda.advancednodes.network.ToggleTagPayload
import alsderda.advancednodes.policy.worksInBatches
import alsderda.advancednodes.screen.AdvancedHandlerMenu
import alsderda.advancednodes.screen.AdvancedHandlerOpenData
import alsderda.advancednodes.text
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
import damien.nodeworks.compat.buttonNum
import damien.nodeworks.compat.drawString
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderItem
import damien.nodeworks.network.MultiProcessingHandlerSetChannelPayload
import damien.nodeworks.network.MultiProcessingHandlerTogglePayload
import damien.nodeworks.network.NetworkSettingsRegistry
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.ChannelPickerWidget
import damien.nodeworks.screen.widget.RecipeGridRenderer
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.DyeColor

/**
 * Settings of the Advanced Multi-Processing Handler: Nodeworks' Multi-Processing Handler screen
 * with Tags mode, the three-way Parallel button, the Distributed toggle and Work in Batches.
 *
 * In Recipes mode the list has the Processing Sets on the parent network that this Handler
 * handles or nothing handles yet, to tick. In Tags mode it has the recipe tags to pick one from,
 * and once one is picked the sets carrying it, with a chip naming the tag in place of the search
 * box.
 *
 * An Interface Handler has no output channel. Its screen shows how full it is there instead.
 *
 * What is ticked and set is read from the client's block entity each frame, the sets and tags
 * come with the menu.
 */
class AdvancedHandlerScreen(menu: AdvancedHandlerMenu, inventory: Inventory, title: Component) :
    AnScreen<AdvancedHandlerMenu>(menu, inventory, title, WIDTH, HEIGHT) {

    companion object {
        /** As wide as the title needs. */
        private const val WIDTH = 192
        private const val PAD = 6
        private const val INNER = WIDTH - 2 * PAD

        private const val SEARCH_Y = TITLE_H + 4
        private const val SEARCH_H = 14
        private const val COUNTER_W = 32
        private const val MODE_W = 44
        private const val GAP = 4
        private const val SEARCH_W = INNER - COUNTER_W - GAP - MODE_W - GAP
        private const val MODE_X = PAD + SEARCH_W + GAP

        private const val LIST_Y = SEARCH_Y + SEARCH_H + 4
        private const val LIST_PAD = 2
        /** A row holds the set as the editor shows it, a 3×3 grid and an output column. */
        private const val SET_H = RecipeGridRenderer.HORIZONTAL_H + 6
        private const val SETS = 3
        private const val ROWS_H = SETS * SET_H
        private const val LIST_H = ROWS_H + LIST_PAD * 2
        private const val TAG_H = 18
        private const val TAGS = ROWS_H / TAG_H
        private const val TAG_ICONS = 3
        /** The line between rows, which belongs to neither. */
        private const val SEPARATOR = 2
        private const val CHECK = 12

        /** In beside Parallel, Out beside Distributed and the help button. */
        private const val TOP_ROW_Y = LIST_Y + LIST_H + 4
        private const val BOTTOM_ROW_Y = TOP_ROW_Y + 20
        private const val CONTROL_H = 16
        private const val TOGGLE_W = 48
        private const val CONTROL_X = WIDTH - PAD - HelpButton.SIZE - GAP - TOGGLE_W
        private const val HEIGHT = BOTTOM_ROW_Y + CONTROL_H + PAD

        private const val ORANGE = 0xFFFFAA00.toInt()
        private const val MISSING = 0xFFCC8888.toInt()
        private const val DISABLED = 0x90000000.toInt()
        private const val HOVERED = 0x22FFFFFF
        private const val EMPTY = 0x80000000.toInt()
        private const val NO_NETWORK = 0x888888

        private const val GUIDE_PAGE = "nodeworks:advanced_nodes/advanced_multi_processing_handler.md"
        private const val INTERFACE_GUIDE_PAGE = "nodeworks:advanced_nodes/advanced_interface_handler.md"
    }

    /** One set, with what it is searched and sorted by. */
    private class Row(val entry: AdvancedHandlerOpenData.SetEntry) {
        val name: String = entry.set.name
        private val outputs = entry.set.outputs.map { it.displayName }
        val searchText = (outputs + entry.set.inputs.map { it.displayName } + name).joinToString(" ").lowercase()
        val sortKey = (outputs.firstOrNull() ?: name).lowercase()
        /** Its Processing Set is no longer on the network. */
        val missing = entry.set.inputs.isEmpty() && entry.set.outputs.isEmpty()
    }

    /** Everything the lists depend on. [tag] is empty for none. */
    private data class State(val version: Int, val tagMode: Boolean, val bound: List<String>, val tag: String, val search: String)

    /** What the list shows: all sets, the tags to pick from, or the sets of the picked tag. */
    private enum class View { SETS, TAGS, TAGGED_SETS }

    private var search = ""
    private var state = State(-1, menu.tagMode, emptyList(), "", "")
    private val view get() = if (!state.tagMode) View.SETS else if (state.tag.isEmpty()) View.TAGS else View.TAGGED_SETS

    private var all: List<Row> = emptyList()
    private var sets: List<Row> = emptyList()
    private var tags: List<AdvancedHandlerOpenData.TagEntry> = emptyList()
    private val setList = ScrollPane(SET_H)
    private val tagList = ScrollPane(TAG_H)
    private val list get() = if (view == View.TAGS) tagList else setList
    override val panes get() = listOf(list)

    private lateinit var searchBox: EditBox
    private lateinit var inputs: ChannelPickerWidget
    private var outputs: ChannelPickerWidget? = null
    private lateinit var modeButton: ChoiceButton
    private lateinit var parallelButton: ChoiceButton
    private lateinit var distributedToggle: ToggleButton

    private val handler: AdvancedHandler? get() = AdvancedHandler.of(Minecraft.getInstance().level?.getBlockEntity(menu.devicePos))
    private val isInterface get() = handler?.isInterface == true
    private val parallel get() = handler?.parallelMode ?: ParallelMode.OFF

    override val titleColor: Int get() = handler?.networkId?.let(NetworkSettingsRegistry::getColor) ?: NO_NETWORK

    private fun send(payload: CustomPacketPayload) = PlatformServices.clientNetworking.sendToServer(payload)

    // ---- State ----

    private fun refresh() {
        val handler = handler
        val now = State(
            menu.version, handler?.tagMode ?: menu.tagMode, handler?.savedSetNames() ?: menu.bound, handler?.boundTag ?: menu.boundTag, search,
        )
        if (now != state) {
            if (now.version != state.version) all = menu.sets.map(::Row)
            if (now.tagMode != state.tagMode || now.tag != state.tag) {
                setList.first = 0
                tagList.first = 0
            }
            state = now
            list()
        }
        // The chip stands where the search box was once a tag is picked.
        searchBox.visible = view != View.TAGGED_SETS
        if (!searchBox.visible && focused === searchBox) setFocused(null)
        modeButton.text = tr(if (state.tagMode) "handler.tags" else "handler.recipes")
        parallelButton.text = tr("parallel.${parallel.key}.short")
        if (handler == null) return
        distributedToggle.on = handler.distributed
        distributedToggle.active = handler.entity.worksInBatches
        if (!inputs.expanded && inputs.currentColor != handler.entity.inputChannel) inputs.setColor(handler.entity.inputChannel)
        outputs?.let { if (!it.expanded && it.currentColor != handler.entity.outputChannel) it.setColor(handler.entity.outputChannel) }
    }

    private fun list() {
        val query = search.trim().lowercase()
        val byName = compareBy<Row>({ it.sortKey }, { it.name })
        if (view == View.TAGGED_SETS) {
            // Only those the tag runs here.
            sets = all.filter { it.entry.recipeTag == state.tag && it.entry.claimedBy.isEmpty() }.sortedWith(byName)
        } else {
            val bound = state.bound.toHashSet()
            sets = all.filter {
                // A missing set is only there to be unticked. One that something else handles is left
                // out: with hundreds of recipes those would bury the ones still to assign.
                (if (it.missing) it.name in bound else it.name in bound || it.entry.claimedBy.isEmpty()) && query in it.searchText
            }.sortedWith(compareBy<Row> { it.name !in bound }.then(byName))
        }
        tags = menu.tags.filter { it.setCount > 0 && it.claimedBy.isEmpty() && query in it.tag }.sortedBy { it.tag }
        setList.rows = sets.size
        tagList.rows = tags.size
    }

    // ---- Layout ----

    override fun build() {
        searchBox = textField(PAD, SEARCH_Y, SEARCH_W, tr("search"), search) { search = it }
        modeButton = add(ChoiceButton(leftPos + MODE_X, topPos + SEARCH_Y, MODE_W, SEARCH_H, "") {
            send(SetTagModePayload(menu.devicePos, !state.tagMode))
        }) { trLines(if (state.tagMode) "handler.tags.tip" else "handler.recipes.tip") }

        // Both swatches line up after the wider of the two labels.
        val pickerX = PAD + maxOf(font.width(tr("handler.in")), font.width(tr("handler.out"))) + GAP
        inputs = channelPicker(pickerX, TOP_ROW_Y, handler?.entity?.inputChannel ?: DyeColor.BLUE, "handler.in.tip", output = false)
        outputs = if (isInterface) null else channelPicker(pickerX, BOTTOM_ROW_Y, handler?.entity?.outputChannel ?: DyeColor.RED, "handler.out.tip", output = true)

        parallelButton = add(ChoiceButton(leftPos + CONTROL_X, topPos + TOP_ROW_Y, WIDTH - PAD - CONTROL_X, CONTROL_H, "") { cycleParallel(back = false) }) {
            val mode = parallel
            listOf(
                tr("parallel.current", text("parallel.${mode.key}")),
                tr(if (isInterface && mode == ParallelMode.PER_INPUT_CARD) "interface.per_input_card.tip" else "parallel.${mode.key}.tip"),
                tr("parallel.click", text("parallel.${mode.next(canBeOff = !isInterface).key}")),
            )
        }
        distributedToggle = add(ToggleButton(leftPos + CONTROL_X, topPos + BOTTOM_ROW_Y, tr("handler.distributed"), handler?.distributed != false) {
            send(SetDistributedPayload(menu.devicePos, it))
        }) { trLines(when {
            !distributedToggle.active -> "handler.distributed.no_batches.tip"
            distributedToggle.on -> "handler.distributed.on.tip"
            else -> "handler.distributed.off.tip"
        }) }
        add(BatchesToggle(leftPos, topPos, menu.containerId, menu.devicePos))
        add(HelpButton(leftPos + WIDTH - PAD - HelpButton.SIZE, topPos + BOTTOM_ROW_Y + (CONTROL_H - HelpButton.SIZE) / 2, text("handler.guide")) {
            PlatformServices.guidebook.open(if (isInterface) INTERFACE_GUIDE_PAGE else GUIDE_PAGE)
        }) { trLines("handler.guide") }

        val x = leftPos + PAD + LIST_PAD
        val y = topPos + LIST_Y + LIST_PAD
        setList.place(x, y, INNER - 2 * LIST_PAD, SETS)
        tagList.place(x, y, INNER - 2 * LIST_PAD, TAGS, ROWS_H)
        refresh()
    }

    private fun channelPicker(x: Int, y: Int, color: DyeColor, tip: String, output: Boolean) = add(ChannelPickerWidget(
        x = leftPos + x, y = topPos + y, initialColor = color,
        tooltipFormatter = { tr(tip, Component.translatable("color.minecraft.${it.serializedName}")) },
        onChange = { if (it != null) send(MultiProcessingHandlerSetChannelPayload(menu.devicePos, output, it.id)) },
    ))

    private fun cycleParallel(back: Boolean) = send(SetParallelModePayload(menu.devicePos, parallel.next(back, canBeOff = !isInterface).id))

    // ---- Drawing ----

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        refresh()
        // Tags mode holds one tag, a count of it would say nothing.
        if (view == View.SETS) {
            val count = "${state.bound.size}/${menu.maxSets}"
            label(graphics, count, WIDTH - PAD - font.width(count), SEARCH_Y + 4, if (state.bound.size >= menu.maxSets) ORANGE else WHITE)
        }
        if (view == View.TAGGED_SETS) drawChip(graphics, mouseX, mouseY)
        drawList(graphics, mouseX, mouseY)

        label(graphics, tr("handler.in"), PAD, TOP_ROW_Y + 5)
        if (isInterface) drawContents(graphics, mouseX, mouseY) else label(graphics, tr("handler.out"), PAD, BOTTOM_ROW_Y + 5)
        for ((name, y) in listOf(tr("parallel") to TOP_ROW_Y, tr("handler.distributed") to BOTTOM_ROW_Y)) {
            label(graphics, name, CONTROL_X - GAP - font.width(name), y + 5)
        }
    }

    /** How full the handler is. Orange with fluids in it, which are lost with the block. */
    private fun drawContents(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val slots = menu.usedSlots.get()
        val tanks = menu.usedTanks.get()
        val text = tr("interface.contents", slots + tanks)
        label(graphics, text, PAD, BOTTOM_ROW_Y + 5, if (tanks > 0) ORANGE else WHITE)
        if (mouseX - leftPos in PAD until PAD + font.width(text) && mouseY - topPos in BOTTOM_ROW_Y until BOTTOM_ROW_Y + CONTROL_H) {
            tooltip(trLines("interface.contents.tip", slots, InterfaceHandler.ITEM_SLOTS, tanks, InterfaceHandler.TANKS))
        }
    }

    private fun overChip(mx: Int, my: Int) = view == View.TAGGED_SETS &&
        mx - leftPos in PAD until PAD + SEARCH_W && my - topPos in SEARCH_Y until SEARCH_Y + SEARCH_H

    /** Names the picked tag. */
    private fun drawChip(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val x = leftPos + PAD
        val y = topPos + SEARCH_Y
        val hovered = overChip(mouseX, mouseY)
        (if (hovered) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, x, y, SEARCH_W, SEARCH_H)
        val removeX = x + SEARCH_W - 11
        Icons.X.draw(graphics, removeX, y + 3, 8)
        val label = tr("handler.tag")
        graphics.drawString(font, label, x + 4, y + 4, LABEL_GRAY)
        val nameX = x + 4 + font.width("$label ")
        graphics.drawString(font, fit(state.tag, removeX - 2 - nameX), nameX, y + 4, WHITE)
        if (hovered) tooltip(trLines("handler.tag.tip", state.tag))
    }

    private fun drawList(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        NineSlice.PANEL_INSET.draw(graphics, leftPos + PAD, topPos + LIST_Y, INNER, LIST_H)
        val list = list
        for (i in 0 until list.visible) {
            val y = list.y + i * list.rowH
            (if (i % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).draw(graphics, list.x, y, list.w, list.rowH)
            if (i < list.visible - 1) NineSlice.SEPARATOR.draw(graphics, list.x, y + list.rowH - 2, list.w, 3)
        }
        val hovered = list.rowAt(mouseX, mouseY)
        list.forEachShown { i, y ->
            when (view) {
                View.SETS -> drawSet(graphics, sets[i], y, i == hovered)
                View.TAGS -> drawTag(graphics, tags[i], y, i == hovered)
                View.TAGGED_SETS -> drawTaggedSet(graphics, sets[i], y, i == hovered)
            }
        }
        if (list.rows == 0) drawNote(graphics, trLines(when {
            view == View.TAGGED_SETS -> if (all.any { it.entry.recipeTag == state.tag }) "all_handled" else "handler.no_tagged_sets"
            search.isNotBlank() -> "no_matches"
            view == View.TAGS -> if (menu.tags.any { it.setCount > 0 }) "all_handled" else "handler.no_tags"
            else -> if (all.any { !it.missing }) "all_handled" else "handler.no_sets"
        }))
        list.drawBar(graphics, mouseX, mouseY)
    }

    private fun drawNote(graphics: GuiGraphicsExtractor, note: List<String>) {
        graphics.fill(list.x, list.y, list.x + list.w + 1, list.y + ROWS_H, EMPTY)
        note.forEachIndexed { i, line ->
            graphics.drawString(font, line, list.x + (list.w - font.width(line)) / 2, list.y + (ROWS_H - note.size * 11) / 2 + 1 + i * 11, WHITE)
        }
    }

    /** Greys a row out when it is [blocked], or lights it up, and shows [tip] when the mouse is on it. */
    private fun finishRow(graphics: GuiGraphicsExtractor, y: Int, blocked: Boolean, hovered: Boolean, tip: () -> List<String>) {
        if (blocked || hovered) graphics.fill(list.x, y, list.x + list.w, y + list.rowH - SEPARATOR, if (blocked) DISABLED else HOVERED)
        if (hovered) tooltip(tip())
    }

    /** Why [row] can't be ticked, null when it can or is. */
    private fun blockedBy(row: Row): String? = when {
        row.entry.claimedBy.isNotEmpty() -> tr("handler.handled_by", row.entry.claimedBy)
        row.name !in state.bound && state.bound.size >= menu.maxSets -> tr("handler.limit", menu.maxSets)
        else -> null
    }

    private fun drawSet(graphics: GuiGraphicsExtractor, row: Row, y: Int, hovered: Boolean) {
        val ticked = row.name in state.bound
        drawRecipe(graphics, row, y, ticked)
        val reason = blockedBy(row)
        finishRow(graphics, y, reason != null, hovered) {
            reason?.let { listOf(it) } ?: trLines(if (row.missing) "handler.missing.tip" else if (ticked) "handler.untick.tip" else "handler.tick.tip")
        }
    }

    /** Not to be clicked, the tag decides which sets belong. */
    private fun drawTaggedSet(graphics: GuiGraphicsExtractor, row: Row, y: Int, hovered: Boolean) {
        drawRecipe(graphics, row, y, ticked = true)
        finishRow(graphics, y, false, hovered) { trLines("handler.by_tag.tip", state.tag) }
    }

    private fun drawRecipe(graphics: GuiGraphicsExtractor, row: Row, y: Int, ticked: Boolean) {
        val h = SET_H - SEPARATOR
        val checkX = list.x + 3
        val checkY = y + (h - CHECK) / 2
        NineSlice.SLOT.draw(graphics, checkX, checkY, CHECK, CHECK)
        if (ticked) Icons.CHECKMARK.draw(graphics, checkX + 1, checkY + 1, CHECK - 2)
        val x = checkX + CHECK + 4
        if (row.missing) graphics.drawString(font, tr("handler.missing"), x + 2, y + (h - font.lineHeight) / 2 + 1, MISSING)
        else RecipeGridRenderer.drawHorizontal(graphics, font, x, y, RecipeGridRenderer.HORIZONTAL_W, h, row.entry.set)
    }

    private fun drawTag(graphics: GuiGraphicsExtractor, tag: AdvancedHandlerOpenData.TagEntry, y: Int, hovered: Boolean) {
        val count = tag.setCount.toString()
        val countX = list.x + list.w - 3 - font.width(count)
        graphics.drawString(font, count, countX, y + 5, LABEL_GRAY)
        val icons = tag.icons.take(TAG_ICONS)
        val iconsX = countX - 2 - icons.size * 16
        icons.forEachIndexed { i, icon -> IngredientIcons.draw(graphics, icon, iconsX + i * 16, y) }
        val nameX = list.x + 5
        graphics.drawString(font, fit(tag.tag, iconsX - 4 - nameX), nameX, y + 5, WHITE)
        finishRow(graphics, y, false, hovered) { trLines("handler.pick_tag.tip", tag.tag, tag.setCount) }
    }

    // ---- Input ----

    override fun panelClicked(event: MouseButtonEvent): Boolean {
        val mx = event.mouseX.toInt()
        val my = event.mouseY.toInt()
        if (event.buttonNum == 1) {
            if (searchBox.isMouseOver(event.mouseX, event.mouseY)) {
                searchBox.value = ""
                return true
            }
            if (parallelButton.isMouseOver(event.mouseX, event.mouseY)) {
                click()
                cycleParallel(back = true)
                return true
            }
        }
        if (overChip(mx, my)) {
            click()
            send(ToggleTagPayload(menu.devicePos, state.tag, false))
            return true
        }
        val i = list.rowAt(mx, my) ?: return false
        when (view) {
            View.SETS -> {
                val row = sets[i]
                if (blockedBy(row) != null) return true
                send(MultiProcessingHandlerTogglePayload(menu.devicePos, row.name, row.name !in state.bound))
            }
            View.TAGS -> send(ToggleTagPayload(menu.devicePos, tags[i].tag, true))
            View.TAGGED_SETS -> return true
        }
        click()
        return true
    }
}
