package alsderda.advancednodes

import alsderda.advancednodes.craft.CraftProblems
import damien.nodeworks.script.cpu.CpuSelection
import net.minecraft.network.chat.Component
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.io.File
import java.lang.classfile.ClassFile
import java.lang.classfile.constantpool.StringEntry
import java.util.zip.ZipFile

/** Nodeworks still says what the add-on looks for in its texts. */
class NodeworksTextsTest {
    companion object {
        /** How a compiled string template marks where a value goes. */
        private const val VALUE = '\u0001'

        /** Every string in Nodeworks' classes, with a 1 for each value filled in. */
        private val said: Set<String> by lazy {
            val jar = File(CpuSelection::class.java.protectionDomain.codeSource.location.toURI())
            ZipFile(jar).use { zip ->
                zip.stream().filter { it.name.endsWith(".class") }.toList().flatMapTo(HashSet()) { entry ->
                    ClassFile.of().parse(zip.getInputStream(entry).readBytes()).constantPool()
                        .filterIsInstance<StringEntry>().map { it.stringValue().replace(VALUE, '1') }
                }
            }
        }

        @JvmStatic
        @BeforeAll
        fun texts() = EnglishTexts.use()
    }

    @Test
    fun `the texts looked for are there`() {
        assertEquals(emptyList<String>(), NodeworksTexts.ALL.filter { text -> said.none { text in it } })
    }

    @Test
    fun `every explained reason is one Nodeworks gives`() {
        assertEquals(emptyList<String>(), CraftProblems.RULES.filter { rule -> said.none { rule.pattern.containsMatchIn(it) } }.map { it.pattern.pattern })
    }

    @Test
    fun `every explanation has its text and values`() {
        for (rule in CraftProblems.RULES) {
            val reason = said.firstOrNull { rule.pattern.containsMatchIn(it) } ?: continue
            for (part in CraftProblems.explain(reason, item = Component.literal("Stick")).let { listOf(it.title, it.details!!) }) {
                assertFalse("%s" in part.string || "problem." in part.string, part.string)
                assertTrue(part.string.isNotBlank())
            }
        }
    }
}
