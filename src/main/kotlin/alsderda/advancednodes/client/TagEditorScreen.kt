package alsderda.advancednodes.client

import alsderda.advancednodes.network.ResetSetPayload
import alsderda.advancednodes.network.SetRecipeTagPayload
import alsderda.advancednodes.screen.TagEditorMenu
import alsderda.advancednodes.tag.RecipeTags
import damien.nodeworks.compat.buttonNum
import damien.nodeworks.compat.drawString
import damien.nodeworks.compat.keyCode
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderComponentTooltip
import damien.nodeworks.compat.renderItem
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.NineSlice
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.entity.player.Inventory

/**
 * The Advanced Processing Set's tag editor: one text field with autocomplete from the tags
 * on the network the player's Portable Inventory Terminal links to and on the sets they
 * carry, [+] to keep typed text as a new tag, [?] when no network was found, and a reset
 * that clears the set. Every edit is saved as it is typed, normalized the way it is stored.
 */
class TagEditorScreen(
    menu: TagEditorMenu,
    playerInventory: Inventory,
    title: Component,
) : AbstractContainerScreen<TagEditorMenu>(menu, playerInventory, title, IMAGE_W, IMAGE_H) {

    companion object {
        private const val IMAGE_W = 176
        private const val TOP_BAR_H = 20
        private const val PAD = 8
        private const val ROW_Y = TOP_BAR_H + 10
        private const val BTN = 14
        private const val GAP = 2
        private const val NOTE_Y = ROW_Y + BTN + 8
        private const val RESET_W = 60
        private const val RESET_Y = NOTE_Y + 34
        private const val IMAGE_H = RESET_Y + BTN + PAD + 2

        private const val SUGGEST_ROW_H = 11
        private const val SUGGEST_VISIBLE = 6
        private const val SUGGEST_BG = 0xF0101010.toInt()
        private const val SUGGEST_BORDER = 0xFF555555.toInt()
        private const val SUGGEST_SELECTED = 0xFF3A3A3A.toInt()
        private const val SUGGEST_HEADER = 0xFF888888.toInt()
        private const val HINT = 0xFF666666.toInt()
        private const val LABEL = 0xFFAAAAAA.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
    }

    private lateinit var tagBox: EditBox
    private var savedTag = menu.initialTag
    private val tagSuggestions = menu.suggestions
    private var suggestionRows: List<String> = emptyList()
    private var suggestionScroll = 0
    private var suggestionSelected = -1
    private var suggestionsDismissed = false
    private var resetArmed = false

    private val pendingTooltip = mutableListOf<Component>()
    private var tooltipX = 0
    private var tooltipY = 0

    init {
        inventoryLabelY = -9999
        titleLabelY = -9999
    }

    override fun init() {
        super.init()
        clearWidgets()
        val boxX = leftPos + PAD + font.width("Tag") + 4
        tagBox = EditBox(font, boxX, topPos + ROW_Y + 1, leftPos + fieldRight() - boxX, BTN - 2, Component.literal("Tag")).also {
            it.setMaxLength(RecipeTags.MAX_LENGTH)
            it.setValue(savedTag)
            it.setHint(Component.literal("none").withStyle(ChatFormatting.DARK_GRAY))
            it.setResponder { value ->
                // Only what a tag can hold gets typed, the rest is dropped as it arrives.
                val clean = value.filter { c -> c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '-' || c == ' ' }
                if (clean != value) {
                    it.setValue(clean)
                    return@setResponder
                }
                suggestionsDismissed = false
                refreshSuggestions(value)
                send(value)
            }
        }
        addRenderableWidget(tagBox)
        setInitialFocus(tagBox)
        refreshSuggestions(tagBox.value)
    }

    /** Right edge of the field, relative to the window: [+] follows it, [?] too without a network. */
    private fun fieldRight(): Int {
        val buttons = if (tagSuggestions.found) 1 else 2
        return IMAGE_W - PAD - buttons * BTN - buttons * GAP
    }

    private fun plusX(): Int = leftPos + fieldRight() + GAP
    private fun helpX(): Int = plusX() + BTN + GAP
    private fun resetBounds(): IntArray = intArrayOf(leftPos + (IMAGE_W - RESET_W) / 2, topPos + RESET_Y, RESET_W, BTN)

    private fun send(raw: String) {
        val tag = RecipeTags.normalize(raw)
        if (tag == savedTag) return
        savedTag = tag
        PlatformServices.clientNetworking.sendToServer(SetRecipeTagPayload(menu.containerId, tag))
    }

    private fun refreshSuggestions(typed: String) {
        suggestionRows = RecipeTags.suggest(tagSuggestions.tags, typed)
        suggestionScroll = 0
        suggestionSelected = -1
    }

    private fun suggestionsOpen(): Boolean = tagBox.isFocused && !suggestionsDismissed && suggestionRows.isNotEmpty()

    private fun suggestionBounds(): IntArray {
        val rows = minOf(SUGGEST_VISIBLE, suggestionRows.size)
        return intArrayOf(tagBox.x - 1, tagBox.y + tagBox.height + 1, tagBox.width + 2, (rows + 1) * SUGGEST_ROW_H + 2)
    }

    private fun acceptTag(tag: String) {
        tagBox.setValue(RecipeTags.normalize(tag))
        tagBox.moveCursorToEnd(false)
        suggestionsDismissed = true
    }

    private fun unfocusTagBox() {
        if (!tagBox.isFocused) return
        if (focused === tagBox) setFocused(null) else tagBox.isFocused = false
        val normalized = RecipeTags.normalize(tagBox.value)
        if (normalized != tagBox.value) tagBox.setValue(normalized)
    }

    private fun tooltip(mouseX: Int, mouseY: Int, vararg lines: String) {
        pendingTooltip.clear()
        lines.mapTo(pendingTooltip) { Component.literal(it) }
        tooltipX = mouseX
        tooltipY = mouseY
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.extractBackground(graphics, mouseX, mouseY, partialTick)
        pendingTooltip.clear()
        NineSlice.WINDOW_FRAME.draw(graphics, leftPos, topPos, imageWidth, imageHeight)
        NineSlice.drawTitleBar(graphics, font, title, leftPos, topPos, imageWidth, TOP_BAR_H, 0x888888)

        val held = Minecraft.getInstance().player?.getItemInHand(menu.hand)
        if (held != null && !held.isEmpty) graphics.renderItem(held, leftPos + IMAGE_W - PAD - 16, topPos + 2)

        val y = topPos + ROW_Y
        graphics.drawString(font, "Tag", leftPos + PAD, y + (BTN - font.lineHeight) / 2 + 1, LABEL)
        val overBox = mouseX in tagBox.x until tagBox.x + tagBox.width && mouseY in tagBox.y until tagBox.y + tagBox.height
        if (overBox && !suggestionsOpen()) tooltip(
            mouseX, mouseY, "Recipe tag",
            "An Advanced Multi-Processing Handler in Tags",
            "mode handles every set with its tag.",
            "Right-click to clear.",
        )

        val px = plusX()
        val plusHover = mouseX in px until px + BTN && mouseY in y until y + BTN
        (if (plusHover) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, px, y, BTN, BTN)
        graphics.drawString(font, "+", px + (BTN - font.width("+")) / 2, y + (BTN - font.lineHeight) / 2 + 1, WHITE)
        if (plusHover) tooltip(mouseX, mouseY, "Use the typed text as a new tag")

        if (!tagSuggestions.found) {
            val hx = helpX()
            val helpHover = mouseX in hx until hx + BTN && mouseY in y until y + BTN
            (if (helpHover) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, hx, y, BTN, BTN)
            Icons.QUESTION_9.drawTopLeft(graphics, hx + (BTN - 9) / 2, y + (BTN - 9) / 2, 9, 9)
            if (helpHover) tooltip(
                mouseX, mouseY,
                "No network for tag suggestions",
                "Carry a Portable Inventory Terminal linked",
                "to a network in range, and this field",
                "suggests the tags already used there.",
                "Tags on sets you carry are suggested too.",
            )
        }

        val note = when {
            savedTag.isEmpty() -> "No tag: runs only where bound by name."
            else -> "Tagged: Tags-mode handlers with \"$savedTag\" run it."
        }
        val wrapped = font.split(Component.literal(note), IMAGE_W - PAD * 2)
        for ((i, line) in wrapped.withIndex()) graphics.drawString(font, line, leftPos + PAD, topPos + NOTE_Y + i * 10, HINT)
        if (tagSuggestions.found && tagSuggestions.networkName.isNotEmpty()) {
            graphics.drawString(font, font.plainSubstrByWidth("Suggestions from ${tagSuggestions.networkName}", IMAGE_W - PAD * 2), leftPos + PAD, topPos + NOTE_Y + 22, HINT)
        }

        val (rx, ry, rw, rh) = resetBounds().toList()
        val resetHover = mouseX in rx until rx + rw && mouseY in ry until ry + rh
        (if (resetHover) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, rx, ry, rw, rh)
        val resetLabel = if (resetArmed) "Sure?" else "Reset set"
        graphics.drawString(font, resetLabel, rx + (rw - font.width(resetLabel)) / 2, ry + (rh - font.lineHeight) / 2 + 1, if (resetArmed) 0xFFFF7777.toInt() else WHITE)
        if (resetHover) tooltip(mouseX, mouseY, "Clear this set's recipe and tag", if (resetArmed) "Click again to clear" else "Asks once more first")
        if (!resetHover) resetArmed = false
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick)
        drawSuggestions(graphics, mouseX, mouseY)
        if (pendingTooltip.isNotEmpty()) graphics.renderComponentTooltip(font, pendingTooltip, tooltipX, tooltipY)
    }

    private fun drawSuggestions(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (!suggestionsOpen()) return
        val (sx, sy, sw, sh) = suggestionBounds().toList()
        graphics.fill(sx, sy, sx + sw, sy + sh, SUGGEST_BORDER)
        graphics.fill(sx + 1, sy + 1, sx + sw - 1, sy + sh - 1, SUGGEST_BG)
        val header = if (tagSuggestions.found) "Network + inventory" else "From inventory"
        graphics.drawString(font, font.plainSubstrByWidth(header, sw - 6), sx + 3, sy + 2, SUGGEST_HEADER)
        val rows = minOf(SUGGEST_VISIBLE, suggestionRows.size)
        for (i in 0 until rows) {
            val idx = suggestionScroll + i
            if (idx >= suggestionRows.size) break
            val rowY = sy + 1 + (i + 1) * SUGGEST_ROW_H
            val hover = mouseX in sx until sx + sw && mouseY in rowY until rowY + SUGGEST_ROW_H
            if (hover || idx == suggestionSelected) graphics.fill(sx + 1, rowY, sx + sw - 1, rowY + SUGGEST_ROW_H, SUGGEST_SELECTED)
            graphics.drawString(font, suggestionRows[idx], sx + 3, rowY + 2, WHITE)
        }
        if (suggestionRows.size > SUGGEST_VISIBLE) {
            val more = "${suggestionScroll + 1}-${suggestionScroll + rows}/${suggestionRows.size}"
            graphics.drawString(font, more, sx + sw - 3 - font.width(more), sy + 2, HINT)
        }
    }

    private fun suggestionAt(mx: Int, my: Int): Int {
        if (!suggestionsOpen()) return -1
        val (sx, sy, sw, _) = suggestionBounds().toList()
        if (mx !in sx until sx + sw) return -1
        val row = (my - (sy + 1)) / SUGGEST_ROW_H - 1
        if (my < sy + 1 + SUGGEST_ROW_H || row !in 0 until minOf(SUGGEST_VISIBLE, suggestionRows.size)) return -1
        val idx = suggestionScroll + row
        return if (idx < suggestionRows.size) idx else -1
    }

    private fun moveSelection(delta: Int) {
        if (suggestionRows.isEmpty()) return
        val next = if (suggestionSelected < 0) (if (delta > 0) 0 else suggestionRows.size - 1)
        else (suggestionSelected + delta).mod(suggestionRows.size)
        suggestionSelected = next
        if (next < suggestionScroll) suggestionScroll = next
        if (next >= suggestionScroll + SUGGEST_VISIBLE) suggestionScroll = next - SUGGEST_VISIBLE + 1
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        val mx = event.mouseX.toInt()
        val my = event.mouseY.toInt()
        val picked = suggestionAt(mx, my)
        if (picked >= 0) {
            acceptTag(suggestionRows[picked])
            return true
        }
        if (suggestionsOpen()) {
            val (sx, sy, sw, sh) = suggestionBounds().toList()
            if (mx in sx until sx + sw && my in sy until sy + sh) return true
        }
        val y = topPos + ROW_Y
        if (mx in plusX() until plusX() + BTN && my in y until y + BTN) {
            click()
            send(tagBox.value)
            suggestionsDismissed = true
            unfocusTagBox()
            return true
        }
        val (rx, ry, rw, rh) = resetBounds().toList()
        if (mx in rx until rx + rw && my in ry until ry + rh) {
            click()
            if (!resetArmed) {
                resetArmed = true
            } else {
                PlatformServices.clientNetworking.sendToServer(ResetSetPayload(menu.containerId))
                // Closing saves the field, which must not tag the set just cleared.
                savedTag = RecipeTags.normalize(tagBox.value)
                onClose()
            }
            return true
        }
        val inBox = mx in tagBox.x until tagBox.x + tagBox.width && my in tagBox.y until tagBox.y + tagBox.height
        if (inBox && event.buttonNum == 1) {
            tagBox.setValue("")
            return true
        }
        if (!inBox) unfocusTagBox() else suggestionsDismissed = false
        return super.mouseClicked(event, doubleClick)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (suggestionsOpen()) {
            val (sx, sy, sw, sh) = suggestionBounds().toList()
            if (mouseX.toInt() in sx until sx + sw && mouseY.toInt() in sy until sy + sh) {
                val max = (suggestionRows.size - SUGGEST_VISIBLE).coerceAtLeast(0)
                suggestionScroll = (suggestionScroll - scrollY.toInt().coerceIn(-1, 1)).coerceIn(0, max)
                if (suggestionSelected !in suggestionScroll until suggestionScroll + SUGGEST_VISIBLE) suggestionSelected = -1
                return true
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (tagBox.isFocused) {
            when (event.keyCode) {
                256 -> {
                    // Escape closes the dropdown first, then the field, then the screen.
                    if (suggestionsOpen()) suggestionsDismissed = true else unfocusTagBox()
                    return true
                }
                264 -> { if (suggestionsOpen()) moveSelection(1); return true }
                265 -> { if (suggestionsOpen()) moveSelection(-1); return true }
                258 -> {
                    if (suggestionsOpen()) acceptTag(suggestionRows[if (suggestionSelected >= 0) suggestionSelected else suggestionScroll])
                    return true
                }
                257, 335 -> {
                    if (suggestionsOpen() && suggestionSelected >= 0) acceptTag(suggestionRows[suggestionSelected])
                    else {
                        send(tagBox.value)
                        unfocusTagBox()
                    }
                    return true
                }
            }
            tagBox.keyPressed(event)
            return true
        }
        return super.keyPressed(event)
    }

    override fun removed() {
        // Whatever is in the field when the editor closes is the tag.
        if (::tagBox.isInitialized) send(tagBox.value)
        super.removed()
    }

    private fun click() {
        Minecraft.getInstance().soundManager.play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f))
    }
}
