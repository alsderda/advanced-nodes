package alsderda.advancednodes.tool

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.SnowLayerBlock
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.CommonHooks
import java.util.WeakHashMap

/** Places what a held button builds with instant placing on, on the server. The client picks the blocks, see [HoldColumn]. */
object InstantBuilding {
    /** A click that placed a block. [point] is where it hit, seen from [first]. */
    private class Hold(val level: ServerLevel, val first: BlockPos, val face: Direction, val point: Vec3) {
        /** Sand may have fallen before the client saw it, and would be asked for again until the hole is full. */
        val placed = hashSetOf(first)
    }

    private val holds = WeakHashMap<ServerPlayer, Hold>()

    /** The player moves on while the packet is on its way, and the way there starts where they were a tick before. */
    const val EXTRA_REACH = 3.0

    fun reset() = holds.clear()

    /** A new click ends the last hold. The result goes on with that one after all if it placed the block at a position,
     *  and says whether it did: a quick second click can come before the client saw that block. */
    internal fun clicked(player: ServerPlayer): (BlockPos) -> Boolean {
        val last = holds.remove(player)
        return { at ->
            val same = last != null && last.level === player.level() && last.first == at && !isFree(last.level, at)
            if (same) holds[player] = last
            same
        }
    }

    internal fun placed(player: ServerPlayer, level: ServerLevel, first: BlockPos, hit: BlockHitResult) {
        holds[player] = Hold(level, first, hit.direction, hit.location.subtract(Vec3.atLowerCornerOf(first)))
    }

    /** The player still holds the click that placed [first] and wants the same at [cells]. */
    fun place(player: ServerPlayer, first: BlockPos, cells: List<BlockPos>) {
        val level = player.level()
        val hold = holds[player]?.takeIf { it.first == first && it.level === level } ?: return
        val stack = player.mainHandItem
        val tool = stack.item as? BuildTool ?: return
        if (!ToolSettings.of(stack).instant || player.isSpectator || !player.isAlive) return
        player.resetLastActionTime()
        for (cell in cells) {
            if (cell in hold.placed || !player.isWithinBlockInteractionRange(cell, EXTRA_REACH) || !level.isLoaded(cell) || level.isOutsideBuildHeight(cell)) continue
            if (!level.mayInteract(player, cell) || !hasSupport(level, cell)) continue
            val block = tool.selected(ToolSettings.of(stack)) ?: return
            // Snow and the like would only get thicker.
            if (!isFree(level, cell) || level.getBlockState(cell).block.asItem() === block.item().value()) continue
            // As a click into tall grass: the block goes right there. Slabs and logs lie as the first one does.
            val hit = BlockHitResult(Vec3.atLowerCornerOf(cell).add(hold.point), hold.face, cell, false)
            if (ToolBuilding.target(level, player, block.create(), hit) != cell) continue
            val event = CommonHooks.onRightClickBlock(player, InteractionHand.MAIN_HAND, cell, hit)
            if (event.isCanceled || event.useItem.isFalse) continue
            val result = ToolBuilding.build(player, level, tool, stack, hit) ?: return
            if (result.consumesAction()) hold.placed += cell
        }
    }

    /** Whether a block can go there. All snow says so, but more than one layer only takes more snow. */
    fun isFree(level: BlockGetter, pos: BlockPos): Boolean =
        level.getBlockState(pos).let { it.canBeReplaced() && (it.block !is SnowLayerBlock || it.getValue(SnowLayerBlock.LAYERS) == 1) }

    /** Nothing is built in mid-air, just as with clicks. */
    private fun hasSupport(level: ServerLevel, pos: BlockPos) = Direction.entries.any { !isFree(level, pos.relative(it)) }
}
