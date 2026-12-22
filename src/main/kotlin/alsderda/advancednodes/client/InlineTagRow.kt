package alsderda.advancednodes.client

import alsderda.advancednodes.network.RecipeTagsPayload
import alsderda.advancednodes.network.SetRecipeTagPayload
import alsderda.advancednodes.screen.RecipeTagSuggestions
import alsderda.advancednodes.tag.RecipeTags
import damien.nodeworks.screen.ProcessingSetScreen
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.compat.*
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

interface InlineTagHost {
    fun showRecipeTags(data: RecipeTagsPayload)
}

/** The inline field and autocomplete from Nodeworks fork #20. The original screen
 * still owns all slots, recipe controls and JEI interactions. */
class InlineTagRow(private val screen: ProcessingSetScreen, data: RecipeTagsPayload) {
    private val font get() = Minecraft.getInstance().font
    private val leftPos get() = screen.getLeft()
    private val topPos get() = screen.getTop()
    private val menu get() = screen.menu
    private var recipeTag = data.recipeTag
    private val tagSuggestions = data.suggestions
    private val tips = mutableListOf<Component>()
    private fun queueTooltip(vararg lines: String) {
        tips.addAll(lines.map { Component.literal(it) })
    }

    companion object {
        private const val LABEL_COLOR = 0xFFAAAAAA.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val PANEL_CONTROL_Y = 95
        private const val FRAME_W = 180
        /** The recipe tag row: label, text field, then [+] and, with no linked network, [?]. */
        private const val TAG_ROW_Y = PANEL_CONTROL_Y + 18
        private const val TAG_LABEL_X = 18
        private const val TAG_BTN_SIZE = 14
        private const val TAG_BTN_GAP = 2
        private const val TAG_ROW_RIGHT = FRAME_W - 18
        private const val SUGGEST_ROW_H = 11
        private const val SUGGEST_VISIBLE = 6
        private const val SUGGEST_BG = 0xF0101010.toInt()
        private const val SUGGEST_BORDER = 0xFF555555.toInt()
        private const val SUGGEST_SELECTED = 0xFF3A3A3A.toInt()
        private const val SUGGEST_HEADER = 0xFF888888.toInt()
        private const val TAG_HINT = 0xFF666666.toInt()
    }
    private var tagBox: EditBox? = null
    /** The dropdown's rows for the current text, rebuilt as the player types. */
    private var suggestionRows: List<String> = emptyList()
    private var suggestionScroll = 0
    /** The highlighted row for the arrow keys, -1 for none. */
    private var suggestionSelected = -1
    /** Closed by Escape, a pick or [+], reopened by typing. */
    private var suggestionsDismissed = false
    /** A press the dropdown took. Its release is swallowed too, or vanilla would treat
     *  it as a slot click on the inventory under the list. */
    private var swallowRelease = false

    fun initBox(): EditBox {
        val tagBoxX = TAG_LABEL_X + font.width("Tag") + 4
        tagBox = EditBox(
            font,
            leftPos + tagBoxX, topPos + TAG_ROW_Y + 1,
            tagFieldRight() - tagBoxX, TAG_BTN_SIZE - 2, Component.literal("Tag"),
        ).also {
            it.setMaxLength(RecipeTags.MAX_LENGTH)
            it.setValue(recipeTag)
            it.setHint(Component.literal("none").withStyle(net.minecraft.ChatFormatting.DARK_GRAY))
            it.setResponder { value ->
                // Only what a tag can hold gets typed, the rest is dropped as it arrives.
                val clean = value.filter { c -> c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c == '_' || c == '-' || c == ' ' }
                if (clean != value) {
                    it.setValue(clean)
                    return@setResponder
                }
                suggestionsDismissed = false
                refreshSuggestions(value)
                sendRecipeTag(value)
            }
        }
        refreshSuggestions(recipeTag)
        return tagBox!!
    }
    /** Right edge of the tag field: [+] always follows it, [?] too with no linked network. */
    private fun tagFieldRight(): Int {
        val buttons = if (tagSuggestions.found) 1 else 2
        return TAG_ROW_RIGHT - buttons * TAG_BTN_SIZE - buttons * TAG_BTN_GAP
    }

    private fun plusButtonX(): Int = tagFieldRight() + TAG_BTN_GAP
    private fun helpButtonX(): Int = plusButtonX() + TAG_BTN_SIZE + TAG_BTN_GAP

    private fun sendRecipeTag(raw: String) {
        val tag = RecipeTags.normalize(raw)
        if (tag == recipeTag) return
        recipeTag = tag
        PlatformServices.clientNetworking.sendToServer(SetRecipeTagPayload(menu.containerId, tag))
    }

    private fun refreshSuggestions(typed: String) {
        suggestionRows = RecipeTags.suggest(tagSuggestions.tags, typed)
        suggestionScroll = 0
        suggestionSelected = -1
    }

    private fun suggestionsOpen(): Boolean =
        tagBox?.isFocused == true && !suggestionsDismissed && suggestionRows.isNotEmpty()

    /** The dropdown under the tag field: a header line naming the network, then rows. */
    private fun suggestionBounds(): IntArray {
        val box = tagBox ?: return intArrayOf(0, 0, 0, 0)
        val rows = minOf(SUGGEST_VISIBLE, suggestionRows.size)
        return intArrayOf(box.x - 1, box.y + box.height + 1, box.width + 2, (rows + 1) * SUGGEST_ROW_H + 2)
    }

    /** Puts [tag] in the field as typed text and closes the dropdown. */
    private fun acceptTag(tag: String) {
        val box = tagBox ?: return
        box.setValue(RecipeTags.normalize(tag))
        box.moveCursorToEnd(false)
        suggestionsDismissed = true
    }

    private fun unfocusTagBox() {
        val box = tagBox ?: return
        if (!box.isFocused) return
        if (screen.focused === box) screen.setFocused(null) else box.isFocused = false
        // What stays in the field is the tag, written the way it is saved.
        val normalized = RecipeTags.normalize(box.value)
        if (normalized != box.value) box.setValue(normalized)
    }
    fun drawTagRow(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        tips.clear()
        val y = topPos + TAG_ROW_Y
        graphics.drawString(font, "Tag", leftPos + TAG_LABEL_X, y + (TAG_BTN_SIZE - font.lineHeight) / 2 + 1, LABEL_COLOR)
        tagBox?.let { box ->
            val overBox = mouseX in box.x until box.x + box.width && mouseY in box.y until box.y + box.height
            if (overBox && !suggestionsOpen()) queueTooltip(
                "Recipe tag",
                "A Multi-Processing Handler in Tags mode",
                "handles every set with its tag.",
                "Right-click to clear.",
            )
        }

        val plusX = leftPos + plusButtonX()
        val plusHover = mouseX in plusX until plusX + TAG_BTN_SIZE && mouseY in y until y + TAG_BTN_SIZE
        (if (plusHover) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, plusX, y, TAG_BTN_SIZE, TAG_BTN_SIZE)
        graphics.drawString(font, "+", plusX + (TAG_BTN_SIZE - font.width("+")) / 2, y + (TAG_BTN_SIZE - font.lineHeight) / 2 + 1, WHITE)
        if (plusHover) queueTooltip("Use the typed text as a new tag")

        if (!tagSuggestions.found) {
            val helpX = leftPos + helpButtonX()
            val helpHover = mouseX in helpX until helpX + TAG_BTN_SIZE && mouseY in y until y + TAG_BTN_SIZE
            (if (helpHover) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, helpX, y, TAG_BTN_SIZE, TAG_BTN_SIZE)
            Icons.QUESTION_9.drawTopLeft(graphics, helpX + (TAG_BTN_SIZE - 9) / 2, y + (TAG_BTN_SIZE - 9) / 2, 9, 9)
            if (helpHover) queueTooltip(
                "No network for tag suggestions",
                "Carry a Portable Inventory Terminal linked",
                "to a network in range, and this field",
                "suggests the tags already used there.",
                "Tags on sets you carry are suggested too.",
            )
        }
    }

    /** Drawn after the slots and items so the list covers the inventory beneath it. */
    private fun drawSuggestions(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (!suggestionsOpen()) return
        val (sx, sy, sw, sh) = suggestionBounds().toList()
        graphics.fill(sx, sy, sx + sw, sy + sh, SUGGEST_BORDER)
        graphics.fill(sx + 1, sy + 1, sx + sw - 1, sy + sh - 1, SUGGEST_BG)
        // Short, the list is only as wide as the field.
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
            graphics.drawString(font, more, sx + sw - 3 - font.width(more), sy + 2, TAG_HINT)
        }
    }

    /** The suggestion row under the mouse, or -1. */
    private fun suggestionAt(mx: Int, my: Int): Int {
        if (!suggestionsOpen()) return -1
        val (sx, sy, sw, _) = suggestionBounds().toList()
        if (mx !in sx until sx + sw) return -1
        val row = (my - (sy + 1)) / SUGGEST_ROW_H - 1
        if (my < sy + 1 + SUGGEST_ROW_H || row !in 0 until minOf(SUGGEST_VISIBLE, suggestionRows.size)) return -1
        val idx = suggestionScroll + row
        return if (idx < suggestionRows.size) idx else -1
    }

    private fun moveSuggestionSelection(delta: Int) {
        if (suggestionRows.isEmpty()) return
        val next = if (suggestionSelected < 0) (if (delta > 0) 0 else suggestionRows.size - 1)
            else (suggestionSelected + delta).mod(suggestionRows.size)
        suggestionSelected = next
        if (next < suggestionScroll) suggestionScroll = next
        if (next >= suggestionScroll + SUGGEST_VISIBLE) suggestionScroll = next - SUGGEST_VISIBLE + 1
    }

    fun overlay(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        drawSuggestions(graphics, mouseX, mouseY)
        if (tips.isNotEmpty()) graphics.renderComponentTooltip(font, tips, mouseX, mouseY)
    }

    fun covers(mouseX: Int, mouseY: Int): Boolean {
        if (suggestionsOpen()) {
            val (sx, sy, sw, sh) = suggestionBounds().toList()
            if (mouseX in sx until sx + sw && mouseY in sy until sy + sh) return true
        }
        return false
    }

    fun click(event: MouseButtonEvent): Boolean {
        val mouseX = event.mouseX
        val mouseY = event.mouseY
        val button = event.buttonNum
        val mx = mouseX.toInt()
        val my = mouseY.toInt()

        // The open dropdown sits over the inventory and takes clicks before anything under it.
        val picked = suggestionAt(mx, my)
        if (picked >= 0) {
            acceptTag(suggestionRows[picked])
            swallowRelease = true
            return true
        }
        if (suggestionsOpen()) {
            val (sx, sy, sw, sh) = suggestionBounds().toList()
            if (mx in sx until sx + sw && my in sy until sy + sh) {
                swallowRelease = true
                return true
            }
        }
        val tagY = topPos + TAG_ROW_Y
        val tagPlusX = leftPos + plusButtonX()
        if (mx in tagPlusX until tagPlusX + TAG_BTN_SIZE && my in tagY until tagY + TAG_BTN_SIZE) {
            tagBox?.let { box ->
                sendRecipeTag(box.value)
                suggestionsDismissed = true
                unfocusTagBox()
            }
            return true
        }
        if (!tagSuggestions.found) {
            val helpX = leftPos + helpButtonX()
            if (mx in helpX until helpX + TAG_BTN_SIZE && my in tagY until tagY + TAG_BTN_SIZE) return true
        }
        tagBox?.let { box ->
            val inBox = mx >= box.x && mx < box.x + box.width && my >= box.y && my < box.y + box.height
            if (inBox && button == 1) {
                box.setValue("")
                return true
            }
            if (!inBox) unfocusTagBox() else suggestionsDismissed = false
        }
        return false
    }

    fun release(): Boolean {
        val consumed = swallowRelease
        swallowRelease = false
        return consumed
    }

    fun scroll(mouseX: Double, mouseY: Double, scrollY: Double): Boolean {
        val mx = mouseX.toInt()
        val my = mouseY.toInt()
        if (suggestionsOpen()) {
            val (sx, sy, sw, sh) = suggestionBounds().toList()
            if (mx in sx until sx + sw && my in sy until sy + sh) {
                val max = (suggestionRows.size - SUGGEST_VISIBLE).coerceAtLeast(0)
                suggestionScroll = (suggestionScroll - scrollY.toInt().coerceIn(-1, 1)).coerceIn(0, max)
                // A highlight scrolled out of view is dropped, Enter never picks what can't be seen.
                if (suggestionSelected !in suggestionScroll until suggestionScroll + SUGGEST_VISIBLE) suggestionSelected = -1
                return true
            }
        }
        return false
    }

    fun key(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        val tagField = tagBox
        if (tagField != null && tagField.isFocused) {
            when (keyCode) {
                256 -> {
                    // Escape closes the dropdown first, then the field, then the screen.
                    if (suggestionsOpen()) suggestionsDismissed = true else unfocusTagBox()
                    return true
                }
                264 -> { if (suggestionsOpen()) moveSuggestionSelection(1); return true }  // Down
                265 -> { if (suggestionsOpen()) moveSuggestionSelection(-1); return true }  // Up
                258 -> {  // Tab completes the highlighted row, or the first one shown.
                    if (suggestionsOpen()) acceptTag(suggestionRows[if (suggestionSelected >= 0) suggestionSelected else suggestionScroll])
                    return true
                }
                257, 335 -> {  // Enter takes the highlighted row, or keeps the typed text.
                    if (suggestionsOpen() && suggestionSelected >= 0) acceptTag(suggestionRows[suggestionSelected])
                    else {
                        sendRecipeTag(tagField.value)
                        unfocusTagBox()
                    }
                    return true
                }
            }
            tagField.keyPressed(event)
            return true
        }
        return false
    }
}
