package alsderda.advancednodes.policy

import alsderda.advancednodes.handler.ParallelMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ParallelTest {
    @Test
    fun modesCycleBothWaysAndRoundTrip() {
        val modes = listOf(ParallelMode.OFF, ParallelMode.PER_INPUT_CARD, ParallelMode.ON)
        modes.forEachIndexed { index, mode ->
            assertEquals(modes[(index + 1) % modes.size], mode.next())
            assertEquals(mode, mode.next().next(back = true))
            assertEquals(mode, ParallelMode.byId(mode.id))
            assertEquals(mode, ParallelMode.of(mode != ParallelMode.OFF, mode.key))
        }
        assertNull(ParallelMode.byId(3))
        assertEquals(ParallelMode.OFF, ParallelMode.of(false, ""))
        assertEquals(ParallelMode.ON, ParallelMode.of(true, ""))
    }

    private class Card(val machine: Int, val busy: Boolean = false)

    private fun choices(vararg inputs: List<Card>) = CardChoice.choices(
        inputs.toList(), { it.machine }, { 0 }, { !it.busy }, { true }, { _, _ -> true },
    ).toList()

    @Test
    fun busyCardDoesNotBlockAnotherCardOnTheSameMachine() {
        val free = Card(1)
        assertEquals(listOf(listOf(free)), choices(listOf(Card(1, busy = true), free)))
    }

    @Test
    fun keepInputsTogetherIfAMachineTakesBoth() {
        val a = Card(1)
        val b = Card(2)
        val shared = Card(3)
        assertEquals(listOf(listOf(shared, shared)), choices(listOf(a, shared), listOf(b, shared)))
        val busy = Card(3, busy = true)
        assertEquals(emptyList<List<Card>>(), choices(listOf(a, busy), listOf(b, busy)))
        assertEquals(listOf(listOf(a, b)), choices(listOf(a), listOf(b)))
    }
}
