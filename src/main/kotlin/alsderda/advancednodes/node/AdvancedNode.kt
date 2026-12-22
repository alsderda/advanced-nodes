package alsderda.advancednodes.node

import alsderda.advancednodes.registry.AnBlockEntities
import com.mojang.serialization.MapCodec
import damien.nodeworks.block.NodeBlock
import damien.nodeworks.block.entity.NodeBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState

/**
 * The Advanced Node: a Nodeworks Node in every way, whose cards can be configured without
 * taking them out. Right-click a card in its screen to open the card's settings, see
 * [NodeCardEdit].
 */
class AdvancedNodeBlock(properties: Properties) : NodeBlock(properties) {
    companion object {
        val ADVANCED_CODEC: MapCodec<AdvancedNodeBlock> = simpleCodec(::AdvancedNodeBlock)
    }

    override fun codec(): MapCodec<out BaseEntityBlock> = ADVANCED_CODEC

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = AdvancedNodeBlockEntity(pos, state)
}

class AdvancedNodeBlockEntity(pos: BlockPos, state: BlockState) : NodeBlockEntity(AnBlockEntities.ADVANCED_NODE, pos, state)
