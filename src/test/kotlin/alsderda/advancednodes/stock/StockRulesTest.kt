package alsderda.advancednodes.stock

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue

class StockRulesTest {
    @Test
    fun `a whole batch is ordered only below the stock`() {
        assertEquals(16, StockRules.order(stored = 63, stock = 64, batch = 16))
        assertEquals(16, StockRules.order(stored = 0, stock = 1, batch = 16))
        assertEquals(0, StockRules.order(stored = 64, stock = 64, batch = 16))
        assertEquals(0, StockRules.order(stored = 5_000_000_000, stock = 64, batch = 16))
    }

    @Test
    fun `no more orders run than there may be CPUs in use`() {
        assertTrue(StockRules.mayOrder(running = 1, maxCpus = 2))
        assertFalse(StockRules.mayOrder(running = 2, maxCpus = 2))
        assertFalse(StockRules.mayOrder(running = 5, maxCpus = 2))
    }

    @Test
    fun `a new group gets the first free name`() {
        assertEquals("Group 1", StockRules.newName(emptyList()))
        assertEquals("Group 2", StockRules.newName(listOf("Group 1", "Group 3")))
    }

    @Test
    fun `search finds words in any order`() {
        assertTrue(StockRules.matches("oak planks", ""))
        assertTrue(StockRules.matches("oak planks", "pla oak"))
        assertFalse(StockRules.matches("oak planks", "oak log"))
    }
}
