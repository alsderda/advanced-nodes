package alsderda.advancednodes.card

import com.google.gson.JsonParser
import com.mojang.serialization.JsonOps
import damien.nodeworks.screen.widget.RelDir
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CraftingCardSettingsTest {

    @Test
    fun aPlainCardKeepsOnlyRecipes() {
        val wild = CraftingCardSettings(listOf("a", "", "a", "b"), true, " Smelting ", RelDir.UP, RelDir.DOWN, true, true)
        assertEquals(CraftingCardSettings(listOf("a", "b")), wild.sane(advanced = false))
        assertEquals(CraftingCardSettings(listOf("a", "b"), true, "smelting", RelDir.UP, RelDir.DOWN, true, true), wild.sane(advanced = true))
    }

    @Test
    fun savedSettingsReadBack() {
        val s = CraftingCardSettings(listOf("recipe_1"), true, "smelting", RelDir.UP, null, true, true)
        val json = CraftingCardSettings.CODEC.encodeStart(JsonOps.INSTANCE, s).getOrThrow()
        assertEquals(s, CraftingCardSettings.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow())
    }

    @Test
    fun unknownSidesFallBackToTheTouchedOne() {
        val json = JsonParser.parseString("""{"recipes":["x"],"insert_face":"SIDEWAYS"}""")
        assertEquals(CraftingCardSettings(listOf("x")), CraftingCardSettings.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow())
    }
}
