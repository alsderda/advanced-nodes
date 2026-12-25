package alsderda.advancednodes.tool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HoldPathTest {
    private val first = BlockPos(0, 64, 0)
    private val eyes = Vec3(0.0, 1.62, 0.0)
    private val down = Vec3(0.0, -1.0, 0.0)
    private val open = { _: Vec3, _: Vec3 -> null }

    private fun HoldPath.at(feet: Vec3, look: Vec3 = down, clip: (Vec3, Vec3) -> BlockHitResult? = open) =
        advance(feet, feet.add(eyes), look.normalize(), 4.5, clip)

    @Test
    fun `standing still places nothing more`() {
        val feet = Vec3(0.5, 66.0, 0.5)
        val path = HoldPath(first, Direction.UP, feet)
        repeat(20) { assertEquals(emptyList<BlockPos>(), path.at(feet)) }
    }

    @Test
    fun `speed leaves no gaps`() {
        val path = HoldPath(first, Direction.UP, Vec3(0.5, 66.0, 0.5))
        val placed = (1..10).flatMap { path.at(Vec3(0.5 + it * 3.7, 66.0, 0.5)) }
        assertEquals((1..37).map { first.east(it) }, placed)
    }

    @Test
    fun `diagonal blocks share sides`() {
        val path = HoldPath.between(first, first.offset(-5, 0, 3))
        assertEquals(8, path.size)
        assertEquals(first.offset(-5, 0, 3), path.last())
        (listOf(first) + path).zipWithNext { a, b -> assertEquals(1, a.distManhattan(b)) }
    }

    @Test
    fun `looking up at a ceiling keeps to it`() {
        val feet = Vec3(0.5, 61.0, 0.5)
        val path = HoldPath(first, Direction.DOWN, feet)
        assertEquals(listOf(first.south()), path.at(feet.add(0.0, 0.0, 1.0), Vec3(0.0, 1.0, 0.0)))
    }

    @Test
    fun `a wall goes on sideways and up`() {
        val feet = Vec3(0.5, 63.0, -2.0)
        val path = HoldPath(first, Direction.NORTH, feet)
        val south = Vec3(0.0, 0.0, 1.0)
        assertEquals(listOf(first.east()), path.at(feet.add(1.0, 0.0, 0.0), south))
        assertEquals(listOf(first.east().above()), path.at(feet.add(1.0, 1.0, 0.0), south))
    }

    @Test
    fun `walking back from a floor's side builds a bridge`() {
        val path = HoldPath(first, Direction.NORTH, Vec3(0.5, 65.0, -0.2))
        assertEquals(listOf(first.north()), path.at(Vec3(0.5, 65.0, -0.9), Vec3(0.0, -1.0, 0.01)))
    }

    @Test
    fun `sneaking backwards off an edge keeps the bridge under the player`() {
        val feet = Vec3(0.5, 65.0, 0.7)
        val path = HoldPath(first, Direction.NORTH, feet)
        // As far as sneaking lets them hang over the end.
        val look = Vec3(0.0, -1.0, 0.15)
        for (i in 1..5) assertEquals(listOf(first.north(i)), path.at(feet.add(0.0, 0.0, -i.toDouble()), look))
    }

    @Test
    fun `a pipe on the ground follows a player who walks back`() {
        val feet = Vec3(0.5, 64.0, -2.0)
        val path = HoldPath(first, Direction.NORTH, feet)
        val placed = (1..8).flatMap { path.at(feet.add(0.0, 0.0, -0.5 * it), Vec3(0.0, -1.0, 1.0)) }
        assertTrue(placed.isNotEmpty() && placed.all { it.y == 64 && it.x == 0 })
        assertEquals(placed.indices.map { first.north(it + 1) }, placed)
    }

    @Test
    fun `rising pulls up a pillar`() {
        val feet = Vec3(0.5, 65.1, 0.5)
        val path = HoldPath(first, Direction.UP, feet)
        assertEquals(emptyList<BlockPos>(), path.at(feet.add(0.0, 0.9, 0.0)))
        assertEquals(listOf(first.above()), path.at(feet.add(0.0, 1.1, 0.0)))
        assertEquals(emptyList<BlockPos>(), path.at(feet))
        assertEquals(listOf(first.above(2), first.above(3)), path.at(feet.add(0.0, 3.0, 0.0)))
    }

    @Test
    fun `jumping beside the first block doesn't stack another on it`() {
        val feet = Vec3(-1.5, 64.0, 0.5)
        val path = HoldPath(first, Direction.UP, feet)
        val look = Vec3(1.0, -0.8, 0.0)
        assertTrue(listOf(0.4, 0.8, 1.1, 1.25, 0.6, 0.0).flatMap { path.at(feet.add(0.0, it, 0.0), look) }.all { it.y == 64 })
        assertTrue(path.at(feet.add(-2.0, 0.0, 0.0), look).isNotEmpty())
    }

    @Test
    fun `a wall below the feet stays a wall`() {
        val feet = Vec3(0.5, 66.0, -2.0)
        val path = HoldPath(first, Direction.NORTH, feet)
        val look = Vec3(0.0, -1.0, 0.97)
        assertEquals(listOf(first.above()), path.at(feet.add(0.0, 1.0, 0.0), look))
        assertEquals(listOf(first.above().east()), path.at(feet.add(1.0, 1.0, 0.0), look))
    }

    @Test
    fun `something in the way is built against, but only in the layer`() {
        val feet = Vec3(0.5, 66.0, 0.5)
        val path = HoldPath(first, Direction.UP, feet)
        val look = Vec3(1.0, -1.0, 0.0)
        assertEquals(listOf(first.east()), path.at(feet, look) { _, to -> BlockHitResult(to, Direction.WEST, first.east(2), false) })
        assertEquals(emptyList<BlockPos>(), path.at(feet, look) { _, to -> BlockHitResult(to, Direction.UP, first.east(2), false) })
    }

    @Test
    fun `the path goes on behind something in the way`() {
        val feet = Vec3(0.5, 66.0, 0.5)
        val path = HoldPath(first, Direction.UP, feet)
        for (i in 1..20) assertEquals(emptyList<BlockPos>(), path.at(feet.add(i * 0.1, 0.0, 0.0)) { _, to -> BlockHitResult(to, Direction.UP, first.east().above(), false) })
        assertEquals((1..3).map { first.east(it) }, path.at(feet.add(3.0, 0.0, 0.0)))
    }

    @Test
    fun `out of reach nothing is placed`() {
        val path = HoldPath(first, Direction.UP, Vec3(0.5, 70.0, 0.5))
        assertEquals(emptyList<BlockPos>(), path.at(Vec3(0.5, 70.0, 5.5), Vec3(0.0, -1.0, 0.5)))
    }
}
