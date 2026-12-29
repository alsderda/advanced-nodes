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
    fun itStartsWithFourSlots() {
        assertEquals(4, StarRules.slots(0))
        assertEquals(256, StarRules.slots(StarRules.MAX_STARS))
    }

    @Test
    fun fluidsAndTheHigherLimitTakeMoreSlots() {
        assertEquals(listOf(1, 16, 4, 64), listOf(false, true).flatMap { fluids -> StarLimit.entries.map { StarRules.slotsEach(fluids, it) } })
        fun room(stars: Int) = listOf(false, true).flatMap { fluids -> StarLimit.entries.map { StarRules.room(stars, fluids, it) } }
        assertEquals(listOf(4, 0, 1, 0), room(0))
        assertEquals(listOf(15, 0, 3, 0), room(11))
        assertEquals(listOf(16, 1, 4, 0), room(12))
        assertEquals(listOf(64, 4, 16, 1), room(60))
        assertEquals(listOf(256, 16, 64, 4), room(StarRules.MAX_STARS))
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
        fun canLimit(limit: StarLimit, largest: Long, used: Int = 1, stars: Int = 12, fluids: Boolean = false) = StarRules.canLimit(limit, largest, used, stars, fluids)
        assertTrue(canLimit(StarLimit.BITS_32, max32))
        assertFalse(canLimit(StarLimit.BITS_32, max32 + 1))
        assertTrue(canLimit(StarLimit.BITS_64, max64))
        assertFalse(canLimit(StarLimit.BITS_64, 1, used = 2))
        assertFalse(canLimit(StarLimit.BITS_64, 1, stars = 11))
        assertFalse(canLimit(StarLimit.BITS_64, 1, fluids = true))
        // While it is empty, it can also be chosen before the stars are there.
        assertTrue(canLimit(StarLimit.BITS_64, 0, used = 0, stars = 0))
    }

    @Test
    fun whatIsThereIsNeverLost() {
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
