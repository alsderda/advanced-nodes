package alsderda.advancednodes.client

import alsderda.advancednodes.card.AdvancedTransferCardMenu
import alsderda.advancednodes.card.CraftMode
import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.craft.CraftProblems
import alsderda.advancednodes.network.SetTransferCardPayload
import damien.nodeworks.card.ItemTagLookup
import damien.nodeworks.client.RegistryIdCache
import damien.nodeworks.compat.buttonNum
import damien.nodeworks.compat.drawString
import damien.nodeworks.compat.hasShiftDownCompat
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderItem
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.ChannelPickerWidget
import damien.nodeworks.screen.widget.FacePickerWidget
import damien.nodeworks.screen.widget.FilterRuleIcons
import damien.nodeworks.screen.widget.RedstoneCycleButton
import damien.nodeworks.screen.widget.ScrollableCountField
import damien.nodeworks.script.FilterRule
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.renderer.Rect2i
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate

/**
 * Settings of an Advanced Transfer Card, laid out as Nodeworks' Export Chest: a strip with
 * channel, side, redstone and ticks, the list of rules, and the player's inventory in a panel
 * of its own. Above them the mode with its option, and in the list an amount where it counts.
 */
class AdvancedTransferCardScreen(menu: AdvancedTransferCardMenu, inventory: Inventory, title: Component) :
    AnScreen<AdvancedTransferCardMenu>(menu, inventory, title, WIDTH, HEIGHT) {

    companion object {
        private const val WIDTH = 220
        private const val PAD = 8
        private const val MODE_Y = 23
        private const val MODE_W = 42
        private const val OPTION_X = PAD + 3 * (MODE_W + 1) + 3
        private const val STRIP_Y = 43
        private const val STEP_W = 14
        private const val TICKS_W = 30

        // The rule list, as the Export Chest's.
        private const val LIST_X = 4
        private const val LIST_Y = 63
        private const val LIST_W = WIDTH - 2 * LIST_X
        private const val LIST_PAD = 2
        private const val ROW_H = 18
        private const val ROWS = 3
        private const val LIST_H = ROWS * ROW_H + 2 * LIST_PAD
        private const val ICON = 16
        private const val DELETE = 11
        private const val AMOUNT_W = 34
        private const val ADD_W = 80
        private const val ADD_Y = LIST_Y + LIST_H + 2

        private const val TOP_H = ADD_Y + 14 + 4
        private const val INVENTORY_PANEL_Y = TOP_H + 2
        private const val HEIGHT = INVENTORY_PANEL_Y + 96
        /** The amount a typed rule starts with. */
        private const val TYPED_AMOUNT = 64
        /** An item with a lot of data is far longer than a typed rule may be, and cut short it would be no item. */
        private const val MAX_TEXT = 32_000
        private const val ON = 0xFF80FF80.toInt()
        private const val ALWAYS = 0xFFFFD060.toInt()
        /** Text and icon cover of a rule that is not crafted. */
        private const val FADED = 0xFF909090.toInt()
        private const val FADE = 0x80202020.toInt()
        private const val DIMMED = 0x80000000.toInt()
    }

    /** A line of the list, blank while it waits to be typed. */
    private class Row(var text: String, var amount: Int)

    /** The widgets of a line on screen. */
    private class Shown(val row: Row, val box: EditBox, val amount: ScrollableCountField)

    private var settings = menu.data.settings
    private var channel = menu.data.channel
    private val problem: String? = menu.data.problem?.string
    private val registries get() = Minecraft.getInstance().level!!.registryAccess()
    private val rows: MutableList<Row> = settings.entries.map { e ->
        Row(e.item?.let { FilterRule.format(it.create(), registries) } ?: e.rule, e.amount)
    }.toMutableList()
    private var shown: List<Shown> = emptyList()
    private val list = ScrollPane(ROW_H)
    override val panes = listOf(list)
    private var redstone: RedstoneCycleButton? = null

    private val suggestions = TagDropdown(
        font, header = { suggestionHeader() }, box = { focusedRule()?.box },
        suggest = { _, typed -> suggest(typed) }, onPick = { setFocused(null) },
    )

    private fun focusedRule(): Shown? = focused?.let { f -> shown.firstOrNull { it.box === f } }

    private fun change(next: TransferSettings) {
        if (next == settings) return
        settings = next
        send()
    }

    private fun send() = PlatformServices.clientNetworking.sendToServer(SetTransferCardPayload(menu.containerId, settings, channel))

    /** Takes over the list, with what is typed. */
    private fun commit() {
        for (s in shown) s.row.text = s.box.value
        change(settings.copy(entries = rows.mapNotNull { row ->
            itemOf(row.text)?.let { TransferSettings.Entry(ItemStackTemplate.fromNonEmptyStack(it), row.amount) }
                // Never left out for its length: a list without rules lets everything through.
                ?: TransferSettings.Entry(row.text.trim().take(TransferSettings.MAX_RULE_LENGTH), row.amount).sane()
        }))
    }

    /** The one item [text] names, null for a tag, a pattern or an unknown item. */
    private fun itemOf(text: String): ItemStack? {
        val rule = FilterRule.parse(text.trim(), registries) as? FilterRule.Item ?: return null
        val item = Identifier.tryParse(rule.itemId)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) } ?: return null
        val stack = ItemStack(item)
        rule.componentsPatch?.let(stack::applyComponents)
        return stack.takeIf { !it.isEmpty }
    }

    private fun matchesNothing(text: String): Boolean = text.isNotBlank() &&
        FilterRule.parse(text.trim(), registries) !is FilterRule.Any && FilterRuleIcons.exampleStack(text.trim(), registries).isEmpty

    /** Stock keeps an amount of everything. A craft needs one for items, a tag or pattern doesn't say what to craft. */
    private fun showsAmount(text: String) =
        settings.mode == TransferMode.STOCK || (settings.mode == TransferMode.INSERT && settings.craft != CraftMode.NEVER && itemOf(text) != null)

    /** A tag or pattern while crafting is on, which it takes no part in. */
    private fun notCrafted(text: String) = settings.mode != TransferMode.EXTRACT && settings.craft != CraftMode.NEVER &&
        text.isNotBlank() && itemOf(text) == null

    // ---- Suggestions ----

    /** With an item in the field its own tags, otherwise all ids and tags with the typed text. */
    private fun suggest(typed: String): List<String> {
        ownItem(typed)?.let { item -> return ItemTagLookup.tagsOf(item).sorted().map { "#$it" } }
        val ids = RegistryIdCache.get()
        return FilterSuggestions.of(ids.itemIds, ids.itemTags, typed)
    }

    /** The item that was in the field before it was clicked. */
    private fun ownItem(typed: String): Item? = focusedRule()?.takeIf { it.row.text == typed }?.let { itemOf(typed)?.item }

    private fun suggestionHeader(): String {
        val typed = focusedRule()?.box?.value.orEmpty()
        val item = ownItem(typed) ?: return if (typed.isBlank() || typed.startsWith("#")) "Tags" else "Items and tags"
        return "Tags of ${ItemStack(item).hoverName.string}"
    }

    // ---- The list ----

    private fun showRow(index: Int) {
        if (index < list.first) list.first = index
        if (index >= list.first + ROWS) list.first = index - ROWS + 1
    }

    private fun addRow(row: Row) {
        rows.add(row)
        list.rows = rows.size
        showRow(rows.size - 1)
    }

    /** Where JEI may drop an item, null once the list is full. */
    fun dropArea(): Rect2i? = if (rows.size >= TransferSettings.MAX_RULES && rows.none { it.text.isBlank() }) null
        else Rect2i(list.x, list.y, list.w, list.h)

    /** Lists an item, in the first blank line if there is one. */
    fun drop(stack: ItemStack) {
        commit()
        val text = FilterRule.format(stack, registries)
        val there = rows.indexOfFirst { it.text == text }
        val blank = rows.indexOfFirst { it.text.isBlank() }
        when {
            there >= 0 -> showRow(there)
            blank >= 0 -> { fill(rows[blank], stack); showRow(blank) }
            rows.size < TransferSettings.MAX_RULES -> addRow(Row(text, stack.count))
        }
        relist()
    }

    private fun fill(row: Row, stack: ItemStack) {
        row.text = FilterRule.format(stack, registries)
        row.amount = stack.count
    }

    /** Shows [rows] after they changed other than by typing. */
    private fun relist() {
        shown = emptyList()
        commit()
        rebuildWidgets()
    }

    /** Takes over what was typed once the field is left. */
    override fun setFocused(focused: GuiEventListener?) {
        val before = this.focused
        super.setFocused(focused)
        if (before === focused) return
        if (shown.any { it.box === before }) commit()
        focusedRule()?.let {
            // All selected, so typing replaces it.
            it.box.moveCursorToEnd(false)
            it.box.setHighlightPos(0)
            suggestions.typed()
        }
    }

    // ---- Layout ----

    override fun build() {
        TransferMode.entries.forEachIndexed { i, mode ->
            add(ChoiceButton(leftPos + PAD + i * (MODE_W + 1), topPos + MODE_Y, MODE_W, 16, mode.title, settings.mode == mode) {
                change(settings.copy(mode = mode))
                rebuildWidgets()
            }) {
                when (mode) {
                    TransferMode.INSERT -> listOf("Insert", "Network to block, as much as fits")
                    TransferMode.EXTRACT -> listOf("Extract", "Block to network")
                    TransferMode.STOCK -> listOf("Stock", "Keep an amount of each rule in the block")
                }
            }
        }
        val optionW = WIDTH - PAD - OPTION_X
        if (settings.mode == TransferMode.EXTRACT) {
            add(ChoiceButton(leftPos + OPTION_X, topPos + MODE_Y, optionW, 16, "Round-robin", settings.roundRobin, ON) {
                change(settings.copy(roundRobin = !settings.roundRobin))
                rebuildWidgets()
            }) { listOf("Round-robin: ${if (settings.roundRobin) "On" else "Off"}", "Spreads items across Storage Cards.", "Click to toggle.") }
        } else {
            val color = if (settings.craft == CraftMode.ALWAYS) ALWAYS else ON
            add(ChoiceButton(leftPos + OPTION_X, topPos + MODE_Y, optionW, 16, settings.craft.title, settings.craft != CraftMode.NEVER, color) {
                change(settings.copy(craft = CraftMode.entries[(settings.craft.ordinal + 1) % CraftMode.entries.size]))
                rebuildWidgets()
            }) {
                listOf(settings.craft.title) + when (settings.craft) {
                    CraftMode.NEVER -> listOf("Only uses items from storage.")
                    CraftMode.MISSING -> listOf("Uses items from storage, and orders", "from the Crafting CPUs what it lacks.")
                    CraftMode.ALWAYS -> listOf("Orders everything from the Crafting CPUs.", "Items already in storage stay there.")
                } + (if (settings.craft == CraftMode.NEVER) emptyList() else listOf("Only orders when the block has room for all of it.", "Tags and patterns only use storage.")) + "Click to change."
            }
        }

        val color = (ChannelFilter.fromNbtInt(channel) as? ChannelFilter.Color)?.color
        add(ChannelPickerWidget(leftPos + PAD, topPos + STRIP_Y, color ?: DyeColor.WHITE, canBeNone = true, initialIsNone = color == null,
            tooltipPrefix = "Storage Cards to use") { picked ->
            channel = (picked?.let { ChannelFilter.Color(it) } ?: ChannelFilter.All).toNbtInt()
            send()
        })
        add(FacePickerWidget(leftPos + PAD + 20, topPos + STRIP_Y, settings.face) { change(settings.copy(face = it)) }) {
            listOf("Block side: ${settings.face?.displayName ?: "the one the card touches"}", "Click to change")
        }
        redstone = add(RedstoneCycleButton(leftPos + PAD + 40, topPos + STRIP_Y, settings.redstone) { change(settings.copy(redstone = it)) })

        val plusX = WIDTH - PAD - STEP_W
        val ticksX = plusX - 2 - TICKS_W
        val ticks = add(ScrollableCountField(font, leftPos + ticksX, topPos + STRIP_Y + 1, TICKS_W, 14, settings.interval) { change(settings.copy(interval = it)) }.also {
            it.setValueBounds(1, TransferSettings.MAX_INTERVAL)
        }) { listOf("Ticks between runs", "An idle card waits up to four times as long") }
        fun step(by: Int) = ticks.setCurrentValue(ticks.currentValue + if (hasShiftDownCompat()) 5 * by else by)
        add(ChoiceButton(leftPos + ticksX - 2 - STEP_W, topPos + STRIP_Y + 1, STEP_W, STEP_W, "-") { step(-1) })
        add(ChoiceButton(leftPos + plusX, topPos + STRIP_Y + 1, STEP_W, STEP_W, "+") { step(1) })

        list.place(leftPos + LIST_X + LIST_PAD, topPos + LIST_Y + LIST_PAD, LIST_W - 2 * LIST_PAD, ROWS)
        list.rows = rows.size
        val now = ArrayList<Shown>()
        list.forEachShown { i, y ->
            val row = rows[i]
            val box = EditBox(font, list.x + ICON + 4, y + 2, 10, 12, Component.literal("Rule"))
            box.setMaxLength(if (itemOf(row.text) != null) MAX_TEXT else TransferSettings.MAX_RULE_LENGTH)
            box.setHint(Component.literal("item id / tag / pattern").withStyle(net.minecraft.ChatFormatting.DARK_GRAY))
            box.value = row.text
            box.moveCursorToStart(false)
            box.setResponder { suggestions.typed() }
            val amount = ScrollableCountField(font, deleteX() - 3 - AMOUNT_W, y + 2, AMOUNT_W, 12, row.amount) { row.amount = it; commit() }
            amount.setValueBounds(1, TransferSettings.MAX_AMOUNT)
            add(box)
            add(amount) {
                listOfNotNull(
                    if (settings.mode == TransferMode.STOCK) "Keep this many in the block" else "Craft this many at a time",
                    if (settings.mode == TransferMode.STOCK && itemOf(row.text) == null) "All items the rule matches count together" else null,
                    "Scroll to change, Shift 10, Ctrl 64",
                )
            }
            now += Shown(row, box, amount)
        }
        shown = now
        fitRows()

        val full = rows.size >= TransferSettings.MAX_RULES
        add(ChoiceButton(leftPos + (WIDTH - ADD_W) / 2, topPos + ADD_Y, ADD_W, 14, if (full) "Rule list full" else "+ Add rule") {
            commit()
            addRow(Row("", TYPED_AMOUNT))
            relist()
        }.also { it.active = !full }) {
            listOf("Rules", "minecraft:stick - one item", "#minecraft:logs - an item tag", "minecraft:* - everything from a mod", "/^.*_ore$/ - a regex",
                "Items can also be dragged onto the list or shift-clicked below.")
        }
    }

    private fun deleteX() = list.x + list.w - DELETE - 2

    /** The amount comes and goes with the mode and with what is typed, the text gets the rest. */
    private fun fitRows() {
        for (s in shown) {
            s.amount.visible = showsAmount(s.box.value)
            s.box.setWidth((if (s.amount.visible) s.amount.x else deleteX()) - 3 - s.box.x)
            s.box.setTextColor(when {
                focused === s.box -> WHITE
                matchesNothing(s.box.value) -> PROBLEM
                notCrafted(s.box.value) -> FADED
                else -> WHITE
            })
        }
    }

    // ---- Drawing ----

    override fun drawFrame(graphics: GuiGraphicsExtractor) {
        NineSlice.WINDOW_FRAME.draw(graphics, leftPos, topPos, WIDTH, TOP_H)
        NineSlice.WINDOW_FRAME.draw(graphics, leftPos, topPos + INVENTORY_PANEL_Y, WIDTH, HEIGHT - INVENTORY_PANEL_Y)
    }

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        fitRows()
        label(graphics, "Ticks:", WIDTH - PAD - 2 * STEP_W - TICKS_W - 8 - font.width("Ticks:"), STRIP_Y + 4)

        NineSlice.PANEL_INSET.draw(graphics, leftPos + LIST_X, topPos + LIST_Y, LIST_W, LIST_H)
        for (i in 0 until ROWS) {
            val y = list.y + i * ROW_H
            (if (i % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).draw(graphics, list.x, y, list.w, ROW_H)
            if (i < ROWS - 1) NineSlice.SEPARATOR.draw(graphics, list.x, y + ROW_H - 2, list.w, 3)
        }
        list.forEachShown { i, y -> drawRow(graphics, i, y, mouseX, mouseY) }
        if (rows.isEmpty()) {
            graphics.fill(list.x, list.y, list.x + list.w + 1, list.y + list.h, DIMMED)
            val text = when (settings.mode) {
                TransferMode.INSERT -> "No Rules, inserts nothing"
                TransferMode.EXTRACT -> "No Rules, extracts everything"
                TransferMode.STOCK -> "No Rules, stocks nothing"
            }
            graphics.drawString(font, text, list.x + (list.w - font.width(text)) / 2, list.y + (list.h - font.lineHeight) / 2, WHITE)
        }
        list.drawBar(graphics, mouseX, mouseY)

        // A problem takes the place of the inventory's label.
        val labelX = AdvancedTransferCardMenu.INVENTORY_X - 1
        val labelY = INVENTORY_PANEL_Y + 4
        label(graphics, problem?.let { fit(CraftProblems.title(it), 9 * 18) } ?: "Inventory", labelX, labelY, if (problem == null) LABEL_GRAY else PROBLEM)
        if (problem != null && mouseY in topPos + labelY - 1..topPos + labelY + 9 && mouseX in leftPos + labelX until leftPos + labelX + 9 * 18) {
            tooltip(CraftProblems.lines(problem))
        }
        NineSlice.drawPlayerInventory(graphics, leftPos + AdvancedTransferCardMenu.INVENTORY_X - 1, topPos + AdvancedTransferCardMenu.INVENTORY_Y - 1)
    }

    private fun drawRow(graphics: GuiGraphicsExtractor, index: Int, y: Int, mouseX: Int, mouseY: Int) {
        val row = shown.getOrNull(index - list.first) ?: return
        val text = row.box.value.trim()
        val slotX = list.x + 2
        NineSlice.SLOT.draw(graphics, slotX, y, ICON, ICON)
        val icon = if (text.isEmpty()) ItemStack.EMPTY else FilterRuleIcons.exampleStack(text, registries)
        if (!icon.isEmpty) {
            graphics.pose().pushMatrix()
            graphics.pose().translate(slotX + 1f, y + 1f)
            graphics.pose().scale(14 / 16f, 14 / 16f)
            graphics.renderItem(icon, 0, 0)
            graphics.pose().popMatrix()
            if (notCrafted(text) && focused !== row.box) graphics.fill(slotX + 1, y + 1, slotX + ICON - 1, y + ICON - 1, FADE)
        }
        val hover = overDelete(y, mouseX, mouseY)
        (if (hover) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, deleteX(), y + 3, DELETE, DELETE)
        graphics.drawString(font, "x", deleteX() + (DELETE - font.width("x")) / 2 + 1, y + 4, WHITE)
        when {
            hover -> tooltip(listOf("Delete rule"))
            mouseX !in list.x until list.x + list.w || mouseY !in y until y + ROW_H || text.isEmpty() -> Unit
            focused === row.box -> Unit
            matchesNothing(text) -> tooltip(listOf(text, "No item matches this"))
            notCrafted(text) -> tooltip(listOf(text, "Not crafted, only taken from storage.", "Only rules for one item can be crafted."))
            overIcon(y, mouseX, mouseY) -> tooltip(listOf(itemOf(text)?.hoverName?.string ?: text, "Click with an item to change it"))
        }
    }

    private fun overDelete(y: Int, mx: Int, my: Int) = mx in deleteX() until deleteX() + DELETE && my in y + 3 until y + 3 + DELETE

    private fun overIcon(y: Int, mx: Int, my: Int) = mx in list.x + 2 until list.x + 2 + ICON && my in y until y + ICON

    override fun covered(mouseX: Int, mouseY: Int) = suggestions.covers(mouseX, mouseY)

    override fun drawOver(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (suggestions.isOpen) {
            graphics.nextStratum()
            suggestions.draw(graphics, mouseX, mouseY)
        } else redstone?.renderTooltip(graphics, mouseX, mouseY)
    }

    // ---- Input ----

    /** Runs [input], with new widgets if it scrolled the list. */
    private fun scrolling(input: () -> Boolean): Boolean {
        val before = list.first
        val used = input()
        if (list.first != before) {
            commit()
            rebuildWidgets()
        }
        return used
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean =
        suggestions.click(event.mouseX.toInt(), event.mouseY.toInt()) || scrolling { super.mouseClicked(event, doubleClick) }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean =
        scrolling { super.mouseDragged(event, dragX, dragY) }

    override fun mouseReleased(event: MouseButtonEvent): Boolean = suggestions.release() || super.mouseReleased(event)

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean =
        suggestions.scroll(mouseX.toInt(), mouseY.toInt(), scrollY) ||
            // The amounts lie in the list, which would take the wheel first.
            shown.any { it.amount.visible && it.amount.mouseScrolled(mouseX, mouseY, scrollX, scrollY) } ||
            scrolling { super.mouseScrolled(mouseX, mouseY, scrollX, scrollY) }

    override fun keyPressed(event: KeyEvent): Boolean =
        (focusedRule() != null && suggestions.key(event.key)) || super.keyPressed(event)

    override fun panelClicked(event: MouseButtonEvent): Boolean {
        // Shift-clicking an item below lists it, the item stays where it is.
        val below = hoveredSlot
        if (hasShiftDownCompat() && below != null) {
            if (below.hasItem() && dropArea() != null) drop(below.item)
            return true
        }
        val mx = event.mouseX.toInt()
        val my = event.mouseY.toInt()
        if (mx !in list.x until list.x + list.w || my !in list.y until list.y + list.h) return false
        val index = list.rowAt(mx, my)
        val y = index?.let { list.y + (it - list.first) * ROW_H } ?: 0
        val held = menu.carried.let { if (event.buttonNum == 1 && !it.isEmpty) it.copyWithCount(1) else it }
        when {
            index != null && overDelete(y, mx, my) -> {
                commit()
                rows.removeAt(index)
                relist()
            }
            held.isEmpty -> return false
            index != null && overIcon(y, mx, my) -> {
                commit()
                fill(rows[index], held)
                relist()
            }
            dropArea() != null -> drop(held)
        }
        click()
        return true
    }

    override fun onClose() {
        setFocused(null)
        super.onClose()
    }
}
