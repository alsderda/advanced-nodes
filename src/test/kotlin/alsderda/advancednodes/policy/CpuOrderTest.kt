package alsderda.advancednodes.policy

import damien.nodeworks.script.cpu.CpuSelection
import damien.nodeworks.script.cpu.CpuSelection.Stats
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

/**
 * Advanced Nodes' smallest-first CPU order. The Mixin that puts it into
 * [CpuSelection.select] needs a running game, the smoke server checks selection with it.
 */
class CpuOrderTest {

    @Test
    fun onlyReplacesNodeworksOrderWhileOn() {
        fun order() = CpuOrder.orderFor(CpuSelection.ORDER)
        assertSame(CpuSelection.ORDER, order())
        assertSame(CpuSelection.ORDER, CpuOrder.picking(false, ::order))
        assertSame(CpuOrder.SMALLEST_FIRST, CpuOrder.picking(true, ::order))
        assertThrows(IllegalStateException::class.java) { CpuOrder.picking(true) { error("no CPU") } }
        assertSame(CpuSelection.ORDER, order())
    }

    private fun stats(buffer: Long, throttle: Float = 1.0f, threads: Int = 1, pos: Long = 0L) =
        Stats(buffer, throttle, threads, pos)

    // ---- ORDER ----------------------------------------------------------

    @Test
    fun smallestBufferComesFirst() {
        val huge = stats(300_000)
        val small = stats(1_000)
        val mid = stats(20_000)
        assertEquals(listOf(small, mid, huge), listOf(huge, small, mid).sortedWith(CpuOrder.SMALLEST_FIRST))
    }

    @Test
    fun smallerBufferBeatsFasterCpu() {
        val bigFast = stats(300_000, throttle = 1.5f, threads = 9)
        val smallSlow = stats(1_000, throttle = 0.5f, threads = 1)
        assertEquals(smallSlow, listOf(bigFast, smallSlow).sortedWith(CpuOrder.SMALLEST_FIRST).first())
    }

    @Test
    fun equalBuffersPreferHigherThrottleThenMoreThreads() {
        val slow = stats(1_000, throttle = 0.8f, threads = 9, pos = 1)
        val fastFewThreads = stats(1_000, throttle = 1.2f, threads = 1, pos = 2)
        val fastManyThreads = stats(1_000, throttle = 1.2f, threads = 5, pos = 3)
        assertEquals(
            listOf(fastManyThreads, fastFewThreads, slow),
            listOf(slow, fastFewThreads, fastManyThreads).sortedWith(CpuOrder.SMALLEST_FIRST),
        )
    }

    @Test
    fun identicalCpusAreOrderedByPosition() {
        val a = stats(1_000, pos = 5)
        val b = stats(1_000, pos = -3)
        assertEquals(listOf(b, a), listOf(a, b).sortedWith(CpuOrder.SMALLEST_FIRST))
        assertEquals(listOf(b, a), listOf(b, a).sortedWith(CpuOrder.SMALLEST_FIRST))
    }
}
