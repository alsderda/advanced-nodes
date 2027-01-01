package alsderda.advancednodes.client

import alsderda.advancednodes.screen.AdvancedHandlerOpenData.TagEntry
import damien.nodeworks.screen.ProcessingHandlerOpenData.AvailableSet
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RecipePickerTest {
    private fun recipe(name: String, owner: String = "") =
        RecipePicker.Recipe(AvailableSet(name, emptyList(), emptyList()), owner, "ore")

    @Test
    fun claimedRecipesDoNotUseUpTheLabelLimit() {
        val recipes = listOf(recipe("c"), recipe("a", "elsewhere"), recipe("b"))
        val tags = listOf(TagEntry("ore", 3, emptyList(), ""))
        val preview = RecipePicker.labelPreviews(recipes, tags, 1).getValue("ore")
        assertEquals(listOf("b"), preview.recipes.map { it.set.name })
        assertFalse(preview.partial)
        assertEquals(2, RecipePicker.labelPreviews(recipes, tags, 0).getValue("ore").recipes.size)
    }

    @Test
    fun aLabelCanBeMissingSomeOrAllOfItsRecipesFromTheMenu() {
        val tags = listOf(TagEntry("ore", 2, emptyList(), ""), TagEntry("wood", 1, emptyList(), ""))
        val previews = RecipePicker.labelPreviews(listOf(recipe("a")), tags, 0)
        assertTrue(previews.getValue("ore").partial)
        assertTrue(previews.getValue("wood").partial)
    }
}
