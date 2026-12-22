package alsderda.advancednodes.client

import alsderda.advancednodes.craft.CraftProblems
import alsderda.advancednodes.card.AdvancedTransferCardMenu
import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.network.SetTransferCardPayload
import damien.nodeworks.compat.buttonNum
import damien.nodeworks.compat.hasControlDownCompat
import damien.nodeworks.compat.hasShiftDownCompat
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderItem
import damien.nodeworks.compat.renderItemDecorations
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.ChannelPickerWidget
import damien.nodeworks.screen.widget.FacePickerWidget
import damien.nodeworks.screen.widget.ScrollableCountField
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate

/**
 * Settings of an Advanced Transfer Card: the mode, where missing items come from, nine item
 * slots with an amount each, and the channel, block side and interval. The item slots only
 * show items: click with one in hand or shift-click it below to add it, click it to edit
 * its amount, right-click to take it off.
 */
class AdvancedTransferCardScreen(menu: AdvancedTransferCardMenu, inventory: Inventory, title: Component) :
    AnScreen<AdvancedTransferCardMenu>(menu, inventory, title, WIDTH, HEIGHT) {

    companion object {
        private const val WIDTH = 178
        private const val HEIGHT = AdvancedTransferCardMenu.INVENTORY_Y + 4 * 18 + 4 + 7
        private const val PAD = 7
        private const val MODE_Y = 24
        private const val MODE_W = 54
        private const val SOURCE_Y = 43
        private const val ITEMS_Y = 63
        private const val ROW_Y = 87
        private const val ROW2_Y = 107
        private const val STATUS_Y = 128
    }

    private var settings = menu.data.settings
    private var channel = menu.data.channel
    private val problem: String? = menu.data.problem?.string
    private var selected = settings.entries.firstOrNull()?.slot ?: -1
    private var amountField: ScrollableCountField? = null

    private val usesAmounts get() = settings.mode == TransferMode.STOCK || (settings.mode == TransferMode.INSERT && settings.craft)

    private fun change(next: TransferSettings) {
        if (next == settings) return
        settings = next
        send()
    }

    private fun send() = PlatformServices.clientNetworking.sendToServer(SetTransferCardPayload(menu.containerId, settings, channel))

    private fun entry(slot: Int) = settings.entries.firstOrNull { it.slot == slot }

    private fun put(slot: Int, entry: TransferSettings.Entry?) =
        change(settings.copy(entries = (settings.entries.filter { it.slot != slot } + listOfNotNull(entry)).sortedBy { it.slot }))

    override fun build() {
        TransferMode.entries.forEachIndexed { i, mode ->
            add(ChoiceButton(leftPos + PAD + i * (MODE_W + 1), topPos + MODE_Y, MODE_W, 16, mode.title, settings.mode == mode) {
                change(settings.copy(mode = mode))
                rebuild()
            }) {
                when (mode) {
                    TransferMode.INSERT -> listOf("Insert", "Network to block, as much as fits")
                    TransferMode.EXTRACT -> listOf("Extract", "Block to network")
                    TransferMode.STOCK -> listOf("Stock", "Keep an amount of each item in the block")
                }
            }
        }
        if (settings.mode != TransferMode.EXTRACT) {
            add(ChoiceButton(leftPos + PAD, topPos + SOURCE_Y, 3 * MODE_W + 2, 16, if (settings.craft) "Storage, craft what is missing" else "Only from storage", settings.craft) {
                change(settings.copy(craft = !settings.craft))
                rebuild()
            }) {
                if (settings.craft) listOf("Requests crafts", "Items missing in storage are ordered", "from the network's Crafting CPUs. Click to change.")
                else listOf("Uses items from storage", "Click to also request crafts for missing items.")
            }
        }

        val color = (ChannelFilter.fromNbtInt(channel) as? ChannelFilter.Color)?.color
        add(ChannelPickerWidget(leftPos + PAD + 46, topPos + ROW_Y, color ?: DyeColor.WHITE, canBeNone = true, initialIsNone = color == null,
            tooltipPrefix = "Storage Cards to use") { picked ->
            channel = (picked?.let { ChannelFilter.Color(it) } ?: ChannelFilter.All).toNbtInt()
            send()
        })
        add(FacePickerWidget(leftPos + PAD + 118, topPos + ROW_Y, settings.face) { change(settings.copy(face = it)) }) {
            listOf("Block side: ${settings.face?.displayName ?: "the one the card touches"}", "Click to change")
        }
        add(ScrollableCountField(font, leftPos + PAD + 34, topPos + ROW2_Y, 28, 14, settings.interval) { change(settings.copy(interval = it)) }.also {
            it.setValueBounds(1, TransferSettings.MAX_INTERVAL)
        }) { listOf("Ticks between runs", "An idle card waits up to four times as long") }

        amountField = null
        val chosen = entry(selected)
        if (usesAmounts && chosen != null) {
            amountField = add(ScrollableCountField(font, leftPos + PAD + 132, topPos + ROW2_Y, 32, 14, chosen.amount) { n ->
                entry(selected)?.let { put(selected, it.copy(amount = n)) }
            }.also { it.setValueBounds(1, TransferSettings.MAX_AMOUNT) }) {
                listOf(if (settings.mode == TransferMode.STOCK) "Keep this many in the block" else "Craft this many at a time", "Scroll to change, Shift 10, Ctrl 64")
            }
        }
    }

    private fun rebuild() = rebuildWidgets()

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (settings.mode == TransferMode.EXTRACT) {
            label(graphics, if (settings.entries.isEmpty()) "Extracts everything" else "Extracts only these items:", PAD + 1, SOURCE_Y + 5)
        }
        NineSlice.drawSlotGrid(graphics, leftPos + PAD, topPos + ITEMS_Y, TransferSettings.SLOTS, 1)
        for (e in settings.entries) {
            val x = leftPos + PAD + e.slot * 18 + 1
            val y = topPos + ITEMS_Y + 1
            val stack = e.item.create()
            graphics.renderItem(stack, x, y)
            if (usesAmounts) graphics.renderItemDecorations(font, stack, x, y, if (e.amount >= 1000) "${e.amount / 1000}k" else e.amount.toString())
        }
        if (usesAmounts && entry(selected) != null) outline(graphics, leftPos + PAD + selected * 18, topPos + ITEMS_Y)
        slotAt(mouseX, mouseY)?.let { slot ->
            val x = leftPos + PAD + slot * 18 + 1
            graphics.fill(x, topPos + ITEMS_Y + 1, x + 16, topPos + ITEMS_Y + 17, 0x40FFFFFF)
            val e = entry(slot)
            if (e == null) tooltip(listOf("Item slot", "Click with an item, or shift-click one below"))
            else tooltip(listOfNotNull(
                (if (usesAmounts) "${e.amount} × " else "") + e.item.create().hoverName.string,
                if (usesAmounts) "Click to edit the amount, scroll to change it" else null,
                "Right-click to remove",
            ))
        }
        label(graphics, "Channel", PAD + 1, ROW_Y + 5)
        label(graphics, "Block side", PAD + 66, ROW_Y + 5)
        label(graphics, "Every", PAD + 1, ROW2_Y + 4)
        label(graphics, "ticks", PAD + 66, ROW2_Y + 4)
        if (amountField != null) label(graphics, if (settings.mode == TransferMode.STOCK) "Keep" else "Craft", PAD + 100, ROW2_Y + 4)
        status()?.let { (text, color) ->
            label(graphics, fit(CraftProblems.title(text), WIDTH - 2 * PAD - 2), PAD + 1, STATUS_Y, color)
            if (mouseY in topPos + STATUS_Y - 1..topPos + STATUS_Y + 9 && mouseX in leftPos + PAD until leftPos + WIDTH - PAD) tooltip(CraftProblems.lines(text))
        }
        NineSlice.drawPlayerInventory(graphics, leftPos + AdvancedTransferCardMenu.INVENTORY_X - 1, topPos + AdvancedTransferCardMenu.INVENTORY_Y - 1)
    }

    private fun status(): Pair<String, Int>? = when {
        problem != null -> problem to PROBLEM
        settings.mode != TransferMode.EXTRACT && settings.entries.isEmpty() -> "Moves nothing until items are set" to LABEL_GRAY
        else -> null
    }

    private fun outline(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
        val c = 0xFF7A86FF.toInt()
        graphics.fill(x, y, x + 18, y + 1, c)
        graphics.fill(x, y + 17, x + 18, y + 18, c)
        graphics.fill(x, y, x + 1, y + 18, c)
        graphics.fill(x + 17, y, x + 18, y + 18, c)
    }

    private fun slotAt(mx: Int, my: Int): Int? {
        val x = mx - leftPos - PAD
        val y = my - topPos - ITEMS_Y
        return if (y in 0 until 18 && x in 0 until TransferSettings.SLOTS * 18) x / 18 else null
    }

    private fun set(slot: Int, stack: ItemStack) {
        val item = ItemStackTemplate.fromNonEmptyStack(stack.copyWithCount(1))
        // The same item twice would be served twice.
        settings.entries.firstOrNull { it.item == item }?.let { selected = it.slot; rebuild(); return }
        put(slot, TransferSettings.Entry(slot, item, stack.count))
        selected = slot
        rebuild()
    }

    override fun panelClicked(event: MouseButtonEvent): Boolean {
        // Shift-clicking an item below adds it to the first free slot, the item stays where it is.
        val below = hoveredSlot
        if (hasShiftDownCompat() && below != null) {
            val free = (0 until TransferSettings.SLOTS).firstOrNull { entry(it) == null }
            if (below.hasItem() && free != null) set(free, below.item)
            return true
        }
        val slot = slotAt(event.mouseX.toInt(), event.mouseY.toInt()) ?: return false
        click()
        val carried = menu.carried
        when {
            !carried.isEmpty -> set(slot, if (event.buttonNum == 1) carried.copyWithCount(1) else carried)
            event.buttonNum == 1 -> { put(slot, null); rebuild() }
            entry(slot) != null -> { selected = slot; rebuild() }
        }
        return true
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        val e = slotAt(mouseX.toInt(), mouseY.toInt())?.let { entry(it) }
        if (e == null || !usesAmounts) return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        val step = if (hasControlDownCompat()) 64 else if (hasShiftDownCompat()) 10 else 1
        val amount = (e.amount + if (scrollY > 0) step else -step).coerceIn(1, TransferSettings.MAX_AMOUNT)
        if (e.slot == selected) amountField?.setCurrentValue(amount)
        put(e.slot, e.copy(amount = amount))
        return true
    }
}
