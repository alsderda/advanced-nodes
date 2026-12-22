package alsderda.advancednodes.terminal

import alsderda.advancednodes.terminal.EncodeRules.Check
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** What the Advanced Terminal accepts from a client before it writes a recipe. */
class EncodeRulesTest {
    private val oneInput = listOf(1) + List(8) { 0 }

    @Test
    fun aProcessingRecipeNeedsBothSides() {
        assertEquals(Check.Ok, EncodeRules.checkProcessing(oneInput, listOf(1, 0, 0)))
        assertTrue(EncodeRules.checkProcessing(oneInput, listOf(0, 0, 0)) is Check.Refused)
        assertTrue(EncodeRules.checkProcessing(List(9) { 0 }, listOf(1, 0, 0)) is Check.Refused)
    }

    @Test
    fun badShapesAndCountsAreRefused() {
        assertTrue(EncodeRules.checkProcessing(listOf(1), listOf(1, 0, 0)) is Check.Refused)
        assertTrue(EncodeRules.checkProcessing(oneInput, listOf(1)) is Check.Refused)
        assertTrue(EncodeRules.checkProcessing(oneInput, listOf(EncodeRules.MAX_COUNT + 1, 0, 0)) is Check.Refused)
        assertTrue(EncodeRules.checkProcessing(oneInput, listOf(-1, 1, 0)) is Check.Refused)
        assertEquals(Check.Ok, EncodeRules.checkProcessing(oneInput, listOf(EncodeRules.MAX_COUNT, 0, 0)))
    }

    @Test
    fun oneOutputHasToBeCertain() {
        assertTrue(EncodeRules.checkProcessing(oneInput, listOf(1, 0, 0), listOf(true, false, false)) is Check.Refused)
        assertEquals(Check.Ok, EncodeRules.checkProcessing(oneInput, listOf(1, 1, 0), listOf(false, true, false)))
    }

    @Test
    fun anEmptyGridIsNotARecipe() {
        assertTrue(EncodeRules.checkCrafting(List(9) { true }) is Check.Refused)
        assertEquals(Check.Ok, EncodeRules.checkCrafting(List(9) { it != 4 }))
    }

    @Test
    fun theFirstFreeSlotIsUsed() {
        assertNull(EncodeRules.firstFree(emptyList()))
        assertNull(EncodeRules.firstFree(listOf(listOf(false, false))))
        assertEquals(1 to 2, EncodeRules.firstFree(listOf(listOf(false, false), listOf(false, false, true))))
    }
}
