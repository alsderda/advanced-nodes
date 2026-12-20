package alsderda.advancednodes.policy

import damien.nodeworks.script.cpu.MachineDispatch
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DispatchPolicyTest {
    @Test
    fun distributedSpreadsInCardOrder() {
        assertEquals(MachineDispatch.DEFAULT, DispatchPolicy.of(true))
        assertTrue(DispatchPolicy.of(true).spread)
        assertFalse(DispatchPolicy.of(true).idleFirst)
    }

    @Test
    fun offFillsOneMachineAtATimeIdleFirst() {
        val policy = DispatchPolicy.of(false)
        assertFalse(policy.spread)
        assertTrue(policy.idleFirst)
    }
}
