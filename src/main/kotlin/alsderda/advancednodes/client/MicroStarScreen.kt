package alsderda.advancednodes.client

import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.network.ListInStarPayload
import alsderda.advancednodes.network.SetStarPayload
import alsderda.advancednodes.star.MicroStarMenu
import alsderda.advancednodes.star.StarEntry
import alsderda.advancednodes.star.StarLimit
import alsderda.advancednodes.star.StarRules
import alsderda.advancednodes.star.StarSettings
import alsderda.advancednodes.star.StarView
import alsderda.advancednodes.text
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
import damien.nodeworks.compat.buttonNum
import damien.nodeworks.compat.drawString
import damien.nodeworks.compat.hasShiftDownCompat
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderItem
import damien.nodeworks.platform.FluidStacks
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.ShortCount
import damien.nodeworks.screen.widget.ChannelPickerWidget
import damien.nodeworks.screen.widget.ScrollableCountField
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.renderer.Rect2i
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.transfer.fluid.FluidResource
import net.neoforged.neoforge.transfer.item.ItemResource
import org.lwjgl.glfw.GLFW
import java.text.NumberFormat

/** What a Micro Star Storage holds and costs, the slot for Nether Stars, and beside it a list of all its slots, where a
 *  player says what they are for. The settings are buttons at the right edge. */
class MicroStarScreen(menu: MicroStarMenu, inventory: Inventory, title: Component) :
    AnScreen<MicroStarMenu>(menu, inventory, title, WIDTH, HEIGHT) {

    companion object {
        private const val INFO_W = 176
        private const val INFO_H = 133
        private const val PAD = 4
        private const val GAP = 2
        private const val INVENTORY_PANEL_Y = INFO_H + GAP
        private const val HEIGHT = INVENTORY_PANEL_Y + 94

        // The info panel. The first two lines end where the star slot starts.
        private const val PANEL_Y = 23
        private const val PANEL_H = 85
        private const val LABEL_X = 10
        private const val VALUE_END = INFO_W - 10
        private const val SHORT_END = MicroStarMenu.STAR_X - 6
        private const val SLOTS_Y = 32
        private const val LARGEST_Y = 48
        private const val COST_Y = 65
        private const val ENERGY_Y = 77
        private const val BAR_Y = 88
        private const val BAR_H = 5
        private const val STATUS_Y = 97
        private const val PRIORITY_Y = 112
        private const val STEP = 14
        private const val FIELD_W = 30

        // The list.
        private const val LIST_X = INFO_W + GAP
        private const val LIST_W = 196
        private const val WIDTH = LIST_X + LIST_W
        private const val ROW_H = 18
        private const val ROWS = 11
        private const val ROWS_PAD = 2
        private const val NUMBER_END = 20
        private const val ICON_X = 23
        private const val NAME_X = 43
        private const val REMOVE = 11
        private const val SORT_W = 58
        private const val ADD_X = WIDTH - PAD - SORT_W - 2 - STEP

        // What can be added, below the search field.
        private const val FOUND_Y = PANEL_Y + 18
        private const val FOUND_ROWS = 10

        /** Ticks to wait for the server to have the last change, until then it still sends older settings. */
        private const val ECHO_TICKS = 40

        private const val GOOD = 0xFF80FF80.toInt()
        private const val WARNING = 0xFFFFD060.toInt()
        private const val DIM = 0xFF777777.toInt()
        private const val BAR_BACK = 0xFF101010.toInt()
        private const val BAR_FULL = 0xFFE0A020.toInt()
        private const val SHADE = 0xA01A1A1A.toInt()
        private const val HOVER = 0x30FFFFFF

        /** Whether the list starts with what there is the most of, and not with the first slot. Kept while the game runs. */
        private var byAmount = false
    }

    private val config get() = AnServerConfig.microStar
    private val star = ItemStack(config.slotItem)
    private val view: StarView get() = menu.view
    private var settings = menu.settings
    private var wait = 0

    private val list = ScrollPane(ROW_H)
    private val picker = StarPicker(menu, ROW_H)
    override val panes get() = listOf(if (picker.isOpen) picker.list else list)
    /** The slots as they are listed, by their index. Only the screen sorts them. */
    private var rows = emptyList<Int>()

    /** [key] of the texts, or what it is for fluids. */
    private fun kind(key: String) = if (settings.fluids) "$key.fluids" else key

    private var kindButton: SideButton? = null
    private var limitButton: SideButton? = null
    private var addButton: ChoiceButton? = null
    private var searchField: EditBox? = null
    /** The click that opens the search gives the focus to its button after that, so the field gets it a tick later. */
    private var startsSearch = false

    /** Whether a slot is left for something new. */
    private val hasRoom get() = view.used < StarRules.room(view.stars, settings.fluids, settings.limit)

    /** How many buttons are beside the window. What the config turns off has none. */
    private val sideButtons get() = 2 + (if (showsPull) 1 else 0) + (if (showsLimit) 1 else 0)
    private val showsPull get() = config.allowPull
    private val showsLimit get() = StarRules.isAllowed(StarLimit.BITS_64) || settings.limit == StarLimit.BITS_64

    private val otherLimit get() = if (settings.limit == StarLimit.BITS_32) StarLimit.BITS_64 else StarLimit.BITS_32

    private fun canLimit(limit: StarLimit) = StarRules.canLimit(limit, view.count, view.used, view.stars, settings.fluids)

    private fun slotsEach(fluids: Boolean = settings.fluids, limit: StarLimit = settings.limit) = StarRules.slotsEach(fluids, limit)

    private fun change(next: StarSettings) {
        if (next == settings) return
        if (next.fluids != settings.fluids) picker.close()
        PlatformServices.clientNetworking.sendToServer(SetStarPayload(menu.containerId, settings, next))
        settings = next
        wait = ECHO_TICKS
    }

    override fun containerTick() {
        super.containerTick()
        if (wait > 0) wait--
        else if (settings != menu.settings) {
            if (menu.settings.fluids != settings.fluids) picker.close()
            settings = menu.settings
            rebuildWidgets()
        }
        update()
        if (picker.isOpen && !hasRoom) pick(false)
        picker.tick()
        if (startsSearch) focused = searchField
        startsSearch = false
    }

    /** Opens or closes what can be added, in place of the list. */
    private fun pick(open: Boolean) {
        if (open) picker.open() else picker.close()
        rebuildWidgets()
        startsSearch = open
    }

    private fun update() {
        // The server doesn't change these while they are locked.
        kindButton?.active = view.used == 0
        limitButton?.active = canLimit(otherLimit)
        addButton?.active = hasRoom
        rows = menu.entries.indices.toList()
        if (byAmount) rows = rows.filterNot { menu.entries[it].isFree }.sortedByDescending { menu.entries[it].count }
        list.rows = rows.size
    }

    // ---- Layout ----

    /** Where the buttons beside the window are, for JEI to keep clear of. */
    fun sideArea() = Rect2i(leftPos + WIDTH + SideToggle.TO_WINDOW, topPos + TITLE_H + 2, SideToggle.SIZE, sideButtons * (SideToggle.SIZE + SideToggle.GAP))

    override fun build() {
        val fieldX = LABEL_X + font.width(tr("star.priority")) + 6 + STEP + 2
        val priority = add(ScrollableCountField(font, leftPos + fieldX, topPos + PRIORITY_Y, FIELD_W, STEP, settings.priority) { change(settings.copy(priority = it)) }) { trLines("star.priority.tip") }
        priority.setValueBounds(0, StarSettings.MAX_PRIORITY)
        fun step(by: Int) = priority.setCurrentValue(priority.currentValue + if (hasShiftDownCompat()) 10 * by else by)
        add(ChoiceButton(leftPos + fieldX - 2 - STEP, topPos + PRIORITY_Y, STEP, STEP, "-") { step(-1) })
        add(ChoiceButton(leftPos + fieldX + FIELD_W + 2, topPos + PRIORITY_Y, STEP, STEP, "+") { step(1) })
        add(ChannelPickerWidget(leftPos + VALUE_END - ChannelPickerWidget.SWATCH, topPos + PRIORITY_Y - 1, settings.channel, tooltipPrefix = tr("star.channel")) { color ->
            if (color != null) change(settings.copy(channel = color))
        })

        if (picker.isOpen) buildPicker() else buildList()
        buttons()
        update()
    }

    private fun buildPicker() {
        addButton = null
        add(ChoiceButton(leftPos + WIDTH - PAD - SORT_W, topPos + 3, SORT_W, STEP, tr("star.add.back")) {
            click()
            pick(false)
        })
        searchField = textField(LIST_X + PAD, PANEL_Y, LIST_W - 2 * PAD, tr("star.add.search"), picker.search) { picker.search = it }
        picker.list.place(leftPos + LIST_X + PAD + ROWS_PAD, topPos + FOUND_Y + ROWS_PAD, LIST_W - 2 * (PAD + ROWS_PAD), FOUND_ROWS)
    }

    private fun buildList() {
        addButton = add(ChoiceButton(leftPos + ADD_X, topPos + 3, STEP, STEP, "+") {
            click()
            pick(true)
        }) { trLines(if (hasRoom) kind("star.add.tip") else "star.add.full.tip") }
        val sort = if (byAmount) "amount" else "slot"
        add(ChoiceButton(leftPos + WIDTH - PAD - SORT_W, topPos + 3, SORT_W, STEP, tr("star.sort.$sort")) {
            click()
            byAmount = !byAmount
            list.first = 0
            rebuildWidgets()
        }) { trLines("star.sort.$sort.tip") }
        list.place(leftPos + LIST_X + PAD + ROWS_PAD, topPos + PANEL_Y + ROWS_PAD, LIST_W - 2 * (PAD + ROWS_PAD), ROWS)
    }

    private fun buttons() {
        val area = sideArea()
        var next = area.y
        fun y() = next.also { next += SideToggle.SIZE + SideToggle.GAP }

        val accept = if (settings.autoAccept) "auto" else "listed"
        add(SideButton(area.x, y(), text("star.accept.$accept"), { graphics, x, y ->
            // Both are small drawings in a bigger cell of the atlas.
            if (settings.autoAccept) Icons.CRAFT_PLUS.draw(graphics, x - 3, y + 3) else Icons.LOCK.drawTopLeft(graphics, x + 4, y + 4, 9, 9)
        }) {
            click()
            change(settings.copy(autoAccept = !settings.autoAccept))
            rebuildWidgets()
        }) { trLines(kind("star.accept.$accept.tip")) }

        if (showsPull) add(SideToggle(area.x, y(), Icons.AUTO_PULL_ON, text("star.pull.on"), { settings.pull }) {
            click()
            change(settings.copy(pull = !settings.pull))
            rebuildWidgets()
        }) { if (settings.pull) trLines("star.pull.on.tip") + trLines("star.pull.from.tip") else trLines("star.pull.off.tip") }

        val (name, other) = if (settings.fluids) "fluids" to "items" else "items" to "fluids"
        kindButton = add(SideButton(area.x, y(), text("star.kind.$name"), { graphics, x, y ->
            (if (settings.fluids) Icons.FLUIDS_ONLY else Icons.ITEMS_ONLY).draw(graphics, x, y)
        }) {
            click()
            change(settings.copy(fluids = !settings.fluids))
            rebuildWidgets()
        }) { trLines("star.kind.$name.tip", slotsEach()) + if (view.used > 0) tr("star.kind.locked.tip") else tr("star.switch.tip", tr("star.kind.$other")) }

        val limit = settings.limit.name.lowercase()
        limitButton = if (!showsLimit) null else add(SideButton(area.x, y(), text("star.limit.$limit"), { graphics, x, y ->
            val bits = tr("star.limit.$limit.short")
            graphics.drawString(font, bits, x + (16 - font.width(bits)) / 2 + 1, y + 4, WHITE)
        }) {
            click()
            change(settings.copy(limit = otherLimit))
            rebuildWidgets()
        }) {
            trLines(kind("star.limit.$limit.tip"), exact(settings.limit.max), slotsEach()) + when {
                canLimit(otherLimit) -> tr("star.switch.tip", tr("star.limit.${otherLimit.name.lowercase()}"))
                view.count > otherLimit.max -> tr("star.limit.locked.tip")
                else -> tr("star.limit.slots.tip", view.used * slotsEach(limit = otherLimit))
            }
        }
    }

    // ---- Drawing ----

    override fun drawFrame(graphics: GuiGraphicsExtractor) {
        NineSlice.WINDOW_FRAME.draw(graphics, leftPos, topPos, INFO_W, INFO_H)
        NineSlice.WINDOW_FRAME.draw(graphics, leftPos, topPos + INVENTORY_PANEL_Y, INFO_W, HEIGHT - INVENTORY_PANEL_Y)
        NineSlice.WINDOW_FRAME.draw(graphics, leftPos + LIST_X, topPos, LIST_W, HEIGHT)
    }

    override fun drawTitle(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        NineSlice.drawTitleBar(graphics, font, title, leftPos, topPos, INFO_W, TITLE_H)
        NineSlice.drawTitleBar(graphics, font, Component.literal(tr(kind(if (picker.isOpen) "star.add" else "star.list"))), leftPos + LIST_X, topPos, LIST_W, TITLE_H)
    }

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        NineSlice.PANEL_INSET.draw(graphics, leftPos + PAD, topPos + PANEL_Y, INFO_W - 2 * PAD, PANEL_H)
        drawStarSlot(graphics, mouseX, mouseY)

        val slots = StarRules.slots(view.stars)
        val inUse = view.used * slotsEach()
        val full = inUse + slotsEach() > slots
        line(graphics, "star.slots", "$inUse / $slots", SLOTS_Y, SHORT_END, mouseX, mouseY, if (full) WARNING else WHITE) {
            trLines(kind("star.slots.tip"), inUse, slots, slotsEach(), star.hoverName, config.maxSlots)
        }
        drawLargest(graphics, mouseX, mouseY)
        if (config.needsEnergy) drawEnergy(graphics, mouseX, mouseY)
        else line(graphics, "star.cost", tr("star.cost.none"), COST_Y, VALUE_END, mouseX, mouseY) { trLines("star.cost.none.tip") }

        val (status, color) = when {
            !view.running -> "star.status.off" to PROBLEM
            slots < slotsEach() -> "star.status.no_slots" to WARNING
            view.used == 0 && !settings.autoAccept -> "star.status.takes_nothing" to WARNING
            full && settings.autoAccept -> "star.status.full" to WARNING
            else -> "star.status.running" to GOOD
        }
        line(graphics, status, "", STATUS_Y, VALUE_END, mouseX, mouseY, labelColor = color) {
            if (view.running) trLines("$status.tip", slotsEach(), star.hoverName, config.slotsPerItem)
            else trLines("$status.tip", exact(StarRules.restartAt(view.cost)))
        }
        label(graphics, tr("star.priority"), LABEL_X, PRIORITY_Y + 3)

        if (picker.isOpen) drawPicker(graphics, mouseX, mouseY) else drawList(graphics, mouseX, mouseY)

        label(graphics, playerInventoryTitle.string, MicroStarMenu.INVENTORY_X - 1, INVENTORY_PANEL_Y + 4)
        NineSlice.drawPlayerInventory(graphics, leftPos + MicroStarMenu.INVENTORY_X - 1, topPos + MicroStarMenu.INVENTORY_Y - 1, 4)
    }

    private fun drawEnergy(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        line(graphics, "star.cost", tr("star.cost.value", exact(view.cost)), COST_Y, VALUE_END, mouseX, mouseY) { trLines(kind("star.cost.tip")) }
        line(graphics, "star.energy", "${ShortCount.of(view.energy)} / ${ShortCount.of(view.capacity)}", ENERGY_Y, VALUE_END, mouseX, mouseY, height = BAR_Y + BAR_H - ENERGY_Y) {
            trLines("star.energy.tip", exact(view.energy), exact(view.capacity), exact(config.bufferTicks.toLong()))
        }
        val barX = leftPos + LABEL_X
        val barY = topPos + BAR_Y
        val barW = VALUE_END - LABEL_X
        graphics.fill(barX, barY, barX + barW, barY + BAR_H, BAR_BACK)
        if (view.capacity > 0) graphics.fill(barX, barY, barX + (barW * (view.energy.toDouble() / view.capacity)).toInt(), barY + BAR_H, BAR_FULL)
    }

    /** One line of the info panel, with a tooltip. */
    private fun line(
        graphics: GuiGraphicsExtractor, key: String, value: String, y: Int, end: Int, mouseX: Int, mouseY: Int,
        color: Int = WHITE, labelColor: Int = LABEL_GRAY, height: Int = font.lineHeight, tip: () -> List<String>,
    ) {
        label(graphics, tr(key), LABEL_X, y, labelColor)
        label(graphics, value, end - font.width(value), y, color)
        if (mouseX - leftPos in LABEL_X until end && mouseY - topPos in y - 1..y + height) tooltip(tip())
    }

    private fun drawLargest(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val largest = StarEntry(view.item, view.fluid, view.count)
        val value = if (largest.isFree) tr("star.nothing") else tr(kind("star.largest.value"), ShortCount.of(view.count))
        line(graphics, kind("star.largest"), value, LARGEST_Y, VALUE_END, mouseX, mouseY) {
            if (largest.isFree) trLines("star.largest.none.tip") else trLines(kind("star.largest.tip"), largest.name, exact(view.count))
        }
        largest.drawIcon(graphics, leftPos + VALUE_END - font.width(value) - 19, topPos + LARGEST_Y - 4)
    }

    private fun drawStarSlot(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val x = leftPos + MicroStarMenu.STAR_X
        val y = topPos + MicroStarMenu.STAR_Y
        NineSlice.SLOT.draw(graphics, x - 1, y - 1, 18, 18)
        if (!menu.getSlot(0).hasItem()) {
            graphics.renderItem(star, x, y)
            graphics.nextStratum()
            graphics.fill(x, y, x + 16, y + 16, SHADE)
        }
        if (menu.carried.isEmpty && mouseX in x until x + 16 && mouseY in y until y + 16) {
            val left = StarRules.starsLeft(view.stars)
            tooltip(if (left > 0) trLines("star.input.tip", star.hoverName, config.slotsPerItem, left) else trLines("star.input.full.tip", StarRules.slots(view.stars)))
        }
    }

    // ---- The list ----

    private fun overRemove(mouseX: Int) = mouseX in removeX() until removeX() + REMOVE
    private fun removeX() = list.x + list.w - REMOVE - 3

    private fun drawRows(graphics: GuiGraphicsExtractor, pane: ScrollPane, mouseX: Int, mouseY: Int) {
        NineSlice.PANEL_INSET.draw(graphics, pane.x - ROWS_PAD, pane.y - ROWS_PAD, LIST_W - 2 * PAD, pane.h + 2 * ROWS_PAD)
        for (i in 0 until pane.visible) {
            val y = pane.y + i * ROW_H
            (if (i % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).draw(graphics, pane.x, y, pane.w, ROW_H)
            if (i < pane.visible - 1) NineSlice.SEPARATOR.draw(graphics, pane.x, y + ROW_H - 2, pane.w, 3)
        }
        pane.drawBar(graphics, mouseX, mouseY)
    }

    private fun drawMessage(graphics: GuiGraphicsExtractor, pane: ScrollPane, lines: List<String>) = lines.forEachIndexed { i, text ->
        graphics.drawString(font, text, pane.x + (pane.w - font.width(text)) / 2, pane.y + pane.h / 2 + (2 * i - lines.size) * (font.lineHeight + 2) / 2, LABEL_GRAY)
    }

    private fun drawPicker(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val found = picker.list
        drawRows(graphics, found, mouseX, mouseY)
        val hovered = found.rowAt(mouseX, mouseY)
        found.forEachShown { row, y ->
            val (entry, taken) = picker.rows[row]
            if (row == hovered) {
                graphics.fill(found.x + 1, y + 1, found.x + found.w - 1, y + ROW_H - 2, HOVER)
                if (menu.carried.isEmpty) tooltip(listOfNotNull(
                    entry.name,
                    if (entry.count > 0L) tr(kind("star.add.count"), exact(entry.count)) else tr("star.add.none"),
                    if (taken) tr("star.add.taken") else null,
                    tr("star.add.click"),
                ))
            }
            NineSlice.SLOT.draw(graphics, found.x + 2, y - 1, 18, 18)
            entry.drawIcon(graphics, found.x + 3, y)
            val count = if (entry.count > 0L) ShortCount.of(entry.count) else ""
            val countX = found.x + found.w - 4 - font.width(count)
            graphics.drawString(font, fit(entry.name, countX - 4 - found.x - 23), found.x + 23, y + 4, if (taken) DIM else WHITE)
            graphics.drawString(font, count, countX, y + 4, LABEL_GRAY)
        }
        if (picker.rows.isEmpty() && picker.isReady) drawMessage(graphics, found, trLines(if (picker.search.isBlank()) "star.add.empty" else "star.add.no_match"))
    }

    private fun drawList(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        drawRows(graphics, list, mouseX, mouseY)
        val hovered = list.rowAt(mouseX, mouseY)
        val empty = ArrayList<Pair<Int, Int>>()
        val left = list.x + (font.width(menu.entries.size.toString()) + 2 - NUMBER_END).coerceAtLeast(0)
        list.forEachShown { row, y ->
            val entry = menu.entries.getOrNull(rows[row]) ?: return@forEachShown
            if (row == hovered) {
                graphics.fill(list.x + 1, y + 1, list.x + list.w - 1, y + ROW_H - 2, HOVER)
                if (menu.carried.isEmpty) tooltip(tipOf(rows[row], entry, overRemove(mouseX)))
            }
            val number = (rows[row] + 1).toString()
            graphics.drawString(font, number, left + NUMBER_END - font.width(number), y + 4, DIM)
            NineSlice.SLOT.draw(graphics, left + ICON_X - 1, y - 1, 18, 18)
            if (entry.isFree) {
                graphics.drawString(font, tr("star.free"), left + NAME_X, y + 4, DIM)
                return@forEachShown
            }
            entry.drawIcon(graphics, left + ICON_X, y)
            if (entry.count == 0L) empty += left + ICON_X to y
            val count = ShortCount.of(entry.count)
            val countX = removeX() - 4 - font.width(count)
            val color = if (entry.count == 0L) DIM else WHITE
            graphics.drawString(font, fit(entry.name, countX - 4 - left - NAME_X), left + NAME_X, y + 4, if (entry.missing.isEmpty()) color else PROBLEM)
            graphics.drawString(font, count, countX, y + 4, color)
            val removable = entry.count == 0L
            (if (removable && row == hovered && overRemove(mouseX)) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, removeX(), y + 3, REMOVE, REMOVE)
            graphics.drawString(font, "x", removeX() + (REMOVE - font.width("x")) / 2 + 1, y + 4, if (removable) WHITE else DIM)
        }
        if (rows.isEmpty() && menu.entries.isNotEmpty()) drawMessage(graphics, list, listOf(tr("star.list.empty")))
        if (empty.isEmpty()) return
        graphics.nextStratum()
        for ((x, y) in empty) graphics.fill(x, y, x + 16, y + 16, SHADE)
    }

    private fun tipOf(index: Int, entry: StarEntry, remove: Boolean): List<String> = when {
        entry.isFree -> trLines(kind("star.free.tip"), index + 1)
        remove -> if (entry.count == 0L) trLines("star.remove.tip") else trLines("star.remove.locked.tip")
        else -> listOfNotNull(
            entry.name,
            if (entry.count > 0L) tr(kind("star.entry.count"), exact(entry.count)) else tr("star.entry.reserved"),
            if (entry.missing.isEmpty()) null else tr("star.entry.missing"),
            // Scripts only pick slots of items.
            if (settings.fluids) null else tr("star.entry.slot", index + 1),
        )
    }

    private fun exact(number: Long): String = NumberFormat.getIntegerInstance().format(number)

    /** Where JEI may drop an item or fluid, null while there is no slot left for it. */
    fun dropArea(): Rect2i? = if (hasRoom) panes[0].let { Rect2i(it.x, it.y, it.w, it.h) } else null

    /** What a slot for [ingredient], a stack of items or fluid, would be. Null for one that can't have any. */
    fun entryOf(ingredient: Any): StarEntry? = when {
        ingredient is ItemStack && !settings.fluids -> ingredient.takeIf { it.maxStackSize > 1 }?.let { StarEntry(item = ItemResource.of(it)) }
        ingredient is ItemStack -> PlatformServices.storage.fluidHeldBy(ingredient)?.let { FluidStacks.of(it.fluidId, 1) }?.let { StarEntry(fluid = FluidResource.of(it)) }
        ingredient is FluidStack && settings.fluids -> StarEntry(fluid = FluidResource.of(ingredient))
        else -> null
    }?.takeIf { !it.isFree }

    /** Lists [entry] in the free slot at the mouse, or the first one. What is on the list already is scrolled to. */
    fun drop(entry: StarEntry) {
        val there = rows.indexOfFirst { menu.entries.getOrNull(it)?.resource == entry.resource }
        if (there >= 0) {
            if (there !in list.first until list.first + list.visible) list.first = there
            return
        }
        val index = if (picker.isOpen) -1 else list.rowAt(pointerX, pointerY)?.let(rows::getOrNull)?.takeIf { menu.entries.getOrNull(it)?.isFree == true } ?: -1
        PlatformServices.clientNetworking.sendToServer(ListInStarPayload(menu.containerId, index, entry, true))
    }

    private var pointerX = 0
    private var pointerY = 0

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        pointerX = mouseX
        pointerY = mouseY
        super.extractRenderState(graphics, mouseX, mouseY, partialTick)
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (!picker.isOpen || event.key != GLFW.GLFW_KEY_ESCAPE) return super.keyPressed(event)
        pick(false)
        return true
    }

    override fun panelClicked(event: MouseButtonEvent): Boolean {
        pointerX = event.mouseX.toInt()
        pointerY = event.mouseY.toInt()
        if (!panes[0].contains(pointerX, pointerY)) return false
        setFocused(null)
        if (!menu.carried.isEmpty) {
            entryOf(menu.carried)?.let {
                click()
                drop(it)
            }
            return true
        }
        if (picker.isOpen) {
            picker.list.rowAt(pointerX, pointerY)?.let(picker.rows::getOrNull)?.let {
                click()
                drop(it.entry.copy(count = 0L))
            }
            // More can be searched for right away.
            focused = searchField
            return true
        }
        val index = list.rowAt(pointerX, pointerY)?.let(rows::getOrNull) ?: return true
        val entry = menu.entries.getOrNull(index) ?: return true
        if (event.buttonNum == 0 && overRemove(pointerX) && !entry.isFree && entry.count == 0L) {
            click()
            PlatformServices.clientNetworking.sendToServer(ListInStarPayload(menu.containerId, index, entry, false))
        }
        return true
    }
}
