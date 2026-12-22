package alsderda.advancednodes.item

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.common.util.BlockSnapshot
import net.neoforged.neoforge.event.level.BlockEvent

/**
 * Asks protection mods before a block is replaced. NeoForge asks once an item was used, and on a no
 * only puts back the block and the item in hand: not what was in the block, nor what the player got.
 */
object BlockPlacing {

    /** The question comes before the block is there, so it says itself which it will be. */
    private class Ask(old: BlockSnapshot, against: BlockState, player: Player?, private val placing: BlockState) : BlockEvent.EntityPlaceEvent(old, against, player) {
        override fun getPlacedBlock(): BlockState = placing
        override fun getState(): BlockState = placing
    }

    @JvmStatic
    fun refused(level: ServerLevel, pos: BlockPos, face: Direction, player: Player?, placing: BlockState): Boolean =
        NeoForge.EVENT_BUS.post(Ask(BlockSnapshot.create(level.dimension(), level, pos), level.getBlockState(pos.relative(face.opposite)), player, placing)).isCanceled

    /** Runs [body] without NeoForge asking again afterwards. */
    @JvmStatic
    fun <T> asked(level: ServerLevel, body: () -> T): T {
        val capturing = level.captureBlockSnapshots
        level.captureBlockSnapshots = false
        try {
            return body()
        } finally {
            level.captureBlockSnapshots = capturing
        }
    }
}
