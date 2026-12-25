package alsderda.advancednodes.client

import alsderda.advancednodes.network.CardPanelPayload
import alsderda.advancednodes.network.StoreCardPayload
import alsderda.advancednodes.network.TakeCardPayload
import alsderda.advancednodes.text
import alsderda.advancednodes.tool.CardPanel
import alsderda.advancednodes.tr
import damien.nodeworks.card.NodeCard
import damien.nodeworks.compat.drawString
import damien.nodeworks.compat.drawWordWrap
import damien.nodeworks.compat.renderComponentTooltip
import damien.nodeworks.compat.renderItem
import damien.nodeworks.compat.renderItemDecorations
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.NodeSideScreenHandler
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.renderer.Rect2i
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack

/** The panel of the network's cards at the right of Nodeworks' node screen, driven by `NodeSideScreenMixin`. */
object CardPanelClient {
    private const val WIDTH = 112
    private const val HEIGHT = 166
    private const val GAP = 4
    private const val WINDOW_W = 176
    private const val PAD = 7
    private const val TITLE_H = 20
    private const val SLOT = 18
    private const val COLUMNS = 5
    private const val ROWS = 5
    private const val HOVER = 0x80FFFFFF.toInt()
    private const val GRAY = 0xFFAAAAAA.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val PROBLEM = 0xFFFF8866.toInt()
    private const val FOOTER = 0xFF2B2B2B.toInt()
    private const val DROP = 0x305BD96B

    private var received: CardPanelPayload? = null
    /** The kind of card whose versions are listed, null while all kinds are. */
    private var kind: Item? = null
    private var openFor = -1
    private val list = ScrollPane(SLOT)

    fun receive(payload: CardPanelPayload) {
        received = payload
    }

    fun leftWorld() {
        received = null
        kind = null
        openFor = -1
        pressed = null
    }

    private fun view(menu: NodeSideScreenHandler): CardPanel.View? {
        if (menu.containerId != openFor) {
            openFor = menu.containerId
            kind = null
        }
        return received?.takeIf { it.containerId == menu.containerId }?.view
    }

    private fun font() = Minecraft.getInstance().font

    /** The versions of the listed kind. Back to all kinds once there are none. */
    private fun versions(view: CardPanel.View): List<CardPanel.Entry>? {
        val shown = kind ?: return null
        return view.cards.filter { it.card.item().value() === shown }.ifEmpty { kind = null; null }
    }

    private fun kinds(view: CardPanel.View): List<List<CardPanel.Entry>> = view.cards.groupBy { it.card.item().value() }.values.toList()

    fun area(menu: NodeSideScreenHandler, left: Int, top: Int): Rect2i? = if (view(menu) == null) null else Rect2i(left + WINDOW_W + GAP, top, WIDTH, HEIGHT)

    /** Where the node window starts on a screen of [width], further left when the panel needs the room. */
    fun windowLeft(menu: NodeSideScreenHandler, width: Int): Int {
        val centered = (width - WINDOW_W) / 2
        return if (view(menu) == null) centered else minOf(centered, width - WINDOW_W - GAP - WIDTH).coerceAtLeast(0)
    }

    private fun Rect2i.kindAt(kinds: List<List<CardPanel.Entry>>, mx: Int, my: Int): List<CardPanel.Entry>? =
        kinds.withIndex().firstOrNull { (i, _) -> mx in kindX(i) until kindX(i) + SLOT && my in kindY(i) until kindY(i) + SLOT }?.value

    private fun Rect2i.kindX(i: Int) = x + (WIDTH - COLUMNS * SLOT) / 2 + i % COLUMNS * SLOT
    private fun Rect2i.kindY(i: Int) = y + TITLE_H + 5 + i / COLUMNS * SLOT

    private fun place(area: Rect2i, rows: Int) {
        list.place(area.x + PAD, area.y + TITLE_H + 5, WIDTH - 2 * PAD, ROWS)
        list.rows = rows
    }

    fun draw(graphics: GuiGraphicsExtractor, menu: NodeSideScreenHandler, left: Int, top: Int, mx: Int, my: Int) {
        val view = view(menu) ?: return
        val area = area(menu, left, top) ?: return
        val versions = versions(view)
        NineSlice.WINDOW_FRAME.draw(graphics, area.x, area.y, WIDTH, HEIGHT)
        val title = if (versions == null) text("cards.title") else Component.literal("< ").append(ItemStack(kind!!).hoverName)
        NineSlice.drawTitleBar(graphics, font(), Component.literal(font().fit(title.string, WIDTH - 2 * PAD)), area.x, area.y, WIDTH, TITLE_H)
        graphics.nextStratum()

        val carrying = menu.carried.item is NodeCard
        when {
            view.problem.isNotEmpty() -> wrapped(graphics, tr("tool.problem.${view.problem}"), area, TITLE_H + 6, PROBLEM)
            versions != null -> drawVersions(graphics, area, versions, mx, my)
            view.cards.isEmpty() -> wrapped(graphics, tr("cards.none"), area, TITLE_H + 6, GRAY)
            else -> for ((i, entries) in kinds(view).withIndex()) {
                val x = area.kindX(i)
                val y = area.kindY(i)
                NineSlice.SLOT.draw(graphics, x, y, SLOT, SLOT)
                val icon = ItemStack(entries[0].card.item())
                graphics.renderItem(icon, x + 1, y + 1)
                graphics.renderItemDecorations(font(), icon, x + 1, y + 1, countText(entries.sumOf { it.stored }))
                if (!carrying && mx in x until x + SLOT && my in y until y + SLOT) graphics.fill(x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, HOVER)
            }
        }
        if (view.problem.isEmpty()) {
            val message = view.message ?: text("cards.drop").takeIf { versions == null }
            if (message != null) {
                // On the bottom of the panel, however many lines it takes.
                val top = area.y + HEIGHT - PAD + 1 - font().split(message, WIDTH - 2 * PAD).size * font().lineHeight
                graphics.fill(area.x + 3, top - 3, area.x + WIDTH - 3, area.y + HEIGHT - 3, FOOTER)
                graphics.drawWordWrap(font(), message, area.x + PAD, top, WIDTH - 2 * PAD, GRAY)
            }
            if (carrying && area.contains(mx, my)) {
                graphics.nextStratum()
                graphics.fill(area.x + 3, area.y + TITLE_H, area.x + WIDTH - 3, area.y + HEIGHT - 3, DROP)
            }
        }
    }

    private fun wrapped(graphics: GuiGraphicsExtractor, text: String, area: Rect2i, y: Int, color: Int) =
        graphics.drawWordWrap(font(), Component.literal(text), area.x + PAD, area.y + y, WIDTH - 2 * PAD, color)

    /** A plus for what is only crafted, as nothing is stored. */
    private fun countText(count: Long): String = when {
        count == 0L -> "+"
        count >= 1000 -> "${count / 1000}k"
        else -> count.toString()
    }

    private fun drawVersions(graphics: GuiGraphicsExtractor, area: Rect2i, versions: List<CardPanel.Entry>, mx: Int, my: Int) {
        place(area, versions.size)
        val hovered = list.rowAt(mx, my)
        list.forEachShown { i, y ->
            val entry = versions[i]
            (if (i == hovered) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).draw(graphics, list.x, y, list.w, SLOT)
            val icon = entry.card.create()
            graphics.renderItem(icon, list.x + 1, y + 1)
            graphics.renderItemDecorations(font(), icon, list.x + 1, y + 1, countText(entry.stored))
            graphics.drawString(font(), font().fit(nameOf(entry), list.w - 22), list.x + 20, y + 5, WHITE)
        }
        list.drawBar(graphics, mx, my)
    }

    private fun nameOf(entry: CardPanel.Entry): String {
        if (entry.blank) return tr("cards.blank")
        return entry.card.create().get(DataComponents.CUSTOM_NAME)?.string ?: tr("cards.configured")
    }

    fun drawTooltip(graphics: GuiGraphicsExtractor, menu: NodeSideScreenHandler, left: Int, top: Int, mx: Int, my: Int) {
        val view = view(menu) ?: return
        val area = area(menu, left, top) ?: return
        if (!area.contains(mx, my) || !menu.carried.isEmpty || view.problem.isNotEmpty()) return
        val versions = versions(view)
        val lines = if (versions != null) {
            place(area, versions.size)
            val entry = list.rowAt(mx, my)?.let(versions::get) ?: return
            Screen.getTooltipFromItem(Minecraft.getInstance(), entry.card.create()) + hint(if (entry.stored > 0) "cards.insert.tip" else "cards.craft.tip")
        } else {
            val entries = area.kindAt(kinds(view), mx, my) ?: return
            listOf(ItemStack(entries[0].card.item()).hoverName) + hint(when {
                entries.any { !it.blank } -> "cards.versions.tip"
                entries[0].stored > 0 -> "cards.insert.tip"
                else -> "cards.craft.tip"
            })
        }
        graphics.renderComponentTooltip(font(), lines, mx, my)
    }

    private fun hint(key: String) = text(key).withStyle(ChatFormatting.DARK_AQUA)

    /** The button that was pressed on the panel, until it is let go. */
    private var pressed: Int? = null

    /** True when the panel was under the mouse. */
    fun clicked(menu: NodeSideScreenHandler, left: Int, top: Int, mouseX: Double, mouseY: Double, button: Int): Boolean =
        press(menu, left, top, mouseX, mouseY, button).also { pressed = if (it) button else null }

    private fun press(menu: NodeSideScreenHandler, left: Int, top: Int, mouseX: Double, mouseY: Double, button: Int): Boolean {
        val view = view(menu) ?: return false
        val area = area(menu, left, top) ?: return false
        val mx = mouseX.toInt()
        val my = mouseY.toInt()
        if (!area.contains(mx, my)) return false
        if (view.problem.isNotEmpty()) return true
        if (!menu.carried.isEmpty) {
            store(menu, button)
            return true
        }
        val versions = versions(view)
        if (versions != null) {
            place(area, versions.size)
            if (my < area.y + TITLE_H || button == 1) {
                kind = null
                click()
            } else if (!list.clicked(mx, my)) list.rowAt(mx, my)?.let { take(menu, versions[it]) }
            return true
        }
        val entries = area.kindAt(kinds(view), mx, my) ?: return true
        if (entries.any { !it.blank }) {
            kind = entries[0].card.item().value()
            list.first = 0
            click()
        } else take(menu, entries[0])
        return true
    }

    private fun take(menu: NodeSideScreenHandler, entry: CardPanel.Entry) {
        click()
        PlatformServices.clientNetworking.sendToServer(TakeCardPayload(menu.containerId, entry.card))
    }

    fun dragged(mouseY: Double): Boolean = list.dragged(mouseY.toInt())

    private fun store(menu: NodeSideScreenHandler, button: Int) {
        if (menu.carried.item is NodeCard) PlatformServices.clientNetworking.sendToServer(StoreCardPayload(menu.containerId, button == 1))
    }

    /** True when it was the panel's, which also takes cards dragged to it. To the screen the panel is outside its
     *  window, where letting go drops what is on the cursor. */
    fun released(menu: NodeSideScreenHandler, left: Int, top: Int, mouseX: Double, mouseY: Double, button: Int): Boolean {
        list.released()
        if (pressed == button) {
            pressed = null
            return true
        }
        val view = view(menu) ?: return false
        if (menu.carried.isEmpty || area(menu, left, top)?.contains(mouseX.toInt(), mouseY.toInt()) != true) return false
        if (view.problem.isEmpty()) store(menu, button)
        return true
    }

    fun scrolled(menu: NodeSideScreenHandler, mouseX: Double, mouseY: Double, by: Double): Boolean =
        view(menu)?.let(::versions) != null && list.scrolled(mouseX.toInt(), mouseY.toInt(), by)
}
