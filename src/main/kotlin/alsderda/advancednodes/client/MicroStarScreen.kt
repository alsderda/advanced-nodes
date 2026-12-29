package alsderda.advancednodes.client

import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.network.SetStarPayload
import alsderda.advancednodes.star.MicroStarMenu
import alsderda.advancednodes.star.StarLimit
import alsderda.advancednodes.star.StarPull
import alsderda.advancednodes.star.StarRules
import alsderda.advancednodes.star.StarSettings
import alsderda.advancednodes.star.StarView
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
import damien.nodeworks.card.StorageCard.Companion.FilterMode
import damien.nodeworks.card.StorageCard.Companion.NbtFilter
import damien.nodeworks.compat.drawString
import damien.nodeworks.compat.hasShiftDownCompat
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderItem
import damien.nodeworks.platform.FluidStacks
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.ShortCount
import damien.nodeworks.screen.widget.ChannelPickerWidget
import damien.nodeworks.screen.widget.FilterRuleEditor
import damien.nodeworks.screen.widget.FilterRuleList
import damien.nodeworks.screen.widget.ScrollableCountField
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.renderer.Rect2i
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import java.text.NumberFormat

/** What a Micro Star Storage holds and costs, the slot for Nether Stars, and beside it the settings a Storage Card would have. */
class MicroStarScreen(menu: MicroStarMenu, inventory: Inventory, title: Component) :
    AnScreen<MicroStarMenu>(menu, inventory, title, WIDTH, HEIGHT) {

    companion object {
        private const val INFO_W = 176
        private const val INFO_H = 112
        private const val PAD = 4
        private const val GAP = 2
        private const val INVENTORY_PANEL_Y = INFO_H + GAP
        private const val HEIGHT = INVENTORY_PANEL_Y + 94

        // The info panel. The first two lines end where the star slot starts.
        private const val PANEL_Y = 23
        private const val PANEL_H = INFO_H - PANEL_Y - PAD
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

        private const val SETTINGS_X = INFO_W + GAP
        private const val SETTINGS_W = 172
        private const val WIDTH = SETTINGS_X + SETTINGS_W
        private const val LEFT = SETTINGS_X + 8
        private const val RIGHT = WIDTH - 8
        private const val KIND_Y = 25
        private const val LIMIT_Y = 44
        private const val PRIORITY_Y = 63
        private const val PULL_Y = 82
        private const val FILTER_Y = 101
        private const val RULES_Y = 120
        private const val ROWS = 3
        private const val BUTTON_H = 16
        private const val PAIR_W = 42
        private const val STEP = 14
        private const val FIELD_W = 30
        private const val MODE_W = 56
        private const val DATA_W = 60
        private const val PULL_W = 60
        private const val EDITOR_W = 220

        /** Ticks to wait for the server to have the last change, until then it still sends older settings. */
        private const val ECHO_TICKS = 40

        private const val GOOD = 0xFF80FF80.toInt()
        private const val WARNING = 0xFFFFD060.toInt()
        private const val BAR_BACK = 0xFF101010.toInt()
        private const val BAR_FULL = 0xFFE0A020.toInt()
        private const val STAR_SHADE = 0xA01A1A1A.toInt()
    }

    private val star = ItemStack(Items.NETHER_STAR)
    private val view: StarView get() = menu.view
    private var settings = menu.settings
    private var wait = 0

    /** The rules as [rules] has them. It doesn't take over others while one is open in its editor. */
    private var listed = settings.rules

    private val rules = FilterRuleList(font, ROWS, StarSettings.MAX_RULES, StarSettings.MAX_RULE_LENGTH, settings.rules,
        emptyText = { tr("star.no_rules.${settings.mode.name.lowercase()}") }) {
        change(settings.copy(rules = StarRules.merge(settings.rules, listed, it).take(StarSettings.MAX_RULES)))
        listed = it
    }

    private fun listRules() {
        if (rules.editor.isOpen) return
        rules.sync(settings.rules)
        listed = settings.rules
    }

    /** [key] of the texts, or what it is for fluids. */
    private fun kind(key: String) = if (settings.fluids) "$key.fluids" else key

    /** The buttons for items and for fluids. */
    private val kinds = ArrayList<ChoiceButton>()

    private val limits = ArrayList<Pair<StarLimit, ChoiceButton>>()

    private fun canLimit(limit: StarLimit) = limit == settings.limit || StarRules.canLimit(limit, view.count, view.used, view.stars, settings.fluids)

    /** The server doesn't change what a button is for while it is locked. */
    private fun lockButtons() {
        kinds.forEach { it.active = it.selected || view.used == 0 }
        limits.forEach { (limit, button) -> button.active = canLimit(limit) }
    }

    private fun slotsEach(fluids: Boolean = settings.fluids, limit: StarLimit = settings.limit) = StarRules.slotsEach(fluids, limit)

    private fun change(next: StarSettings) {
        if (next == settings) return
        PlatformServices.clientNetworking.sendToServer(SetStarPayload(menu.containerId, settings, next))
        settings = next
        wait = ECHO_TICKS
    }

    override fun containerTick() {
        super.containerTick()
        lockButtons()
        if (wait > 0) wait--
        else if (settings != menu.settings) {
            settings = menu.settings
            rebuildWidgets()
        }
        listRules()
    }

    // ---- Layout ----

    override fun build() {
        kinds.clear()
        listOf(true, false).forEachIndexed { i, fluids ->
            val name = if (fluids) "fluids" else "items"
            kinds += add(pairButton(i, KIND_Y, tr("star.kind.$name"), settings.fluids == fluids) { change(settings.copy(fluids = fluids)) }) {
                trLines("star.kind.$name.tip", slotsEach(fluids = fluids)) + if (view.used > 0) listOf(tr("star.kind.locked.tip")) else emptyList()
            }
        }
        limits.clear()
        StarLimit.entries.reversed().forEachIndexed { i, limit ->
            val name = limit.name.lowercase()
            limits += limit to add(pairButton(i, LIMIT_Y, tr("star.limit.$name"), settings.limit == limit) { change(settings.copy(limit = limit)) }) {
                trLines(kind("star.limit.$name.tip"), exact(limit.max), slotsEach(limit = limit)) + when {
                    canLimit(limit) -> emptyList()
                    view.count > limit.max -> listOf(tr("star.limit.locked.tip"))
                    else -> listOf(tr("star.limit.slots.tip", view.used * slotsEach(limit = limit)))
                }
            }
        }
        lockButtons()

        val fieldX = LEFT + font.width(tr("star.priority")) + 6 + STEP + 2
        val priority = add(ScrollableCountField(font, leftPos + fieldX, topPos + PRIORITY_Y + 1, FIELD_W, STEP, settings.priority) { change(settings.copy(priority = it)) }) { trLines("star.priority.tip") }
        priority.setValueBounds(0, StarSettings.MAX_PRIORITY)
        fun step(by: Int) = priority.setCurrentValue(priority.currentValue + if (hasShiftDownCompat()) 10 * by else by)
        add(ChoiceButton(leftPos + fieldX - 2 - STEP, topPos + PRIORITY_Y + 1, STEP, STEP, "-") { step(-1) })
        add(ChoiceButton(leftPos + fieldX + FIELD_W + 2, topPos + PRIORITY_Y + 1, STEP, STEP, "+") { step(1) })

        add(ChannelPickerWidget(leftPos + RIGHT - ChannelPickerWidget.SWATCH, topPos + PRIORITY_Y, settings.channel, tooltipPrefix = tr("star.channel")) { color ->
            if (color != null) change(settings.copy(channel = color))
        })

        val pull = settings.pull.name.lowercase()
        add(ChoiceButton(leftPos + RIGHT - PULL_W, topPos + PULL_Y, PULL_W, BUTTON_H, tr("star.pull.$pull"), settings.pull != StarPull.OFF, GOOD) {
            click()
            change(settings.copy(pull = settings.pull.next))
            rebuildWidgets()
        }) {
            trLines("star.pull.$pull.tip") +
                (if (settings.pull.listed && settings.mode == FilterMode.DENY) listOf(tr("star.pull.no_whitelist.tip")) else emptyList()) +
                (if (settings.pull != StarPull.OFF) trLines("star.pull.from.tip") else emptyList())
        }

        // Fluids are only told apart by the rules.
        if (!settings.fluids) {
            val data = settings.data.name.lowercase()
            add(ChoiceButton(leftPos + RIGHT - DATA_W, topPos + FILTER_Y, DATA_W, BUTTON_H, tr("star.data.$data")) {
                click()
                change(settings.copy(data = NbtFilter.entries[(settings.data.ordinal + 1) % NbtFilter.entries.size]))
                rebuildWidgets()
            }) { trLines("star.data.$data.tip") }
        }
        val mode = settings.mode.name.lowercase()
        val modeEnd = if (settings.fluids) RIGHT else RIGHT - DATA_W - 2
        add(ChoiceButton(leftPos + modeEnd - MODE_W, topPos + FILTER_Y, MODE_W, BUTTON_H, tr("star.mode.$mode")) {
            click()
            change(settings.copy(mode = if (settings.mode == FilterMode.ALLOW) FilterMode.DENY else FilterMode.ALLOW))
            rebuildWidgets()
        }) { trLines("star.mode.$mode.tip") }

        rules.place(leftPos + SETTINGS_X + PAD, topPos + RULES_Y, SETTINGS_W - 2 * PAD)
        rules.editor.place(leftPos + (WIDTH - EDITOR_W) / 2, topPos + (HEIGHT - FilterRuleEditor.HEIGHT) / 2, EDITOR_W, leftPos, topPos, WIDTH, HEIGHT)
    }

    /** One of two buttons in a row, the [index]th from the right. */
    private fun pairButton(index: Int, y: Int, text: String, selected: Boolean, choose: () -> Unit) =
        ChoiceButton(leftPos + RIGHT - (index + 1) * PAIR_W - index, topPos + y, PAIR_W, BUTTON_H, text, selected, GOOD) {
            click()
            choose()
            rebuildWidgets()
        }

    // ---- Drawing ----

    override fun drawFrame(graphics: GuiGraphicsExtractor) {
        NineSlice.WINDOW_FRAME.draw(graphics, leftPos, topPos, INFO_W, INFO_H)
        NineSlice.WINDOW_FRAME.draw(graphics, leftPos, topPos + INVENTORY_PANEL_Y, INFO_W, HEIGHT - INVENTORY_PANEL_Y)
        NineSlice.WINDOW_FRAME.draw(graphics, leftPos + SETTINGS_X, topPos, SETTINGS_W, HEIGHT)
    }

    override fun drawTitle(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        NineSlice.drawTitleBar(graphics, font, title, leftPos, topPos, INFO_W, TITLE_H)
        NineSlice.drawTitleBar(graphics, font, Component.literal(tr("star.settings")), leftPos + SETTINGS_X, topPos, SETTINGS_W, TITLE_H)
    }

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        NineSlice.PANEL_INSET.draw(graphics, leftPos + PAD, topPos + PANEL_Y, INFO_W - 2 * PAD, PANEL_H)
        drawStarSlot(graphics, mouseX, mouseY)

        val slots = StarRules.slots(view.stars)
        val inUse = view.used * slotsEach()
        val full = inUse + slotsEach() > slots
        line(graphics, "star.slots", "$inUse / $slots", SLOTS_Y, SHORT_END, mouseX, mouseY, if (full) WARNING else WHITE) {
            trLines(kind("star.slots.tip"), inUse, slots, slotsEach(), StarRules.MAX_SLOTS)
        }
        drawLargest(graphics, mouseX, mouseY)
        line(graphics, "star.cost", tr("star.cost.value", exact(view.cost)), COST_Y, VALUE_END, mouseX, mouseY) { trLines(kind("star.cost.tip")) }
        line(graphics, "star.energy", "${ShortCount.of(view.energy)} / ${ShortCount.of(view.capacity)}", ENERGY_Y, VALUE_END, mouseX, mouseY, height = BAR_Y + BAR_H - ENERGY_Y) {
            trLines("star.energy.tip", exact(view.energy), exact(view.capacity))
        }
        val barX = leftPos + LABEL_X
        val barY = topPos + BAR_Y
        val barW = VALUE_END - LABEL_X
        graphics.fill(barX, barY, barX + barW, barY + BAR_H, BAR_BACK)
        if (view.capacity > 0) graphics.fill(barX, barY, barX + (barW * (view.energy.toDouble() / view.capacity)).toInt(), barY + BAR_H, BAR_FULL)

        val (status, color) = when {
            !view.running -> "star.status.off" to PROBLEM
            slots < slotsEach() -> "star.status.no_slots" to WARNING
            settings.takesNothing -> (if (settings.pull.more) "star.status.only_more" else "star.status.takes_nothing") to WARNING
            full -> "star.status.full" to WARNING
            else -> "star.status.running" to GOOD
        }
        line(graphics, status, "", STATUS_Y, VALUE_END, mouseX, mouseY, labelColor = color) {
            trLines("$status.tip", if (view.running) slotsEach() else exact(StarRules.restartAt(view.cost)))
        }

        label(graphics, tr("star.kind"), LEFT, KIND_Y + 4)
        label(graphics, tr("star.limit"), LEFT, LIMIT_Y + 4)
        label(graphics, tr("star.priority"), LEFT, PRIORITY_Y + 4)
        label(graphics, tr("star.pull"), LEFT, PULL_Y + 4)
        label(graphics, tr("star.filter"), LEFT, FILTER_Y + 4)
        rules.render(graphics, mouseX, mouseY)

        label(graphics, playerInventoryTitle.string, MicroStarMenu.INVENTORY_X - 1, INVENTORY_PANEL_Y + 4)
        NineSlice.drawPlayerInventory(graphics, leftPos + MicroStarMenu.INVENTORY_X - 1, topPos + MicroStarMenu.INVENTORY_Y - 1, 4)
    }

    /** One line of the info panel, with a tooltip. */
    private fun line(
        graphics: GuiGraphicsExtractor, key: String, value: String, y: Int, end: Int, mouseX: Int, mouseY: Int,
        color: Int = WHITE, labelColor: Int = LABEL_GRAY, height: Int = font.lineHeight, tip: () -> List<String>,
    ) {
        label(graphics, tr(key), LABEL_X, y, labelColor)
        label(graphics, value, end - font.width(value), y, color)
        if (!covered(mouseX, mouseY) && mouseX - leftPos in LABEL_X until end && mouseY - topPos in y - 1..y + height) tooltip(tip())
    }

    private fun drawLargest(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val fluid = view.fluid.takeIf { !it.isEmpty }?.let { FluidStacks.idOf(it.toStack(1)) }
        val nothing = fluid == null && view.item.isEmpty
        val value = if (nothing) tr("star.nothing") else tr(kind("star.largest.value"), ShortCount.of(view.count))
        line(graphics, kind("star.largest"), value, LARGEST_Y, VALUE_END, mouseX, mouseY) {
            if (nothing) trLines("star.largest.none.tip")
            else trLines(kind("star.largest.tip"), fluid?.let(FluidRules::nameOf) ?: view.item.toStack(1).hoverName, exact(view.count))
        }
        if (nothing) return
        val x = leftPos + VALUE_END - font.width(value) - 19
        val y = topPos + LARGEST_Y - 4
        if (fluid != null) PlatformServices.fluidRenderer.render(graphics, fluid, x, y, 16) else graphics.renderItem(view.item.toStack(1), x, y)
    }

    private fun drawStarSlot(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val x = leftPos + MicroStarMenu.STAR_X
        val y = topPos + MicroStarMenu.STAR_Y
        NineSlice.SLOT.draw(graphics, x - 1, y - 1, 18, 18)
        if (!menu.getSlot(0).hasItem()) {
            graphics.renderItem(star, x, y)
            graphics.nextStratum()
            graphics.fill(x, y, x + 16, y + 16, STAR_SHADE)
        }
        if (!covered(mouseX, mouseY) && menu.carried.isEmpty && mouseX in x until x + 16 && mouseY in y until y + 16) {
            val left = StarRules.MAX_STARS - view.stars
            tooltip(if (left > 0) trLines("star.input.tip", left) else trLines("star.input.full.tip", StarRules.MAX_SLOTS))
        }
    }

    private fun exact(number: Long): String = NumberFormat.getIntegerInstance().format(number)

    // ---- The rules, which open in a menu over the whole window ----

    /** Where JEI may drop an item or fluid, null when the list is full. */
    fun dropArea(): Rect2i? = rules.dropArea()?.let { (x, y, w, h) -> Rect2i(x, y, w, h) }

    /** Adds a rule for [stack], or for the fluid in it when this is for fluids. */
    fun drop(stack: ItemStack) {
        if (!settings.fluids) rules.drop(stack) else PlatformServices.storage.fluidHeldBy(stack)?.let { dropFluid(it.fluidId) }
    }

    fun dropFluid(fluid: String) {
        if (rules.editor.isOpen) return rules.editor.setFluid(fluid)
        val rule = FluidRules.rule(fluid)
        if (rule in settings.rules || rule.length > StarSettings.MAX_RULE_LENGTH || settings.rules.size >= StarSettings.MAX_RULES) return
        change(settings.copy(rules = settings.rules + rule))
        listRules()
    }

    /** A click with an item on the list or the open menu, which would take it as an item. */
    private fun dropsFluid(event: MouseButtonEvent): Boolean {
        if (!settings.fluids || menu.carried.isEmpty || dropArea()?.contains(event.x().toInt(), event.y().toInt()) != true) return false
        drop(menu.carried)
        return true
    }

    override fun covered(mouseX: Int, mouseY: Int) = rules.editor.covers(mouseX, mouseY)

    /** Where the mouse is, also while what is covered is told it is elsewhere. */
    private var pointerX = 0
    private var pointerY = 0

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        pointerX = mouseX
        pointerY = mouseY
        super.extractRenderState(graphics, mouseX, mouseY, partialTick)
    }

    override fun extractCarriedItem(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        rules.editor.render(graphics, pointerX, pointerY)
        graphics.nextStratum()
        super.extractCarriedItem(graphics, mouseX, mouseY)
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean =
        (rules.editor.isOpen && (dropsFluid(event) || rules.mouseClicked(event, doubleClick, menu.carried))) || super.mouseClicked(event, doubleClick)

    override fun panelClicked(event: MouseButtonEvent): Boolean =
        (dropsFluid(event) || rules.mouseClicked(event, false, menu.carried)).also { if (it) setFocused(null) }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean =
        rules.mouseDragged(event, dragX, dragY) || super.mouseDragged(event, dragX, dragY)

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        rules.mouseReleased()
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean =
        rules.mouseScrolled(mouseX, mouseY, scrollY) || super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

    override fun keyPressed(event: KeyEvent): Boolean = rules.keyPressed(event) || super.keyPressed(event)

    override fun charTyped(event: CharacterEvent): Boolean = rules.charTyped(event) || super.charTyped(event)
}
