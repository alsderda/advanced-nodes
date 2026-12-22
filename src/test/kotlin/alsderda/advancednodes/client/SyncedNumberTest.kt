package alsderda.advancednodes.client

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue

class SyncedNumberTest {
    @Test
    fun `it is unknown until the server sent it, and showing it sends nothing back`() {
        val number = SyncedNumber()
        assertNull(number.value)
        number.tick(8)
        assertEquals(8, number.value)
        assertFalse(number.edit(8))
    }

    @Test
    fun `an older number from the server does not undo an edit`() {
        val number = SyncedNumber()
        number.tick(1)
        assertTrue(number.edit(4))
        number.tick(1)
        assertTrue(number.edit(5))
        number.tick(4)
        assertEquals(5, number.value)
    }

    @Test
    fun `going back to the old number before the server answered is sent too`() {
        val number = SyncedNumber()
        number.tick(1)
        assertTrue(number.edit(4))
        assertTrue(number.edit(1))
    }

    @Test
    fun `the server has the last word`() {
        val number = SyncedNumber()
        number.tick(1)
        number.edit(4)
        repeat(SyncedNumber.ECHO_TICKS + 1) { number.tick(2) }
        assertEquals(2, number.value)
    }
}
