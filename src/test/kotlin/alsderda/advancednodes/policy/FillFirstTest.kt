package alsderda.advancednodes.policy

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Distributed off. The smoke server runs the same cases through Nodeworks' machine bank. */
class FillFirstTest {

    @Test
    fun eachMachineFillsBeforeTheNext() {
        assertArrayEquals(longArrayOf(16, 24, 0), FillFirst.plan(40, longArrayOf(16, 64, 64), IntArray(3)))
    }

    @Test
    fun oneMachineTakesTheWholeCallWhenItCan() {
        assertArrayEquals(longArrayOf(40, 0, 0, 0), FillFirst.plan(40, LongArray(4) { 64 }, IntArray(4)))
    }

    @Test
    fun priorityStillComesFirst() {
        assertArrayEquals(longArrayOf(32, 0, 8), FillFirst.plan(40, longArrayOf(64, 64, 8), intArrayOf(0, 0, 5)))
    }

    @Test
    fun machinesWithoutRoomAreSkipped() {
        assertArrayEquals(longArrayOf(0, 40, 0), FillFirst.plan(40, longArrayOf(0, 64, 64), IntArray(3)))
        assertArrayEquals(longArrayOf(0, 0), FillFirst.plan(0, longArrayOf(8, 8), IntArray(2)))
    }

    @Test
    fun probingStopsOnceTheProbedMachinesHoldEveryBatch() {
        assertTrue(FillFirst.probedEnough(40, longArrayOf(64), intArrayOf(0), 0))
        assertFalse(FillFirst.probedEnough(40, longArrayOf(16), intArrayOf(0), 0))
        assertTrue(FillFirst.probedEnough(40, longArrayOf(16, 24), intArrayOf(0, 0), 0))
    }

    @Test
    fun aProbedMachineBelowTheNextOneDoesNotCount() {
        // The next machine could be at priority 5, ahead of the probed one at 0.
        assertFalse(FillFirst.probedEnough(40, longArrayOf(64), intArrayOf(0), 5))
        assertTrue(FillFirst.probedEnough(40, longArrayOf(64), intArrayOf(5), 5))
    }

    @Test
    fun idleMachinesComeFirstWithinAPriority() {
        data class M(val name: String, val priority: Int, val busy: Boolean)
        val machines = listOf(M("a", 5, true), M("b", 5, false), M("c", 0, false), M("d", 0, true), M("e", 0, false))
        assertEquals(listOf("b", "a", "c", "e", "d"), FillFirst.idleFirst(machines, { it.priority }, { it.busy }).map { it.name })
    }
}
