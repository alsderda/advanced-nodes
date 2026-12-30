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
        // A billion buckets.
        assertEquals(Int.MAX_VALUE, StockRules.order(stored = 0, stock = 1_000_000_000_000, batch = 1_000_000_000_000))
    }

    @Test
    fun `no more orders run than there may be CPUs in use`() {
        assertTrue(StockRules.mayOrder(running = 1, maxCpus = 2))
        assertFalse(StockRules.mayOrder(running = 2, maxCpus = 2))
        assertFalse(StockRules.mayOrder(running = 5, maxCpus = 2))
    }

    @Test
    fun `a new group gets the first free name`() {
        assertEquals("Group 1", StockRules.newName(emptyList()) { "Group $it" })
        assertEquals("Group 2", StockRules.newName(listOf("Group 1", "Group 3")) { "Group $it" })
    }

    @Test
    fun `search finds words in any order`() {
        assertTrue(StockRules.matches("oak planks", ""))
        assertTrue(StockRules.matches("oak planks", "pla oak"))
        assertFalse(StockRules.matches("oak planks", "oak log"))
    }

    @Test
    fun `items of a group are listed by name or by status`() {
        val items = listOf("Stone" to StockState.STOCKED, "glass" to StockState.PROBLEM, "Dirt" to StockState.CRAFTING, "Clay" to StockState.PROBLEM)
        fun list(byStatus: Boolean, only: StockState?) = StockRules.arrange(items, byStatus, only, { it.first }, { it.second }).map { it.first }
        assertEquals(listOf("Clay", "Dirt", "glass", "Stone"), list(false, null))
        assertEquals(listOf("Clay", "glass", "Dirt", "Stone"), list(true, null))
        assertEquals(listOf("Clay", "glass"), list(false, StockState.PROBLEM))
        assertEquals(emptyList<String>(), list(true, StockState.WAITING))
        assertEquals(StockState.entries.toSet(), StockState.BY_URGENCY.toSet())
    }

    @Test
    fun `groups sort by name, numbers by value`() {
        assertEquals(listOf("Group 2", "group 3", "Group 10", "wool", "Zinc"),
            listOf("Zinc", "Group 10", "wool", "group 3", "Group 2").sortedBy(StockRules::sortKey))
    }
}
