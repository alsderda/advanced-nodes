package alsderda.advancednodes.star

import org.junit.jupiter.api.Assertions.assertEquals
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
    fun aLowerLimitKeepsWhatIsStored() {
        assertEquals(max32 + 1000, StarRules.add(max32 + 1000, 64, StarLimit.BITS_32))
    }
}
