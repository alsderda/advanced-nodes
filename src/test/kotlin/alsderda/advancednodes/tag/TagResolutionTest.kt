package alsderda.advancednodes.tag

import alsderda.advancednodes.tag.TagResolution.Copy
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TagResolutionTest {

    @Test
    fun copiesOfOneRecipeShareTheAlphabeticallyFirstTag() {
        val a = listOf(Copy("r1", "smoking"), Copy("r1", "smelting"), Copy("r2", "ore"))
        val b = a.reversed()
        assertEquals(mapOf("r1" to "smelting", "r2" to "ore"), TagResolution.unify(a))
        assertEquals(TagResolution.unify(a), TagResolution.unify(b))
    }

    @Test
    fun untaggedCopyJoinsItsTaggedTwinAndUntaggedRecipesAreLeftOut() {
        val copies = listOf(Copy("r1", ""), Copy("r1", "smelting"), Copy("r2", ""))
        assertEquals(mapOf("r1" to "smelting"), TagResolution.unify(copies))
    }

    @Test
    fun resolveListsTheTagsRecipesSorted() {
        val byName = mapOf("rB" to "smelting", "rA" to "smelting", "rC" to "ore")
        assertEquals(listOf("rA", "rB"), TagResolution.resolve(byName, "smelting") { false })
        assertEquals(emptyList<String>(), TagResolution.resolve(byName, "") { false })
        assertEquals(emptyList<String>(), TagResolution.resolve(byName, "missing") { false })
    }

    @Test
    fun aNameBindingElsewhereOutranksTheTag() {
        val byName = mapOf("rA" to "smelting", "rB" to "smelting")
        assertEquals(listOf("rB"), TagResolution.resolve(byName, "smelting") { it == "rA" })
        assertEquals(listOf("rA"), TagResolution.resolve(byName, "smelting", most = 1) { false })
        assertEquals(listOf("rB"), TagResolution.resolve(byName, "smelting", most = 1) { it == "rA" })
    }

    @Test
    fun countsPerTag() {
        val byName = mapOf("rA" to "smelting", "rB" to "smelting", "rC" to "ore")
        assertEquals(mapOf("smelting" to 2, "ore" to 1), TagResolution.counts(byName))
    }
}
