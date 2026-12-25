package alsderda.advancednodes.tool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HoldColumnTest {
    private val first = BlockPos(0, 64, 0)
    private val none = emptyList<BlockPos>()

    /** What is added for a standing player at [feet], who is in the way themselves. */
    private fun HoldColumn.at(feet: Vec3, free: (BlockPos) -> Boolean = { true }): List<BlockPos> {
        val body = AABB(feet.x - 0.3, feet.y, feet.z - 0.3, feet.x + 0.3, feet.y + 1.8, feet.z + 0.3)
        return grow(feet.add(0.0, 1.62, 0.0)) { free(it) && !body.intersects(AABB(it)) }
    }

    @Test
    fun `on the ground it reaches head height and stays there`() {
        val feet = Vec3(3.5, 64.0, 0.5)
        val column = HoldColumn(first, Direction.UP)
        assertEquals(listOf(first.above()), column.at(feet))
        repeat(20) { assertEquals(none, column.at(feet)) }
    }

    @Test
    fun `on a block at head height nothing more is added`() {
        assertEquals(none, HoldColumn(first, Direction.UP).at(Vec3(3.5, 63.0, 0.5)))
    }

    @Test
    fun `from a wall it comes up to the player`() {
        assertEquals((1..2).map { first.east(it) }, HoldColumn(first, Direction.EAST).at(Vec3(3.5, 63.0, 0.5)))
        assertEquals((1..2).map { first.east(it) }, HoldColumn(first, Direction.EAST).at(Vec3(4.2, 63.0, 0.5)))
        assertEquals((1..3).map { first.east(it) }, HoldColumn(first, Direction.EAST).at(Vec3(4.4, 63.0, 0.5)))
    }

    @Test
    fun `past the player's side it stops next to them`() {
        assertEquals((1..3).map { first.east(it) }, HoldColumn(first, Direction.EAST).at(Vec3(3.5, 63.0, 2.5)))
    }

    @Test
    fun `from a ceiling it comes down to head height or onto the head`() {
        assertEquals((1..3).map { first.below(it) }, HoldColumn(first, Direction.DOWN).at(Vec3(2.5, 60.0, 0.5)))
        assertEquals((1..2).map { first.below(it) }, HoldColumn(first, Direction.DOWN).at(Vec3(0.5, 60.0, 0.5)))
    }

    @Test
    fun `away from the player nothing is added until they go there`() {
        val column = HoldColumn(first, Direction.NORTH)
        assertEquals(none, column.at(Vec3(0.5, 65.0, 0.7)))
        assertEquals(listOf(first.north()), column.at(Vec3(0.5, 65.0, -0.2)))
        assertEquals((2..5).map { first.north(it) }, column.at(Vec3(0.5, 65.0, -4.5)))
    }

    @Test
    fun `something in the way ends it`() {
        val feet = Vec3(6.5, 63.0, 0.5)
        assertEquals(listOf(first.east()), HoldColumn(first, Direction.EAST).at(feet) { it != first.east(2) })
    }
}
