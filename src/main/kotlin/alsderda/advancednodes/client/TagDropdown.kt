package alsderda.advancednodes.client

import alsderda.advancednodes.tag.RecipeTags
import damien.nodeworks.compat.drawString
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox

/** The list of known tags under a tag field: a header line, then the tags that fit what is
 *  typed, recipe tags unless [suggest] says otherwise. It lies over whatever is below, so its screen draws it last and hands it
 *  clicks first. */
class TagDropdown(
    private val font: Font,
    private val header: () -> String,
    private val box: () -> EditBox?,
    private val suggest: (known: List<String>, typed: String) -> List<String> = RecipeTags::suggest,
    private val onPick: (String) -> Unit = {},
) {
    private companion object {
        const val ROW_H = 11
        const val VISIBLE = 6
        const val BACKGROUND = 0xF0101010.toInt()
        const val BORDER = 0xFF555555.toInt()
        const val SELECTED = 0xFF3A3A3A.toInt()
        const val HEADER = 0xFF888888.toInt()
        const val HINT = 0xFF666666.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
    }

    /** Every tag it can offer. */
    var known: List<String> = emptyList()
        set(value) {
            field = value
            refresh()
        }

    /** The rows for the current text, rebuilt as the player types. */
    private var rows: List<String> = emptyList()
    private var scroll = 0
    /** The highlighted row for the arrow keys, -1 for none. */
    private var selected = -1
    /** Closed by Escape or a pick, reopened by typing. */
    private var dismissed = false
    /** A press the list took. Its release is swallowed too, or vanilla would treat it as a
     *  slot click on the inventory under the list. */
    private var swallowRelease = false

    val isOpen: Boolean get() = box()?.let { it.visible && it.isFocused } == true && !dismissed && rows.isNotEmpty()

    fun typed() {
        dismissed = false
        refresh()
    }

    fun reopen() {
        dismissed = false
    }

    fun dismiss() {
        dismissed = true
    }

    private fun refresh() {
        rows = suggest(known, box()?.value.orEmpty())
        scroll = 0
        selected = -1
    }

    private fun bounds(): IntArray {
        val box = box() ?: return intArrayOf(0, 0, 0, 0)
        return intArrayOf(box.x - 1, box.y + box.height + 1, box.width + 2, (minOf(VISIBLE, rows.size) + 1) * ROW_H + 2)
    }

    fun covers(mx: Int, my: Int): Boolean {
        if (!isOpen) return false
        val (x, y, w, h) = bounds().toList()
        return mx in x until x + w && my in y until y + h
    }

    /** The row under the mouse, or -1. */
    private fun rowAt(mx: Int, my: Int): Int {
        if (!covers(mx, my)) return -1
        val top = bounds()[1] + 1 + ROW_H
        if (my < top) return -1
        val row = (my - top) / ROW_H
        return if (row < minOf(VISIBLE, rows.size)) scroll + row else -1
    }

    /** Puts [tag] in the field as typed text and closes the list. */
    private fun accept(tag: String) {
        val box = box() ?: return
        box.setValue(tag)
        box.moveCursorToEnd(false)
        dismissed = true
        onPick(tag)
    }

    fun draw(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (!isOpen) return
        val (x, y, w, h) = bounds().toList()
        graphics.fill(x, y, x + w, y + h, BORDER)
        graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, BACKGROUND)
        val shown = minOf(VISIBLE, rows.size)
        val more = if (rows.size > VISIBLE) "${scroll + 1}-${scroll + shown}/${rows.size}" else ""
        if (more.isNotEmpty()) graphics.drawString(font, more, x + w - 3 - font.width(more), y + 2, HINT)
        // Cut to fit, the list is only as wide as the field.
        val headerW = w - 6 - if (more.isEmpty()) 0 else font.width(more) + 4
        graphics.drawString(font, font.plainSubstrByWidth(header(), headerW), x + 3, y + 2, HEADER)
        val hovered = rowAt(mouseX, mouseY)
        for (i in 0 until shown) {
            val row = scroll + i
            val rowY = y + 1 + (i + 1) * ROW_H
            if (row == hovered || row == selected) graphics.fill(x + 1, rowY, x + w - 1, rowY + ROW_H, SELECTED)
            graphics.drawString(font, font.plainSubstrByWidth(rows[row], w - 6), x + 3, rowY + 2, WHITE)
        }
    }

    /** True when the click was on the list. */
    fun click(mx: Int, my: Int): Boolean {
        if (!covers(mx, my)) return false
        val picked = rowAt(mx, my)
        if (picked >= 0) accept(rows[picked])
        swallowRelease = true
        return true
    }

    fun release(): Boolean = swallowRelease.also { swallowRelease = false }

    fun scroll(mx: Int, my: Int, scrollY: Double): Boolean {
        if (!covers(mx, my)) return false
        scroll = (scroll - scrollY.toInt().coerceIn(-1, 1)).coerceIn(0, (rows.size - VISIBLE).coerceAtLeast(0))
        // A highlight scrolled out of view is dropped, Enter never picks what can't be seen.
        if (selected !in scroll until scroll + VISIBLE) selected = -1
        return true
    }

    /** True when the list used the key. Without it, Up, Down and Tab still do nothing in a tag field. */
    fun key(code: Int): Boolean {
        when (code) {
            256 -> if (isOpen) dismissed = true else return false  // Escape
            264 -> if (isOpen) moveSelection(1)
            265 -> if (isOpen) moveSelection(-1)
            258 -> if (isOpen) accept(rows[if (selected >= 0) selected else scroll])  // Tab takes the first one shown
            257, 335 -> if (isOpen && selected >= 0) accept(rows[selected]) else return false  // Enter
            else -> return false
        }
        return true
    }

    private fun moveSelection(delta: Int) {
        selected = if (selected < 0) (if (delta > 0) 0 else rows.size - 1) else (selected + delta).mod(rows.size)
        if (selected < scroll) scroll = selected
        if (selected >= scroll + VISIBLE) scroll = selected - VISIBLE + 1
    }
}
