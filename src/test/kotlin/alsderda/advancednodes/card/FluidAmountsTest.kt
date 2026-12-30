package alsderda.advancednodes.card

import alsderda.advancednodes.meter.MeterSettings
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class FluidAmountsTest {
    @Test
    fun `buckets become millibuckets and back`() {
        assertEquals(4000L, FluidRules.convert(4, toFluid = true))
        assertEquals(4L, FluidRules.convert(4000, toFluid = false))
        assertEquals(5L, FluidRules.convert(4001, toFluid = false))
        assertEquals(0L, FluidRules.convert(0, toFluid = false))
    }

    @Test
    fun `a meter's amount stays within its limits`() {
        assertEquals(Int.MAX_VALUE, MeterSettings.convert(Int.MAX_VALUE, toFluid = true))
        assertEquals(2_147_484, MeterSettings.convert(Int.MAX_VALUE, toFluid = false))
    }
}
