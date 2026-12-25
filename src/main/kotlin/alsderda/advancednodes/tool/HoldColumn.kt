package alsderda.advancednodes.tool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

/**
 * Where a held button builds: straight on from the block the click placed at [first], away from the clicked [face],
 * as long as the next block is closer to the player's eyes than the last one.
 */
class HoldColumn(private val first: BlockPos, private val face: Direction) {
    private var last = first

    /** The blocks to place since the last call, nearest to [first] first. The column waits where [fits] says no. */
    fun grow(eye: Vec3, fits: (BlockPos) -> Boolean): List<BlockPos> {
        val added = mutableListOf<BlockPos>()
        while (added.size < MAX_CELLS) {
            val next = last.relative(face)
            if (distance(next, eye) >= distance(last, eye) || !fits(next)) break
            added += next
            last = next
        }
        return added
    }

    private fun distance(pos: BlockPos, eye: Vec3) = abs(pos.get(face.axis) + 0.5 - eye.get(face.axis))

    companion object {
        /** The most blocks added at once. */
        const val MAX_CELLS = 32
    }
}
