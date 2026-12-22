package alsderda.advancednodes.client

/**
 * Sizes of the Stock Manager's window for a screen of a given size, in scaled pixels. The
 * smallest window fits the smallest screen Minecraft allows, 320x240. With more room the
 * grid grows to the 13x7 of the large terminal first, then the lists get longer.
 */
data class StockLayout(val columns: Int, val gridRows: Int, val groupRows: Int) {
    /** Between the window's borders, scrollbar included. */
    val inner get() = columns * CELL + ScrollPane.BAR_W + ScrollPane.GAP
    val width get() = inner + 2 * PAD
    val barY get() = GRID_Y + gridRows * CELL + 4
    val groupsY get() = barY + 19
    val height get() = groupsY + groupRows * GROUP_H + PAD

    /** On a group's page, in the same window. */
    val buttonsY get() = height - PAD - 20
    val itemRows get() = (buttonsY - 5 - ITEMS_Y) / ITEM_H

    companion object {
        const val PAD = 7
        const val CELL = 18
        const val GRID_Y = 42
        const val GROUP_H = 22
        const val ITEMS_Y = 80
        const val ITEM_H = 20

        /** Left free at each side, for JEI's list. */
        private const val SIDE = 64
        /** Left free above and below. */
        private const val EDGE = 4
        val SMALLEST = StockLayout(columns = 9, gridRows = 4, groupRows = 4)

        fun of(screenWidth: Int, screenHeight: Int): StockLayout {
            var layout = SMALLEST
            fun grow(times: Int, larger: (StockLayout) -> StockLayout, fits: (StockLayout) -> Boolean) {
                repeat(times) { layout = larger(layout).takeIf(fits) ?: return }
            }
            val wide = { l: StockLayout -> l.width <= screenWidth - 2 * SIDE }
            val high = { l: StockLayout -> l.height <= screenHeight - 2 * EDGE }
            val grid = { l: StockLayout -> l.copy(gridRows = l.gridRows + 1) }
            val groups = { l: StockLayout -> l.copy(groupRows = l.groupRows + 1) }
            grow(4, { it.copy(columns = it.columns + 1) }, wide)
            grow(3, grid, high)
            grow(2, groups, high)
            grow(5, grid, high)
            grow(2, groups, high)
            return layout
        }
    }
}
