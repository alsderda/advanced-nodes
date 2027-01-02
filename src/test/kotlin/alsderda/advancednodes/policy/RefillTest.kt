package alsderda.advancednodes.policy

import alsderda.advancednodes.handler.RefillMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RefillTest {
    @Test
    fun modesCycleBothWaysAndRoundTrip() {
        assertEquals(listOf(RefillMode.HALF, RefillMode.CONTINUOUS, RefillMode.EMPTY), RefillMode.entries.map { it.next() })
        for (mode in RefillMode.entries) {
            assertEquals(mode, mode.next().next(back = true))
            assertEquals(mode, RefillMode.byId(mode.id))
            assertEquals(mode, RefillMode.byKey(mode.key))
        }
        assertNull(RefillMode.byId(3))
        assertEquals(RefillMode.EMPTY, RefillMode.byKey(""))
    }

    @Test
    fun halfIsMeasuredAgainstTheLargestLoad() {
        val clock = RefillClock()
        assertFalse(clock.isDue(RefillMode.HALF, 8))
        clock.refilled(64)
        assertFalse(clock.isDue(RefillMode.HALF, 33))
        assertTrue(clock.isDue(RefillMode.HALF, 32))
    }

    @Test
    fun oneBatchIsNeverHalfDone() {
        val clock = RefillClock()
        assertFalse(clock.isDue(RefillMode.HALF, 1))
        assertTrue(clock.isDue(RefillMode.HALF, 0))
    }

    @Test
    fun theOtherModesDoNotLookAtTheLoad() {
        assertTrue(RefillClock().isDue(RefillMode.CONTINUOUS, 64))
        assertFalse(RefillClock().isDue(RefillMode.EMPTY, 0))
    }

    @Test
    fun looksForRoomOnlyNowAndThen() {
        val clock = RefillClock()
        assertTrue(clock.ticks(5))
        assertFalse(clock.ticks(4 + RefillClock.INTERVAL))
        assertTrue(clock.ticks(5 + RefillClock.INTERVAL))
    }
}
