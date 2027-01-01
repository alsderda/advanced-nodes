package alsderda.advancednodes.interfaces

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CraftLinesTest {
    private val crafts = listOf("old a" to setOf("a"), "old" to emptySet(), "b" to setOf("b"), "a and b" to setOf("a", "b"), "new" to emptySet())

    private fun order(line: String) = CraftLines.order(line, crafts) { it.second }.map { it.first }

    @Test
    fun aNamedCardFeedsItsOwnLineFirstAndNeverAnother() {
        assertEquals(listOf("old a", "a and b", "old", "new"), order("a"))
        assertEquals(listOf("b", "a and b", "old", "new"), order("b"))
    }

    @Test
    fun aCardWithoutANameLeavesTheLinesForLast() {
        assertEquals(listOf("old", "new", "old a", "b", "a and b"), order(CraftLines.NONE))
    }

    @Test
    fun namesIgnoreCaseAndSpacesAround() {
        assertEquals("line 1", CraftLines.normalize(" Line 1 "))
        assertEquals(CraftLines.NONE, CraftLines.normalize("  "))
        assertEquals(CraftLines.NONE, CraftLines.normalize(null))
    }
}
