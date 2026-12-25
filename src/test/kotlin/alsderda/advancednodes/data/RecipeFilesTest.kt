package alsderda.advancednodes.data

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** The shipped recipe, loot and model files: valid JSON, ingredients that exist, and the
 *  recipe choices the add-on documents. */
class RecipeFilesTest {

    private val resources = File("src/main/resources")
    private val recipeDir = File(resources, "data/advanced_nodes/recipe")

    private fun recipe(name: String): JsonObject =
        JsonParser.parseString(File(recipeDir, "$name.json").readText()).asJsonObject

    @Test
    fun upgradeKitTakesNetherite() {
        val key = recipe("advanced_upgrade").getAsJsonObject("key")
        val ingredients = key.entrySet().map { it.value.asString }
        assertTrue("minecraft:netherite_ingot" in ingredients) { ingredients.toString() }
        assertTrue("minecraft:name_tag" !in ingredients) { ingredients.toString() }
    }

    @Test
    fun buildingToolTakesANetherStar() {
        assertTrue(recipe("advanced_building_tool").getAsJsonObject("key").entrySet().any { it.value.asString == "minecraft:nether_star" })
    }

    @Test
    fun advancedSetIsEightSetsAroundAKit() {
        val r = recipe("advanced_processing_set")
        assertEquals("minecraft:crafting_shaped", r.get("type").asString)
        val pattern = r.getAsJsonArray("pattern").joinToString("") { it.asString }
        val key = r.getAsJsonObject("key")
        val symbols = pattern.groupingBy { it }.eachCount()
        val setSymbol = key.entrySet().single { it.value.asString == "nodeworks:processing_set" }.key.single()
        val kitSymbol = key.entrySet().single { it.value.asString == "advanced_nodes:advanced_upgrade" }.key.single()
        assertEquals(8, symbols[setSymbol])
        assertEquals(1, symbols[kitSymbol])
        assertEquals(8, r.getAsJsonObject("result").get("count").asInt)
    }

    /** Every shipped JSON parses, and every advanced_nodes item a recipe makes or uses has
     *  an item model definition and a name. */
    @Test
    fun everyFileParsesAndEveryItemIsDefined() {
        val lang = JsonParser.parseString(File(resources, "assets/advanced_nodes/lang/en_us.json").readText()).asJsonObject
        val itemDefs = File(resources, "assets/advanced_nodes/items")
        resources.walkTopDown().filter { it.isFile && it.extension == "json" }.forEach { file ->
            runCatching { JsonParser.parseString(file.readText()) }.onFailure { throw AssertionError("$file: ${it.message}") }
        }
        val ids = HashSet<String>()
        val idPattern = Regex("\"advanced_nodes:([a-z0-9_]+)\"")
        recipeDir.listFiles()!!.filter { it.isFile }.forEach { f -> idPattern.findAll(f.readText()).forEach { ids += it.groupValues[1] } }
        for (id in ids) {
            assertTrue(File(itemDefs, "$id.json").isFile) { "no item definition for $id" }
            assertTrue(lang.has("item.advanced_nodes.$id") || lang.has("block.advanced_nodes.$id")) { "no name for $id" }
        }
    }
}
