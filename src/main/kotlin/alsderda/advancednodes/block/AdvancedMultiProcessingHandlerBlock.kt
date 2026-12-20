package alsderda.advancednodes.block

import alsderda.advancednodes.handler.AdvancedHandlerServerLogic
import alsderda.advancednodes.screen.AdvancedHandlerMenu
import alsderda.advancednodes.screen.AdvancedHandlerOpenData
import com.mojang.serialization.MapCodec
import damien.nodeworks.block.MultiProcessingHandlerBlock
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity
import damien.nodeworks.platform.PlatformServices
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState

/** The Multi-Processing Handler block with Advanced Nodes' block entity and screen. */
class AdvancedMultiProcessingHandlerBlock(properties: Properties) : MultiProcessingHandlerBlock(properties) {

    companion object {
        val CODEC: MapCodec<AdvancedMultiProcessingHandlerBlock> = simpleCodec(::AdvancedMultiProcessingHandlerBlock)
    }

    override fun codec(): MapCodec<out BaseEntityBlock> = CODEC

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity =
        AdvancedMultiProcessingHandlerBlockEntity(pos, state)

    override fun openMenu(level: ServerLevel, player: ServerPlayer, entity: ProcessingHandlerBlockEntity) {
        val advanced = entity as? AdvancedMultiProcessingHandlerBlockEntity ?: return
        val openData = AdvancedHandlerServerLogic.buildOpenData(level, advanced)
        PlatformServices.menu.openExtendedMenu(
            player,
            Component.translatable("container.advanced_nodes.advanced_multi_processing_handler"),
            openData,
            AdvancedHandlerOpenData.STREAM_CODEC,
            { syncId, inv, _ -> AdvancedHandlerMenu.createServer(syncId, inv, advanced) },
        )
    }
}
