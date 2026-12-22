package alsderda.advancednodes.stock

import alsderda.advancednodes.registry.AnBlockEntities
import com.mojang.serialization.MapCodec
import damien.nodeworks.block.Wrenchable
import damien.nodeworks.item.DiagnosticToolItem
import damien.nodeworks.item.NetworkWrenchItem
import damien.nodeworks.network.ControllerRequired
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.screen.InventoryTerminalOpenData
import damien.nodeworks.screen.NodeBackedSource
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.BlockHitResult

/** See [StockManagerBlockEntity]. */
class StockManagerBlock(properties: Properties) : BaseEntityBlock(properties), Wrenchable {
    companion object {
        val CODEC: MapCodec<StockManagerBlock> = simpleCodec(::StockManagerBlock)
        val FACING = BlockStateProperties.HORIZONTAL_FACING
    }

    init {
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH))
    }

    override fun codec(): MapCodec<out BaseEntityBlock> = CODEC
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING)
    }
    override fun getRenderShape(state: BlockState): RenderShape = RenderShape.MODEL
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState = defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)
    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = StockManagerBlockEntity(pos, state)

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? =
        if (level.isClientSide || type !== AnBlockEntities.STOCK_MANAGER) null
        else BlockEntityTicker { l, _, _, entity -> (entity as StockManagerBlockEntity).serverTick(l as ServerLevel) }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        val held = player.mainHandItem.item
        if (held is NetworkWrenchItem || held is DiagnosticToolItem) return InteractionResult.PASS
        if (level !is ServerLevel || player !is ServerPlayer) return InteractionResult.SUCCESS
        val entity = level.getBlockEntity(pos) as? StockManagerBlockEntity ?: return InteractionResult.PASS
        if (ControllerRequired.check(level, pos, player)) open(level, pos, player, entity)
        return InteractionResult.SUCCESS
    }

    /** Opens Nodeworks' Inventory Terminal here. A client that sees a terminal at a Stock Manager
     *  puts the groups below the grid, see `StockPanel`. */
    private fun open(level: ServerLevel, pos: BlockPos, player: ServerPlayer, entity: StockManagerBlockEntity) {
        PlatformServices.menu.openExtendedMenu(
            player, Component.translatable("container.advanced_nodes.stock_manager"),
            InventoryTerminalOpenData(pos), InventoryTerminalOpenData.STREAM_CODEC,
            { id, inventory, _ -> InventoryTerminalMenu.createServer(id, inventory, level, NodeBackedSource(level.dimension(), pos), displayPos = pos) },
        )
        (player.containerMenu as? InventoryTerminalMenu)?.takeIf { it.terminalPos == pos }?.let { entity.opened(player, it) }
    }

    override fun playerWillDestroy(level: Level, pos: BlockPos, state: BlockState, player: Player): BlockState {
        (level.getBlockEntity(pos) as? StockManagerBlockEntity)?.blockDestroyed = true
        return super.playerWillDestroy(level, pos, state, player)
    }
}
