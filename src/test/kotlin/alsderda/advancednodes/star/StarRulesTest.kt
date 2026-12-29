package alsderda.advancednodes.star

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StarRulesTest {
    private val max32 = StarLimit.BITS_32.max
    private val max64 = StarLimit.BITS_64.max

    @Test
    fun theCostFollowsTheLargestCount() {
        assertEquals(5, StarRules.cost(1))
        assertEquals(1_865, StarRules.cost(1_000_000))
        assertEquals(50_000, StarRules.cost(max32))
        assertEquals(338_758, StarRules.cost(1_000_000_000_000))
        assertEquals(50_000_000, StarRules.cost(max64))
        assertEquals(StarRules.cost(1), StarRules.cost(0))
        val counts = generateSequence(1L) { it * 2 }.takeWhile { it > 0 }.toList()
        assertEquals(63, counts.size)
        counts.zipWithNext { less, more -> assertTrue(StarRules.cost(less) < StarRules.cost(more)) { "$less and $more" } }
    }

    @Test
    fun aFluidSlotTakesFourStars() {
        assertEquals(256, StarRules.slots(StarRules.MAX_STARS, fluids = false))
        assertEquals(64, StarRules.slots(StarRules.MAX_STARS, fluids = true))
        assertEquals(listOf(0, 0, 1, 1, 2), listOf(0, 3, 4, 7, 8).map { StarRules.slots(it, fluids = true) })
    }

    @Test
    fun onlyWholeSlotsUseUpStars() {
        assertEquals(3, StarRules.starsUsed(0, 3, fluids = false))
        assertEquals(6, StarRules.starsUsed(250, 64, fluids = false))
        assertEquals(0, StarRules.starsUsed(256, 64, fluids = false))
        assertEquals(0, StarRules.starsUsed(0, 3, fluids = true))
        assertEquals(8, StarRules.starsUsed(0, 11, fluids = true))
        // Three are left over from when it was for items.
        assertEquals(1, StarRules.starsUsed(3, 1, fluids = true))
        assertEquals(0, StarRules.starsUsed(5, 2, fluids = true))
        assertEquals(6, StarRules.starsUsed(250, 64, fluids = true))
    }

    @Test
    fun theCapacityOnlyShrinksWithTheEnergy() {
        assertEquals(50_000_000, StarRules.capacity(50_000, 0))
        assertEquals(50_000_000, StarRules.capacity(5, 50_000_000))
        assertEquals(49_999_995, StarRules.capacity(5, 49_999_995))
        assertEquals(5_000, StarRules.capacity(5, 100))
    }

    @Test
    fun whatIsAboveTheLimitIsLost() {
        assertEquals(64, StarRules.add(0, 64, StarLimit.BITS_32))
        assertEquals(max32, StarRules.add(max32 - 10, 64, StarLimit.BITS_32))
        assertEquals(max32, StarRules.add(max32, 64, StarLimit.BITS_32))
        assertEquals(max32 + 64, StarRules.add(max32, 64, StarLimit.BITS_64))
        assertEquals(max64, StarRules.add(max64 - 10, Int.MAX_VALUE, StarLimit.BITS_64))
    }

    @Test
    fun aLimitHasToFitWhatIsStored() {
        assertTrue(StarRules.fits(0, StarLimit.BITS_32))
        assertTrue(StarRules.fits(max32, StarLimit.BITS_32))
        assertFalse(StarRules.fits(max32 + 1, StarLimit.BITS_32))
        assertTrue(StarRules.fits(max64, StarLimit.BITS_64))
    }

    @Test
    fun whatIsAlreadyAboveTheLimitStays() {
        assertEquals(max32 + 1000, StarRules.add(max32 + 1000, 64, StarLimit.BITS_32))
    }

    @Test
    fun twoPlayersCanChangeTheRules() {
        val shown = listOf("a", "b")
        assertEquals(listOf("a", "c"), StarRules.merge(shown, shown, listOf("a", "c")))
        // The other one added c and removed a meanwhile.
        assertEquals(listOf("b", "c", "d"), StarRules.merge(listOf("b", "c"), shown, listOf("a", "b", "d")))
        assertEquals(listOf("c", "b2"), StarRules.merge(listOf("b", "c"), shown, listOf("a", "b2")))
        assertEquals(listOf("c"), StarRules.merge(listOf("a", "c"), shown, listOf("b")))
        assertEquals(listOf("a", "b", "c"), StarRules.merge(listOf("a", "b", "c"), shown, listOf("a", "b", "c")))
    }
}
