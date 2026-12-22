package alsderda.advancednodes.client

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals

class FilterSuggestionsTest {
    private val items = listOf("minecraft:dark_oak_log", "minecraft:logbook", "minecraft:stone")
    private val tags = listOf("c:stripped_logs", "logistics:tools", "minecraft:logs", "minecraft:planks")

    private fun of(typed: String) = FilterSuggestions.of(items, tags, typed)

    @Test
    fun `a hash offers only tags, by name before mod`() =
        assertEquals(listOf("#minecraft:logs", "#logistics:tools", "#c:stripped_logs"), of("#log"))

    @Test
    fun `plain text offers items and tags`() =
        assertEquals(listOf("#minecraft:logs", "minecraft:logbook", "#logistics:tools", "minecraft:dark_oak_log", "#c:stripped_logs"), of("Log"))

    @Test
    fun `an empty field offers the tags`() = assertEquals(tags.map { "#$it" }, of(""))

    @Test
    fun `what is typed in full is not offered again`() = assertEquals(emptyList<String>(), of("#minecraft:planks"))
}
