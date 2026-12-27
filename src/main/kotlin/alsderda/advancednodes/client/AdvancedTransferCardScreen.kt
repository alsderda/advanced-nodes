package alsderda.advancednodes.client

import alsderda.advancednodes.card.AdvancedTransferCardMenu
import alsderda.advancednodes.card.CraftMode
import alsderda.advancednodes.card.DetectRules
import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.card.TransferType
import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.network.DetectRulesPayload
import alsderda.advancednodes.network.SetTransferCardPayload
import alsderda.advancednodes.text
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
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
import damien.nodeworks.resource.FluidIds
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.ChannelPickerWidget
import damien.nodeworks.screen.widget.FacePickerWidget
import damien.nodeworks.screen.widget.FilterRuleIcons
import damien.nodeworks.screen.widget.RedstoneCycleButton
import damien.nodeworks.screen.widget.ScrollableCountField
import damien.nodeworks.script.FilterRule
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.renderer.Rect2i
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.util.Util
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.level.material.Fluid

/**
 * Settings of an Advanced Transfer Card, laid out as Nodeworks' Export Chest: a strip with
 * channel, side, redstone and ticks, the list of rules, and the player's inventory in a panel
 * of its own. Above them the mode with its option, and in the list an amount where it counts.
 */
class AdvancedTransferCardScreen(menu: AdvancedTransferCardMenu, inventory: Inventory, title: Component) :
    CardScreen<AdvancedTransferCardMenu>(menu, inventory, title, WIDTH, HEIGHT, menu.data.name) {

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
        private const val TOGGLE = 14
        private const val AMOUNT_W = 34
        private const val FLUID_AMOUNT_W = 44
        private const val ADD_W = 80
        private const val ADD_GAP = 4
        private const val ADD_Y = LIST_Y + LIST_H + 2

        private const val TOP_H = ADD_Y + 14 + 4
        private const val INVENTORY_PANEL_Y = TOP_H + 2
        private const val HEIGHT = INVENTORY_PANEL_Y + 96
        /** The amount a typed rule starts with. */
        private const val TYPED_AMOUNT = 64
        private const val SHOW_WAITING = 5
        /** How long each fluid of a tag or pattern shows, as Nodeworks does for items. */
        private const val CYCLE_MS = 1200L
        /** An item with a lot of data is far longer than a typed rule may be, and cut short it would be no item. */
        private const val MAX_TEXT = 32_000
        private const val ON = 0xFF80FF80.toInt()
        private const val ALWAYS = 0xFFFFD060.toInt()
        /** Text and icon cover of a rule that is not crafted. */
        private const val FADED = 0xFF909090.toInt()
        private const val FADE = 0x80202020.toInt()
        /** Over the icons of a type that is off. */
        private const val FADE_OFF = 0xC0202020.toInt()
        private const val DIMMED = 0x80000000.toInt()
        /** Over the rules, for text on top of them. */
        private const val COVERED = 0xE0000000.toInt()
    }

    /** A line of the list, blank while it waits to be typed. */
    private class Row(var text: String, var amount: Int)

    /** The widgets of a line on screen. */
    private class Shown(val row: Row, val box: EditBox, val amount: ScrollableCountField)

    private var settings = menu.data.settings
    private var channel = menu.data.channel
    private val problem: Problem? = menu.data.problem
    private val registries get() = Minecraft.getInstance().level!!.registryAccess()
    private val rows: MutableList<Row> = settings.entries.map(::rowOf).toMutableList()
    private var shown: List<Shown> = emptyList()
    private val list = ScrollPane(ROW_H)
    override val panes = listOf(list)
    private var detect: ChoiceButton? = null
    /** Ticks until Auto-detect can be clicked again. */
    private var detectPause = 0
    /** How many ticks Auto-detect has waited for its answer, -1 when it doesn't. Nothing can be changed meanwhile: all
     *  settings are sent each time, and without the rules the server just added to the card they would undo that. */
    private var waiting = -1
    private val isWaiting get() = waiting >= 0
    /** Auto-detect just found nothing to add. */
    private var nothingNew = false
    private var redstone: RedstoneCycleButton? = null

    private val suggestions = TagDropdown(
        font, header = { suggestionHeader() }, box = { focusedRule()?.box },
        suggest = { _, typed -> suggest(typed) }, onPick = { setFocused(null) },
    )

    private fun focusedRule(): Shown? = focused?.let { f -> shown.firstOrNull { it.box === f } }

    private fun rowOf(e: TransferSettings.Entry) = Row(e.item?.let { FilterRule.format(it.create(), registries) } ?: e.rule, e.amount)

    private fun change(next: TransferSettings) {
        if (next == settings) return
        nothingNew = false
        settings = next
        send()
    }

    private fun send() = PlatformServices.clientNetworking.sendToServer(SetTransferCardPayload(menu.containerId, settings, channel))

    /** Whether the rule is for a type that is turned off. */
    private fun isOff(text: String) = text.isNotBlank() && TransferType.of(text) !in settings.types

    private fun toggle(type: TransferType) {
        commit()
        change(settings.copy(types = if (type in settings.types) settings.types - type else settings.types + type))
    }

    /** Where the buttons beside the window are, for JEI to keep clear of. */
    fun sideArea() = Rect2i(sideX(), topPos + TITLE_H + 2, SideToggle.SIZE, TransferType.entries.size * (SideToggle.SIZE + SideToggle.GAP))

    private fun sideX() = leftPos - SideToggle.SIZE - SideToggle.TO_WINDOW

    /** Takes over the list, with what is typed. */
    private fun commit() {
        for (s in shown) {
            val fluid = FluidRules.isFluid(s.box.value)
            if (fluid != FluidRules.isFluid(s.row.text)) {
                val amount = if (s.row.text.isBlank()) FluidRules.BUCKET else convert(s.row.amount, fluid)
                s.row.text = s.box.value
                s.row.amount = amount
                s.amount.setValueBounds(1, maxAmount(fluid))
                s.amount.setCurrentValue(amount)
            } else s.row.text = s.box.value
        }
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

    private fun maxAmount(fluid: Boolean) = if (fluid) TransferSettings.MAX_FLUID_AMOUNT else TransferSettings.MAX_AMOUNT

    /** An [amount] of buckets as one of the fluid in them, or back. */
    private fun convert(amount: Int, toFluid: Boolean): Int =
        FluidRules.convert(amount, toFluid).coerceIn(1L, maxAmount(toFluid).toLong()).toInt()

    /** What the button of a line turns it into: the bucket's fluid or the fluid's bucket. Null when there is no other. */
    private fun counterpart(text: String): String? {
        FluidRules.fluidOf(text)?.let { fluid -> return FluidRules.bucketOf(fluid)?.let { FilterRule.format(it, registries) } }
        return itemOf(text)?.let { FluidRules.fluidIn(it) }?.let { FluidRules.rule(it) }
    }

    private val fluidsOf = HashMap<String, List<String>>()

    private fun fluidsMatching(text: String): List<String> = fluidsOf.getOrPut(text) {
        FluidRules.fluidOf(text)?.takeIf(FluidIds::hasData)?.let { return@getOrPut listOf(it) }
        val matches = FluidRules.matcher(text, registries)
        FluidRules.sources().map(FluidRules::idOf).filter(matches)
    }

    private fun matchesNothing(text: String): Boolean = if (FluidRules.isFluid(text)) fluidsMatching(text.trim()).isEmpty() else text.isNotBlank() &&
        FilterRule.parse(text.trim(), registries) !is FilterRule.Any && FilterRuleIcons.exampleStack(text.trim(), registries).isEmpty

    /** One item or fluid, which can be crafted. A tag or pattern doesn't say what to craft. */
    private fun namesOne(text: String) = itemOf(text) != null || FluidRules.fluidOf(text) != null

    /** Stock keeps an amount of everything. A craft needs one for what it makes. */
    private fun showsAmount(text: String) =
        settings.mode == TransferMode.STOCK || (settings.mode == TransferMode.INSERT && settings.craft != CraftMode.NEVER && namesOne(text))

    /** A tag or pattern while crafting is on, which it takes no part in. */
    private fun notCrafted(text: String) = settings.mode != TransferMode.EXTRACT && settings.craft != CraftMode.NEVER &&
        text.isNotBlank() && !namesOne(text)

    // ---- Suggestions ----

    /** With an item in the field its own tags, otherwise all ids and tags with the typed text. */
    private fun suggest(typed: String): List<String> {
        ownItem(typed)?.let { item -> return ItemTagLookup.tagsOf(item).sorted().map { "#$it" } }
        ownFluid(typed)?.let { fluid -> return fluid.builtInRegistryHolder().tags().map { "${FluidRules.PREFIX}#${it.location}" }.sorted().toList() }
        val ids = RegistryIdCache.get()
        return FilterSuggestions.of(ids.itemIds, ids.itemTags, typed, ids.fluidIds, ids.fluidTags)
    }

    /** The item that was in the field before it was clicked. */
    private fun ownItem(typed: String): Item? = focusedRule()?.takeIf { it.row.text == typed }?.let { itemOf(typed)?.item }

    private fun ownFluid(typed: String): Fluid? = focusedRule()?.takeIf { it.row.text == typed }?.let { FluidRules.fluidOf(typed) }?.let(FluidIds::fluid)

    private fun suggestionHeader(): String {
        val typed = focusedRule()?.box?.value.orEmpty()
        ownFluid(typed)?.let { return tr("tag_list.tags_of", FluidRules.nameOf(FluidRules.idOf(it))) }
        if (typed.trim().let { it.length > 1 && it.startsWith("$") }) return tr("tag_list.fluids")
        val item = ownItem(typed) ?: return if (typed.isBlank() || typed.startsWith("#")) tr("tag_list.tags") else tr("tag_list.items_and_tags")
        return tr("tag_list.tags_of", ItemStack(item).hoverName)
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

    /** Where JEI may drop an item, null once the list is full and while nothing can be changed. */
    fun dropArea(): Rect2i? = if (isWaiting || rows.size >= TransferSettings.MAX_RULES && rows.none { it.text.isBlank() }) null
        else Rect2i(list.x, list.y, list.w, list.h)

    /** Lists an item, in the first blank line if there is one. */
    fun drop(stack: ItemStack) = drop(FilterRule.format(stack, registries), stack.count)

    fun dropFluid(fluid: String, amount: Int) = drop(FluidRules.rule(fluid), amount.coerceIn(1, TransferSettings.MAX_FLUID_AMOUNT))

    private fun drop(text: String, amount: Int) {
        commit()
        val there = rows.indexOfFirst { it.text == text }
        val blank = rows.indexOfFirst { it.text.isBlank() }
        when {
            there >= 0 -> showRow(there)
            blank >= 0 -> { fill(rows[blank], text, amount); showRow(blank) }
            rows.size < TransferSettings.MAX_RULES -> addRow(Row(text, amount))
        }
        relist()
    }

    /** The server's answer to Auto-detect, null if it didn't look. */
    private fun detected(found: List<TransferSettings.Entry>?) {
        waiting = -1
        nothingNew = found?.isEmpty() == true
        if (found.isNullOrEmpty()) return
        // In the order the server has them, which decides what is moved first. It knows no blank lines.
        rows.removeAll { it.text.isBlank() }
        found.forEach { addRow(rowOf(it)) }
        relist()
    }

    override fun containerTick() {
        super.containerTick()
        if (detectPause > 0) detectPause--
        if (isWaiting) waiting++
        menu.answer?.let {
            menu.answer = null
            detected(it.rules)
        }
    }

    private fun fill(row: Row, text: String, amount: Int) {
        row.text = text
        row.amount = amount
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
        shown.firstOrNull { it.box === before }?.let {
            commit()
            fitRows()
            showName(it)
        }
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
            add(ChoiceButton(leftPos + PAD + i * (MODE_W + 1), topPos + MODE_Y, MODE_W, 16, mode.title.string, settings.mode == mode) {
                change(settings.copy(mode = mode))
                rebuildWidgets()
            }) { trLines("transfer_card.mode.${mode.name.lowercase()}.tip") }
        }
        val optionW = WIDTH - PAD - OPTION_X
        if (settings.mode == TransferMode.EXTRACT) {
            add(ChoiceButton(leftPos + OPTION_X, topPos + MODE_Y, optionW, 16, tr("transfer_card.round_robin"), settings.roundRobin, ON) {
                change(settings.copy(roundRobin = !settings.roundRobin))
                rebuildWidgets()
            }) { trLines(if (settings.roundRobin) "transfer_card.round_robin.on.tip" else "transfer_card.round_robin.off.tip") }
        } else {
            val color = if (settings.craft == CraftMode.ALWAYS) ALWAYS else ON
            add(ChoiceButton(leftPos + OPTION_X, topPos + MODE_Y, optionW, 16, settings.craft.title.string, settings.craft != CraftMode.NEVER, color) {
                change(settings.copy(craft = CraftMode.entries[(settings.craft.ordinal + 1) % CraftMode.entries.size]))
                rebuildWidgets()
            }) { trLines("transfer_card.craft.${settings.craft.name.lowercase()}.tip") }
        }

        TransferType.entries.forEachIndexed { i, type ->
            val icon = when (type) {
                TransferType.ITEM -> Icons.ITEMS_ONLY
                TransferType.FLUID -> Icons.FLUIDS_ONLY
            }
            add(SideToggle(sideX(), sideArea().y + i * (SideToggle.SIZE + SideToggle.GAP), icon, type.title, { type in settings.types }) { toggle(type) }) {
                trLines(if (type in settings.types) "transfer_card.type.on.tip" else "transfer_card.type.off.tip", type.title)
            }
        }

        val color = (ChannelFilter.fromNbtInt(channel) as? ChannelFilter.Color)?.color
        add(ChannelPickerWidget(leftPos + PAD, topPos + STRIP_Y, color ?: DyeColor.WHITE, canBeNone = true, initialIsNone = color == null,
            tooltipPrefix = tr("transfer_card.channel")) { picked ->
            channel = (picked?.let { ChannelFilter.Color(it) } ?: ChannelFilter.All).toNbtInt()
            send()
        })
        add(FacePickerWidget(leftPos + PAD + 20, topPos + STRIP_Y, settings.face) { change(settings.copy(face = it)) }) {
            settings.face.let { if (it == null) trLines("transfer_card.touched_side.tip") else trLines("transfer_card.side.tip", it.displayName) }
        }
        redstone = add(RedstoneCycleButton(leftPos + PAD + 40, topPos + STRIP_Y, settings.redstone) { change(settings.copy(redstone = it)) })

        val plusX = WIDTH - PAD - STEP_W
        val ticksX = plusX - 2 - TICKS_W
        val ticks = add(ScrollableCountField(font, leftPos + ticksX, topPos + STRIP_Y + 1, TICKS_W, 14, settings.interval) { change(settings.copy(interval = it)) }.also {
            it.setValueBounds(1, TransferSettings.MAX_INTERVAL)
        }) { trLines("transfer_card.ticks.tip") }
        fun step(by: Int) = ticks.setCurrentValue(ticks.currentValue + if (hasShiftDownCompat()) 5 * by else by)
        add(ChoiceButton(leftPos + ticksX - 2 - STEP_W, topPos + STRIP_Y + 1, STEP_W, STEP_W, "-") { step(-1) })
        add(ChoiceButton(leftPos + plusX, topPos + STRIP_Y + 1, STEP_W, STEP_W, "+") { step(1) })

        list.place(leftPos + LIST_X + LIST_PAD, topPos + LIST_Y + LIST_PAD, LIST_W - 2 * LIST_PAD, ROWS)
        list.rows = rows.size
        val now = ArrayList<Shown>()
        list.forEachShown { i, y ->
            val row = rows[i]
            val box = EditBox(font, list.x + ICON + 4, y + 2, 10, 12, text("transfer_card.rule"))
            box.setMaxLength(if (itemOf(row.text) != null) MAX_TEXT else TransferSettings.MAX_RULE_LENGTH)
            box.setHint(text("transfer_card.rule.hint").withStyle(ChatFormatting.DARK_GRAY))
            box.value = row.text
            box.moveCursorToStart(false)
            box.setResponder { suggestions.typed() }
            val amount = ScrollableCountField(font, deleteX() - 3 - AMOUNT_W, y + 2, AMOUNT_W, 12, row.amount) { row.amount = it; commit() }
            amount.setValueBounds(1, maxAmount(FluidRules.isFluid(row.text)))
            add(box)
            add(amount) {
                trLines(when {
                    settings.mode != TransferMode.STOCK -> "transfer_card.batch.tip"
                    FluidRules.isFluid(row.text) -> "transfer_card.keep_fluid.tip"
                    itemOf(row.text) == null -> "transfer_card.keep_matching.tip"
                    else -> "transfer_card.keep.tip"
                })
            }
            now += Shown(row, box, amount)
        }
        shown = now
        fitRows()
        shown.forEach(::showName)

        val full = rows.size >= TransferSettings.MAX_RULES
        val addX = leftPos + (WIDTH - 2 * ADD_W - ADD_GAP) / 2
        add(ChoiceButton(addX, topPos + ADD_Y, ADD_W, 14, tr(if (full) "transfer_card.rules_full" else "transfer_card.add_rule")) {
            commit()
            addRow(Row("", TYPED_AMOUNT))
            relist()
        }.also { it.active = !full }) {
            trLines("transfer_card.add_rule.tip")
        }
        detect = add(ChoiceButton(addX + ADD_W + ADD_GAP, topPos + ADD_Y, ADD_W, 14, "") {
            // The server compares with the rules it was last sent.
            commit()
            waiting = 0
            detectPause = DetectRules.BUTTON_PAUSE_TICKS
            PlatformServices.clientNetworking.sendToServer(DetectRulesPayload(menu.containerId))
        }) {
            trLines(when {
                !menu.data.inNode -> "transfer_card.detect.in_hand.tip"
                settings.mode == TransferMode.STOCK -> "transfer_card.detect.stock.tip"
                else -> "transfer_card.detect.tip"
            })
        }
        fitDetect()
    }

    private fun fitDetect() {
        val button = detect ?: return
        button.text = tr(if (nothingNew) "transfer_card.detect.none" else "transfer_card.detect")
        button.active = menu.data.inNode && detectPause == 0 && !isWaiting && dropArea() != null
    }

    private fun toggleX() = list.x + ICON + 4

    private fun deleteX() = list.x + list.w - DELETE - 2

    /** A rule too long for its field shows its start, one for a fluid its end, which tells them apart. */
    private fun showName(line: Shown) {
        line.box.moveCursorToStart(false)
        if (FluidRules.isFluid(line.box.value)) line.box.moveCursorToEnd(false)
    }

    /** The amount comes and goes with the mode and with what is typed, the text gets the rest. */
    private fun fitRows() {
        for (s in shown) {
            val amountW = if (FluidRules.isFluid(s.box.value)) FLUID_AMOUNT_W else AMOUNT_W
            s.amount.visible = showsAmount(s.box.value)
            s.amount.setWidth(amountW)
            s.amount.setX(deleteX() - 3 - amountW)
            s.box.setX(toggleX() + if (counterpart(s.box.value) != null) TOGGLE + 3 else 0)
            s.box.setWidth((if (s.amount.visible) s.amount.x else deleteX()) - 3 - s.box.x)
            // A calculation that is not finished stays red.
            if (s.amount.number != null) s.amount.setTextColor(if (isOff(s.box.value) && focused !== s.amount) FADED else WHITE)
            s.box.setTextColor(when {
                focused === s.box -> WHITE
                matchesNothing(s.box.value) -> PROBLEM
                isOff(s.box.value) || notCrafted(s.box.value) -> FADED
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
        fitDetect()
        tr("transfer_card.ticks").let { label(graphics, it, WIDTH - PAD - 2 * STEP_W - TICKS_W - 8 - font.width(it), STRIP_Y + 4) }

        NineSlice.PANEL_INSET.draw(graphics, leftPos + LIST_X, topPos + LIST_Y, LIST_W, LIST_H)
        for (i in 0 until ROWS) {
            val y = list.y + i * ROW_H
            (if (i % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).draw(graphics, list.x, y, list.w, ROW_H)
            if (i < ROWS - 1) NineSlice.SEPARATOR.draw(graphics, list.x, y + ROW_H - 2, list.w, 3)
        }
        list.forEachShown { i, y -> drawRow(graphics, i, y, mouseX, mouseY) }
        if (rows.isEmpty()) {
            graphics.fill(list.x, list.y, list.x + list.w + 1, list.y + list.h, DIMMED)
            val text = when {
                settings.types.isEmpty() -> tr("transfer_card.no_types")
                settings.mode != TransferMode.EXTRACT -> tr("transfer_card.mode.${settings.mode.name.lowercase()}.no_rules")
                settings.types.size == TransferType.entries.size -> tr("transfer_card.mode.extract.no_rules")
                else -> tr("transfer_card.mode.extract.no_rules_type", settings.types.first().title.string.lowercase())
            }
            graphics.drawString(font, text, list.x + (list.w - font.width(text)) / 2, list.y + (list.h - font.lineHeight) / 2, WHITE)
        }
        list.drawBar(graphics, mouseX, mouseY)

        // A problem takes the place of the inventory's label.
        val labelX = AdvancedTransferCardMenu.INVENTORY_X - 1
        val labelY = INVENTORY_PANEL_Y + 4
        label(graphics, problem?.let { fit(it.title.string, 9 * 18) } ?: playerInventoryTitle.string, labelX, labelY, if (problem == null) LABEL_GRAY else PROBLEM)
        if (problem != null && mouseY in topPos + labelY - 1..topPos + labelY + 9 && mouseX in leftPos + labelX until leftPos + labelX + 9 * 18) {
            tooltip(problem.lines())
        }
        NineSlice.drawPlayerInventory(graphics, leftPos + AdvancedTransferCardMenu.INVENTORY_X - 1, topPos + AdvancedTransferCardMenu.INVENTORY_Y - 1)
    }

    private fun drawRow(graphics: GuiGraphicsExtractor, index: Int, y: Int, mouseX: Int, mouseY: Int) {
        val row = shown.getOrNull(index - list.first) ?: return
        val text = row.box.value.trim()
        val slotX = list.x + 2
        NineSlice.SLOT.draw(graphics, slotX, y, ICON, ICON)
        if (text.isNotEmpty() && drawIcon(graphics, text, slotX + 1, y + 1, 14) && (isOff(text) || notCrafted(text)) && focused !== row.box) {
            graphics.fill(slotX + 1, y + 1, slotX + ICON - 1, y + ICON - 1, if (isOff(text)) FADE_OFF else FADE)
        }
        val other = counterpart(text)
        val overToggle = other != null && overToggle(y, mouseX, mouseY)
        if (other != null) {
            (if (overToggle) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, toggleX(), y + 1, TOGGLE, TOGGLE)
            drawIcon(graphics, other, toggleX() + 2, y + 3, TOGGLE - 4)
            // It still works, but nothing in a line that is off may look on, nor may a type that is off.
            if ((isOff(text) || isOff(other)) && !overToggle) graphics.fill(toggleX() + 2, y + 3, toggleX() + TOGGLE - 2, y + TOGGLE - 1, FADE_OFF)
        }
        val hover = overDelete(y, mouseX, mouseY)
        (if (hover) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, deleteX(), y + 3, DELETE, DELETE)
        graphics.drawString(font, "x", deleteX() + (DELETE - font.width("x")) / 2 + 1, y + 4, WHITE)
        when {
            hover -> tooltip(trLines("transfer_card.delete_rule"))
            overToggle -> tooltip(
                if (FluidRules.isFluid(other)) trLines("transfer_card.to_fluid.tip", FluidRules.fluidOf(other)!!.let(FluidRules::nameOf))
                else trLines("transfer_card.to_bucket.tip", itemOf(other)!!.hoverName)
            )
            mouseX !in list.x until list.x + list.w || mouseY !in y until y + ROW_H || text.isEmpty() -> Unit
            focused === row.box -> Unit
            matchesNothing(text) -> tooltip(trLines("transfer_card.matches_nothing.tip", text))
            isOff(text) -> tooltip(trLines("transfer_card.rule_off.tip", text, TransferType.of(text).title))
            notCrafted(text) -> tooltip(trLines("transfer_card.not_crafted.tip", text))
            overIcon(y, mouseX, mouseY) -> tooltip(trLines("transfer_card.rule_icon.tip", itemOf(text)?.hoverName ?: FluidRules.fluidOf(text)?.let(FluidRules::nameOf) ?: text))
        }
    }

    /** What [text] stands for, false when it matches nothing that could be shown. */
    private fun drawIcon(graphics: GuiGraphicsExtractor, text: String, x: Int, y: Int, size: Int): Boolean {
        if (FluidRules.isFluid(text)) {
            val fluids = fluidsMatching(text)
            if (fluids.isEmpty()) return false
            PlatformServices.fluidRenderer.render(graphics, fluids[((Util.getMillis() / CYCLE_MS) % fluids.size).toInt()], x, y, size)
            return true
        }
        val icon = FilterRuleIcons.exampleStack(text, registries)
        if (icon.isEmpty) return false
        graphics.pose().pushMatrix()
        graphics.pose().translate(x.toFloat(), y.toFloat())
        graphics.pose().scale(size / 16f, size / 16f)
        graphics.renderItem(icon, 0, 0)
        graphics.pose().popMatrix()
        return true
    }

    private fun overToggle(y: Int, mx: Int, my: Int) = mx in toggleX() until toggleX() + TOGGLE && my in y + 1 until y + 1 + TOGGLE

    private fun overDelete(y: Int, mx: Int, my: Int) = mx in deleteX() until deleteX() + DELETE && my in y + 3 until y + 3 + DELETE

    private fun overIcon(y: Int, mx: Int, my: Int) = mx in list.x + 2 until list.x + 2 + ICON && my in y until y + ICON

    override fun covered(mouseX: Int, mouseY: Int) = suggestions.covers(mouseX, mouseY)

    override fun drawOver(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        // It would only flicker with the usual tick or two.
        if (waiting > SHOW_WAITING) {
            graphics.nextStratum()
            graphics.fill(leftPos, topPos, leftPos + WIDTH, topPos + TOP_H, DIMMED)
            graphics.fill(list.x, list.y, list.x + list.w + 1, list.y + list.h, COVERED)
            val text = tr("transfer_card.detect.wait")
            graphics.drawString(font, text, list.x + (list.w - font.width(text)) / 2, list.y + (list.h - font.lineHeight) / 2, WHITE)
        }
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

    /** Mouse buttons pressed while waiting. Letting go of them would still drop or place a held stack. */
    private val ignored = HashSet<Int>()

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        ignored.remove(event.buttonNum)
        if (isWaiting) return ignored.add(event.buttonNum)
        return suggestions.click(event.mouseX.toInt(), event.mouseY.toInt()) || scrolling { super.mouseClicked(event, doubleClick) }
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean =
        isWaiting || scrolling { super.mouseDragged(event, dragX, dragY) }

    override fun mouseReleased(event: MouseButtonEvent): Boolean = ignored.remove(event.buttonNum) || suggestions.release() || super.mouseReleased(event)

    private fun scrollAmount(line: Shown, mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean =
        if (FluidRules.isFluid(line.row.text)) line.amount.scrollFluid(mouseX, mouseY, scrollX, scrollY) else line.amount.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean =
        isWaiting || suggestions.scroll(mouseX.toInt(), mouseY.toInt(), scrollY) ||
            // The amounts lie in the list, which would take the wheel first.
            shown.any { it.amount.visible && scrollAmount(it, mouseX, mouseY, scrollX, scrollY) } ||
            scrolling { super.mouseScrolled(mouseX, mouseY, scrollX, scrollY) }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (!isWaiting) return pressed(event)
        // The server has the rules, so the screen can close without them.
        if (event.isEscape || minecraft.options.keyInventory.matches(event)) onClose()
        return true
    }

    override fun charTyped(event: CharacterEvent): Boolean = isWaiting || super.charTyped(event)

    private fun pressed(event: KeyEvent): Boolean =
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
            index != null && overToggle(y, mx, my) && counterpart(rows[index].text) != null -> {
                commit()
                val row = rows[index]
                val other = counterpart(row.text)!!
                fill(row, other, convert(row.amount, FluidRules.isFluid(other)))
                relist()
            }
            held.isEmpty -> return false
            index != null && overIcon(y, mx, my) -> {
                commit()
                fill(rows[index], FilterRule.format(held, registries), held.count)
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
