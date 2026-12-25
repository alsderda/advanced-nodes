package alsderda.advancednodes.tool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.floor

/**
 * Where a held button builds, from the block the click placed at [first] against a [face] of another.
 *
 * It stays in one layer, or a player who stands still would stack blocks up to their own eyes. In that layer it
 * follows the crosshair, over empty air too. Everything between two ticks is filled in, so speed leaves no gaps.
 * A player who moves straight away from the clicked face pulls a line of blocks along instead.
 */
class HoldPath(private val first: BlockPos, private val face: Direction, private val start: Vec3) {

    /** The layer is all blocks with the same coordinate on this axis as [first]. */
    private var axis = face.axis
    /** A second block showed which layer is meant. */
    private var settled = false
    /** How many blocks were pulled away from the face. */
    private var pulled = 0
    /** Where the crosshair was last, null once it was away for a while. */
    private var last: BlockPos? = first
    private var away = 0

    init {
        // The side of a floor or bridge the player stands on is where it goes on, not where a wall starts.
        val above = start.y - (first.y + 1)
        if (face.axis.isHorizontal && above >= -EPSILON && above < 1 && isOver(first.relative(face.opposite), start)) layOut()
    }

    /** Whether a player at [feet] is above or below [block], with some room to hang over its edge. */
    private fun isOver(block: BlockPos, feet: Vec3) = abs(feet.x - block.x - 0.5) <= OVERHANG && abs(feet.z - block.z - 0.5) <= OVERHANG

    private fun layOut() {
        axis = Direction.Axis.Y
        settled = true
    }

    /** The blocks to place since the last call, nearest to the last one first. [clip] finds what is in the way
     *  between two points, apart from the blocks this path placed. */
    fun advance(feet: Vec3, eye: Vec3, look: Vec3, reach: Double, clip: (Vec3, Vec3) -> BlockHitResult?): List<BlockPos> {
        val moved = (feet.x - start.x) * face.stepX + (feet.y - start.y) * face.stepY + (feet.z - start.z) * face.stepZ
        if (!settled) {
            if (pulled == 0 && face.axis.isHorizontal && eye.y > first.y + 1 && moved >= PULL) layOut()
            // Someone who jumps while they build a floor doesn't mean a pillar.
            else if (pulled > 0 || moved >= 1 && (face.axis.isHorizontal || isOver(first, feet))) {
                val from = pulled
                pulled = maxOf(pulled, minOf(floor(moved).toInt(), from + MAX_CELLS))
                return (from + 1..pulled).map { first.relative(face, it) }
            }
        }
        val cell = aim(eye, look, reach, clip)?.let { if (axis != face.axis) extended(it, eye, look, moved) else it }
        if (cell == null) {
            if (++away > AWAY_TICKS) last = null
            return emptyList()
        }
        away = 0
        val from = last
        last = cell
        if (cell == from) return emptyList()
        settled = true
        return if (from == null) listOf(cell) else between(from, cell)
    }

    /** The block of the layer where the crosshair leaves it on the far side, or where something in it stops it. */
    private fun aim(eye: Vec3, look: Vec3, reach: Double, clip: (Vec3, Vec3) -> BlockHitResult?): BlockPos? {
        val layer = first.get(axis)
        val slope = look.get(axis)
        if (abs(slope) < EPSILON) return null
        val far = ((if (slope > 0) layer + 1 else layer) - eye.get(axis)) / slope
        if (far <= 0) return null
        val end = eye.add(look.scale(minOf(far, reach)))
        clip(eye, end)?.let { hit -> return hit.blockPos.relative(hit.direction).takeIf { it.get(axis) == layer } }
        if (far > reach && floor(end.get(axis)).toInt() != layer) return null
        // On the edge of the layer rounding could go either way.
        return BlockPos.containing(end).let { it.relative(axis, layer - it.get(axis)) }
    }

    /** Who walks backwards off an edge and looks down sees the end of their bridge, and the crosshair leaves the
     *  layer inside of it. A click would add to that end. That counts here as well, up to one for each block they
     *  [moved], or it would come closer to someone who stands still. */
    private fun extended(cell: BlockPos, eye: Vec3, look: Vec3, moved: Double): BlockPos {
        val layer = first.get(axis)
        val slope = look.get(axis)
        val near = maxOf(((if (slope > 0) layer else layer + 1) - eye.get(axis)) / slope, 0.0)
        fun along(pos: BlockPos) = (pos.get(face.axis) - first.get(face.axis)) * face.axisDirection.step
        val at = along(cell)
        val most = minOf(along(BlockPos.containing(eye.add(look.scale(near)))), floor(moved + 0.5).toInt())
        return if (most > at) cell.relative(face, most - at) else cell
    }

    companion object {
        /** The most blocks between two ticks. Further apart is a teleport and not a movement. */
        const val MAX_CELLS = 32
        private const val EPSILON = 1.0E-4
        private const val PULL = 0.5
        private const val OVERHANG = 0.85
        /** How long something may be in the way before the path starts anew behind it. */
        private const val AWAY_TICKS = 5

        /** The way from [from], without it, to [to], where each block shares a side with the one before. */
        fun between(from: BlockPos, to: BlockPos): List<BlockPos> {
            val delta = to.subtract(from)
            val axes = Direction.Axis.entries.filter { delta.get(it) != 0 }
            val steps = axes.sumOf { abs(delta.get(it)) }
            if (steps > MAX_CELLS) return listOf(to)
            val taken = IntArray(3)
            var at = from
            return List(steps) {
                val next = axes.filter { taken[it.ordinal] < abs(delta.get(it)) }.minBy { (taken[it.ordinal] + 0.5) / abs(delta.get(it)) }
                taken[next.ordinal]++
                at = at.relative(next, if (delta.get(next) > 0) 1 else -1)
                at
            }
        }
    }
}
