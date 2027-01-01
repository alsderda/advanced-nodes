package alsderda.advancednodes.star

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StarLookTest {
    @Test
    fun oneToSixStarsCircleInIt() {
        val first = (0..252).groupBy { StarLook.countOf(it, 252) }.mapValues { (_, stars) -> stars.first() }
        assertEquals(mapOf(1 to 0, 2 to 3, 3 to 9, 4 to 27, 5 to 83, 6 to 252), first)
        // The config can leave no room for any, or less than were put in before.
        assertEquals(6, StarLook.countOf(0, 0))
        assertEquals(6, StarLook.countOf(300, 252))
        assertEquals(1, StarLook.countOf(0, 1))
    }

    @Test
    fun theyGetBrighterWithWhatIsInIt() {
        assertEquals(0, StarLook.glowOf(0.0))
        assertEquals(StarLook.MAX_GLOW, StarLook.glowOf(Int.MAX_VALUE.toDouble()))
        assertEquals(StarLook.MAX_GLOW, StarLook.glowOf(Long.MAX_VALUE * 256.0))
        val amounts = generateSequence(1.0) { it * 2 }.take(31).toList()
        amounts.zipWithNext { less, more -> assertTrue(StarLook.glowOf(less) < StarLook.glowOf(more)) { "$less and $more" } }
    }

    @Test
    fun aNewLookComesSmoothly() {
        val shown = ShownLook()
        shown.update(0.0)
        assertEquals(1f, shown.count)
        shown.set(StarLook(3, StarLook.MAX_GLOW))
        shown.update(5.0)
        assertTrue(shown.count > 1f && shown.count < 3f && shown.brightness > 0f && shown.brightness < 1f)
        val count = shown.count
        shown.update(5.0)
        assertEquals(count, shown.count)
        for (now in 10..200 step 5) shown.update(now.toDouble())
        assertEquals(3f, shown.count)
        assertEquals(1f, shown.brightness)
        // Nobody looked at it for a while.
        shown.set(StarLook())
        shown.update(500.0)
        assertEquals(1f, shown.count)
    }
}
