package alsderda.advancednodes.client

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue

class StockLayoutTest {
    @Test
    fun `the smallest screen gets the compact window`() {
        val layout = StockLayout.of(320, 240)
        assertEquals(StockLayout.SMALLEST, layout)
        assertEquals(184, layout.width)
        assertEquals(232, layout.height)
        assertEquals(6, layout.itemRows)
    }

    @Test
    fun `the grid is as large as the large terminal's when there is room`() {
        for ((w, h) in listOf(480 to 320, 640 to 360, 960 to 540, 1920 to 1080)) {
            val layout = StockLayout.of(w, h)
            assertEquals(13, layout.columns, "$w x $h")
            assertTrue(layout.gridRows >= 7, "$w x $h")
        }
    }

    @Test
    fun `larger screens show more rows`() {
        val large = StockLayout.of(960, 540)
        assertEquals(12, large.gridRows)
        assertEquals(8, large.groupRows)
        assertTrue(large.itemRows > StockLayout.SMALLEST.itemRows)
    }

    @Test
    fun `everything fits in every screen size`() {
        for (w in 320..1000 step 7) for (h in 240..1000) {
            val l = StockLayout.of(w, h)
            assertTrue(l.width <= w && l.height <= h, "$l on $w x $h")
            assertTrue(l.gridRows >= 4 && l.groupRows >= 4 && l.itemRows >= 6, "$l")
            assertTrue(StockLayout.GRID_Y + l.gridRows * StockLayout.CELL < l.barY, "$l")
            assertTrue(l.groupsY + l.groupRows * StockLayout.GROUP_H < l.height, "$l")
            assertTrue(StockLayout.ITEMS_Y + l.itemRows * StockLayout.ITEM_H < l.buttonsY, "$l")
        }
    }
}
