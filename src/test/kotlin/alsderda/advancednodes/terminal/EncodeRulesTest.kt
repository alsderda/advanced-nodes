package alsderda.advancednodes.terminal

import alsderda.advancednodes.terminal.EncodeRules.Check
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** What the Advanced Terminal accepts from a client before it writes a recipe. */
class EncodeRulesTest {
    private val oneInput = listOf(1) + List(EncodeRules.INPUTS - 1) { 0 }
    private fun outputs(vararg counts: Int) = counts.toList() + List(EncodeRules.OUTPUTS - counts.size) { 0 }
    private fun chance(vararg on: Boolean) = on.toList() + List(EncodeRules.OUTPUTS - on.size) { false }

    @Test
    fun aProcessingRecipeNeedsBothSides() {
        assertEquals(Check.Ok, EncodeRules.checkProcessing(oneInput, outputs(1)))
        assertTrue(EncodeRules.checkProcessing(oneInput, outputs(0)) is Check.Refused)
        assertTrue(EncodeRules.checkProcessing(List(EncodeRules.INPUTS) { 0 }, outputs(1)) is Check.Refused)
    }

    @Test
    fun everySlotOfTheEditorCanBeUsed() {
        assertEquals(27, EncodeRules.INPUTS)
        assertEquals(9, EncodeRules.OUTPUTS)
        assertEquals(Check.Ok, EncodeRules.checkProcessing(List(27) { 1 }, List(9) { 1 }))
    }

    @Test
    fun badShapesAndCountsAreRefused() {
        assertTrue(EncodeRules.checkProcessing(listOf(1), outputs(1)) is Check.Refused)
        assertTrue(EncodeRules.checkProcessing(oneInput, listOf(1)) is Check.Refused)
        assertTrue(EncodeRules.checkProcessing(oneInput, outputs(EncodeRules.MAX_COUNT + 1)) is Check.Refused)
        assertTrue(EncodeRules.checkProcessing(oneInput, outputs(-1, 1)) is Check.Refused)
        assertEquals(Check.Ok, EncodeRules.checkProcessing(oneInput, outputs(EncodeRules.MAX_COUNT)))
    }

    @Test
    fun oneOutputHasToBeCertain() {
        assertTrue(EncodeRules.checkProcessing(oneInput, outputs(1), chance(true)) is Check.Refused)
        assertEquals(Check.Ok, EncodeRules.checkProcessing(oneInput, outputs(1, 1), chance(false, true)))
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
