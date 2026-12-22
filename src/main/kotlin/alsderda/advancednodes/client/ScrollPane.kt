package alsderda.advancednodes.client

import damien.nodeworks.screen.NineSlice
import net.minecraft.client.gui.GuiGraphicsExtractor

/** A list of equal rows with a scrollbar on its right. Kept over a re-layout, so the list
 *  stays where the player scrolled it. Positions are on the screen. */
class ScrollPane(val rowH: Int) {
    var x = 0; private set
    var y = 0; private set
    /** Width of the rows, without the scrollbar. */
    var w = 0; private set
    var visible = 1; private set
    var rows = 0
        set(value) {
            field = value
            first = first
        }
    /** The row at the top. */
    var first = 0
        set(value) {
            field = value.coerceIn(0, maxFirst)
        }
    private var dragging = false

    private val maxFirst get() = (rows - visible).coerceAtLeast(0)
    var h = rowH; private set
    private val barX get() = x + w + GAP
    private val thumbH get() = maxOf(12, h * visible / rows.coerceAtLeast(1))

    /** [width] includes the scrollbar. The rows may leave a little of [height] empty. */
    fun place(x: Int, y: Int, width: Int, visible: Int, height: Int = visible * rowH) {
        this.x = x
        this.y = y
        this.visible = visible
        h = height
        w = width - BAR_W - GAP
        first = first
    }

    /** Calls [draw] with each shown row's index and top. */
    inline fun forEachShown(draw: (Int, Int) -> Unit) {
        for (i in first until minOf(first + visible, rows)) draw(i, y + (i - first) * rowH)
    }

    fun rowAt(mx: Int, my: Int): Int? {
        if (mx !in x until x + w || my !in y until y + h) return null
        return ((my - y) / rowH + first).takeIf { it < minOf(rows, first + visible) }
    }

    fun contains(mx: Int, my: Int) = mx in x until barX + BAR_W && my in y until y + h

    fun drawBar(graphics: GuiGraphicsExtractor, mx: Int, my: Int) {
        NineSlice.SCROLLBAR_TRACK.drawStretched(graphics, barX, y, BAR_W, h)
        if (maxFirst == 0) return
        val hovered = dragging || (mx in barX until barX + BAR_W && my in y until y + h)
        (if (hovered) NineSlice.SCROLLBAR_THUMB_HOVER else NineSlice.SCROLLBAR_THUMB).draw(graphics, barX, y + (h - thumbH) * first / maxFirst, BAR_W, thumbH)
    }

    fun clicked(mx: Int, my: Int): Boolean {
        if (mx !in barX until barX + BAR_W || my !in y until y + h) return false
        dragging = true
        dragged(my)
        return true
    }

    fun dragged(my: Int): Boolean {
        if (!dragging) return false
        val range = h - thumbH
        if (range > 0) first = Math.round((my - y - thumbH / 2).toFloat() / range * maxFirst)
        return true
    }

    fun released() {
        dragging = false
    }

    fun scrolled(mx: Int, my: Int, by: Double): Boolean {
        if (!contains(mx, my)) return false
        first -= Math.signum(by).toInt()
        return true
    }

    companion object {
        const val BAR_W = 6
        const val GAP = 2
    }
}
