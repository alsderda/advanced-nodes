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
    }
    private var tagBox: EditBox? = null
    private val dropdown = TagDropdown(
        font,
        header = { if (tagSuggestions.found) "Network + inventory" else "From inventory" },
        box = { tagBox },
    ).also { it.known = tagSuggestions.tags }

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
                dropdown.typed()
                sendRecipeTag(value)
            }
        }
        dropdown.typed()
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
            if (overBox && !dropdown.isOpen) queueTooltip(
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
    fun overlay(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        dropdown.draw(graphics, mouseX, mouseY)
        if (tips.isNotEmpty()) graphics.renderComponentTooltip(font, tips, mouseX, mouseY)
    }

    fun covers(mouseX: Int, mouseY: Int): Boolean = dropdown.covers(mouseX, mouseY)

    fun click(event: MouseButtonEvent): Boolean {
        val mouseX = event.mouseX
        val mouseY = event.mouseY
        val button = event.buttonNum
        val mx = mouseX.toInt()
        val my = mouseY.toInt()

        // The open dropdown sits over the inventory and takes clicks before anything under it.
        if (dropdown.click(mx, my)) return true
        val tagY = topPos + TAG_ROW_Y
        val tagPlusX = leftPos + plusButtonX()
        if (mx in tagPlusX until tagPlusX + TAG_BTN_SIZE && my in tagY until tagY + TAG_BTN_SIZE) {
            tagBox?.let { box ->
                sendRecipeTag(box.value)
                dropdown.dismiss()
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
            if (!inBox) unfocusTagBox() else dropdown.reopen()
        }
        return false
    }

    fun release(): Boolean = dropdown.release()

    fun scroll(mouseX: Double, mouseY: Double, scrollY: Double): Boolean =
        dropdown.scroll(mouseX.toInt(), mouseY.toInt(), scrollY)

    fun key(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        val tagField = tagBox
        if (tagField != null && tagField.isFocused) {
            // Escape closes the dropdown first, then the field, then the screen.
            if (dropdown.key(keyCode)) return true
            when (keyCode) {
                256 -> {
                    unfocusTagBox()
                    return true
                }
                257, 335 -> {  // Enter keeps the typed text.
                    sendRecipeTag(tagField.value)
                    unfocusTagBox()
                    return true
                }
            }
            tagField.keyPressed(event)
            return true
        }
        return false
    }
}
