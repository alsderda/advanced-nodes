package alsderda.advancednodes.block

import com.mojang.serialization.MapCodec
import damien.nodeworks.block.ProcessingStorageBlock
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState

/** The Processing Storage block with Advanced Nodes' tag-indexing block entity. Its
 *  screen, slots and drops are Nodeworks'. */
class AdvancedProcessingStorageBlock(properties: Properties) : ProcessingStorageBlock(properties) {

    companion object {
        val CODEC: MapCodec<AdvancedProcessingStorageBlock> = simpleCodec(::AdvancedProcessingStorageBlock)
    }

    override fun codec(): MapCodec<out BaseEntityBlock> = CODEC

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity =
        AdvancedProcessingStorageBlockEntity(pos, state)
}
