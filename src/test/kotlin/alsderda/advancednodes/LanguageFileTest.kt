package alsderda.advancednodes

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/** Every text the code asks for is in the language file. */
class LanguageFileTest {
    private val keys = EnglishTexts.ALL.keys.filter { it.startsWith(PREFIX) }.map { it.removePrefix(PREFIX) }

    /** The keys in [source]: the strings in the first argument of each call to [function]. */
    private fun asked(source: String, function: String): List<String> = Regex("""(?<![\w.`])$function\(""").findAll(source).flatMap { call ->
        var depth = 0
        var quoted = false
        val argument = source.drop(call.range.last + 1).takeWhile {
            if (it == '"') quoted = !quoted
            if (!quoted && it in "({[") depth++
            if (!quoted && it in ")}]") depth--
            depth >= 0 && (quoted || depth > 0 || it != ',')
        }
        // What a key is compared with is no key.
        STRING.findAll(argument.replace(Regex("""[=!]= *"[^"]*""""), "")).map { it.groupValues[1] }
    }.toList()

    @Test
    fun `every text the code asks for is there`() {
        val asked = File("src/main/kotlin").walk().filter { it.extension == "kt" }.flatMap { file ->
            val source = file.readText()
            listOf("text", "tr", "trLines").flatMap { asked(source, it) }.map { it to file.name }
        }.toList()
        assertTrue(asked.size > 150) { "only ${asked.size} found" }
        val missing = asked.filter { (key, _) ->
            // A part that is only known in the game can be anything.
            val pattern = Regex(key.split(TEMPLATE).joinToString(".+") { Regex.escape(it) })
            keys.none(pattern::matches)
        }
        assertEquals(emptyList<Any>(), missing)
    }

    @Test
    fun `placeholders are ones Minecraft fills in`() {
        assertEquals(emptyMap<String, String>(), EnglishTexts.ALL.filterValues { '%' in it.replace("%s", "") })
    }

    private companion object {
        const val PREFIX = "gui.advanced_nodes."
        val STRING = Regex(""""([^"]*)"""")
        val TEMPLATE = Regex("""\$\{[^}]*}|\$\w+""")
    }
}
