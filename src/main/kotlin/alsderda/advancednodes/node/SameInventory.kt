package alsderda.advancednodes.node

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.ChestBlock
import net.minecraft.world.level.block.state.properties.ChestType

/** The blocks whose inventory the one at [pos] is: itself, and the other half of a double chest. */
internal fun sameInventory(level: ServerLevel, pos: BlockPos): Set<BlockPos> {
    val state = level.getBlockState(pos)
    val double = state.block is ChestBlock && state.hasProperty(ChestBlock.TYPE) && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
    return if (double) setOf(pos, pos.relative(ChestBlock.getConnectedDirection(state))) else setOf(pos)
}
