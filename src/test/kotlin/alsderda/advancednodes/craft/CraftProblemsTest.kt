package alsderda.advancednodes.craft

import alsderda.advancednodes.EnglishTexts
import damien.nodeworks.script.cpu.CpuSelection
import net.minecraft.network.chat.Component
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue

class CraftProblemsTest {
    companion object {
        @JvmStatic
        @BeforeAll
        fun texts() = EnglishTexts.use()
    }

    private fun title(reason: String?) = CraftProblems.explain(reason, "3fa9", Component.literal("Iron Ingot")) {
        Component.literal(if (it == "minecraft:oak_log") "Oak Log" else it)
    }.title.string

    @Test
    fun `reasons get a title that says what is wrong`() {
        val titles = mapOf(
            "Missing ingredients: 4× Oak Log, 2× Stick. No recipe available and not enough in storage." to "Missing 4× Oak Log, 2× Stick",
            "No handler for: Iron Ingot. Bind a Processing Handler block to the recipe, or add" to "No machine for Iron Ingot",
            "Craft needs 9 unique item types, CPU only holds 4. Add more Buffer blocks or upgrade tiers." to "CPU storage too small",
            "Craft needs up to 900 items in buffer at once, CPU only holds 256. Add" to "CPU storage too small",
            CpuSelection.ALL_BUSY to "All CPUs are busy",
            CpuSelection.NOT_TICKING to "CPU isn't loaded",
            CpuSelection.NO_FORMED_CPU to "CPU isn't complete",
            "Network storage full, dropped 3 × oak planks on ground" to "Storage is full",
            "Network storage has no room for 4 × Oak Planks." to "Storage is full",
            "No Storage Card takes Oak Planks." to "No storage for it",
            "No Storage Card on channel light_blue takes Oak Planks." to "No storage for it",
            "Pulled 1 of minecraft:oak_log, 3 still missing" to "Missing 3× Oak Log",
            "Pulled 500 mB of Lava, 1500 mB still missing" to "Missing 1500 mB Lava",
            "Handler '3fa9' never appeared after 50 retries (no handler)." to "No machine for Iron Ingot",
            "Processing handler '3fa9' couldn't progress for 50 retries (full)." to "Machine takes no items",
            "Processing handler failed: 3fa9" to "Machine didn't finish",
            "Block handler '3fa9' failed: no output storage cards on micro-network with channel light_blue" to "Machine has no output",
            "Cancelled by player" to "Cancelled",
            null to "Craft failed",
        )
        for ((reason, title) in titles) assertEquals(title, title(reason), reason)
    }

    @Test
    fun `details have the numbers`() {
        val text = CraftProblems.explain("Craft needs up to 900 items in buffer at once, CPU only holds 256. Add more Buffer blocks or upgrade tiers.").details!!.string
        assertTrue("900" in text && "256" in text, text)
    }

    @Test
    fun `the handler of a failed step is named`() {
        for (handler in listOf("Processing Handler at -12, 64, 7", "Crafting Card at 1, 2, 3 (up side)", "Scripting Terminal at 1, 2, 3 in the nether")) {
            val lines = CraftProblems.explain("Making Disc: Cat with the $handler: Process input missing: minecraft:stick x4 (buffer has 0)")
            assertEquals("Ingredients ran out", lines.title.string)
            assertTrue(lines.details!!.string.endsWith("\nHandled by the $handler."), lines.details!!.string)
        }
    }

    @Test
    fun `an unknown reason is passed on without the recipe's id`() {
        assertEquals(listOf("Craft failed", "Handler 'Iron Ingot' broke"), CraftProblems.explain("Handler '3fa9' broke\nat line 3", "3fa9", Component.literal("Iron Ingot")).lines())
    }

    @Test
    fun `long texts are broken between words`() {
        val text = CraftProblems.NO_RECIPE.details!!.string
        val lines = Problem.wrap(text, 30)
        assertTrue(lines.all { it.length <= 30 }, "$lines")
        assertEquals(text, lines.joinToString(" "))
    }
}
