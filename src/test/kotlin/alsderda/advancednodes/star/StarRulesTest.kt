package alsderda.advancednodes.star

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StarRulesTest {
    private val max32 = StarLimit.BITS_32.max
    private val max64 = StarLimit.BITS_64.max

    @Test
    fun theCostFollowsTheLargestCount() {
        assertEquals(50_000, StarRules.cost(max32))
        assertEquals(50_000_000, StarRules.cost(max64))
        assertEquals(StarRules.cost(1), StarRules.cost(0))
        assertTrue(StarRules.cost(1) > 0)
        val counts = generateSequence(1L) { it * 2 }.takeWhile { it > 0 }.toList()
        assertEquals(63, counts.size)
        counts.zipWithNext { less, more -> assertTrue(StarRules.cost(less) < StarRules.cost(more)) { "$less and $more" } }
    }

    @Test
    fun theCapacityOnlyShrinksWithTheEnergy() {
        assertEquals(50_000_000, StarRules.capacity(50_000, 0))
        assertEquals(50_000_000, StarRules.capacity(62, 50_000_000))
        assertEquals(49_999_938, StarRules.capacity(62, 49_999_938))
        assertEquals(62_000, StarRules.capacity(62, 100))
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
