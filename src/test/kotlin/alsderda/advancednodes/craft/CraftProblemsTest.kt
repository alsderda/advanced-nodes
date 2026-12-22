package alsderda.advancednodes.craft

import damien.nodeworks.script.cpu.CpuSelection
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue

class CraftProblemsTest {
    private fun title(reason: String?) = CraftProblems.title(CraftProblems.explain(reason, "3fa9", "Iron Ingot") { if (it == "minecraft:oak_log") "Oak Log" else it })

    @Test
    fun `reasons get a title that says what is wrong`() {
        val titles = mapOf(
            "Missing ingredients: 4× Oak Log, 2× Stick. No recipe available and not enough in storage." to "Missing 4× Oak Log, 2× Stick",
            "No handler for: Iron Ingot. Bind a Processing Handler block to the recipe, or add" to "No machine for Iron Ingot",
            "Craft needs 9 unique item types, CPU only holds 4. Add more Buffer blocks or upgrade tiers." to "CPU storage too small",
            "Craft requires up to 900 items of one type in buffer, CPU only holds 256. Upgrade" to "CPU storage too small",
            "Craft needs up to 900 items in buffer at once, CPU only holds 256. Add" to "CPU storage too small",
            CpuSelection.ALL_BUSY to "All CPUs are busy",
            CpuSelection.NOT_TICKING to "CPU isn't loaded",
            CpuSelection.NO_FORMED_CPU to "CPU isn't complete",
            "Network storage full, dropped 3 × oak planks on ground" to "Storage is full",
            "Pulled 1 of minecraft:oak_log, 3 still missing" to "Missing 3× Oak Log",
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
        val text = CraftProblems.explain("Craft needs up to 900 items in buffer at once, CPU only holds 256. Add more Buffer blocks or upgrade tiers.")
        assertTrue("900" in text && "256" in text, text)
    }

    @Test
    fun `an unknown reason is passed on without the recipe's id`() {
        assertEquals("Craft failed\nHandler 'Iron Ingot' broke", CraftProblems.explain("Handler '3fa9' broke\nat line 3", "3fa9", "Iron Ingot"))
    }

    @Test
    fun `long texts are broken between words`() {
        val lines = CraftProblems.lines(CraftProblems.NO_RECIPE, 30)
        assertTrue(lines.all { it.length <= 30 }, "$lines")
        assertEquals(CraftProblems.NO_RECIPE.replace('\n', ' '), lines.joinToString(" "))
    }
}
