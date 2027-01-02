package alsderda.advancednodes.manager

import alsderda.advancednodes.node.NetworkBlockEntity
import alsderda.advancednodes.registry.AnBlockEntities
import com.mojang.serialization.MapCodec
import damien.nodeworks.block.Wrenchable
import damien.nodeworks.item.DiagnosticToolItem
import damien.nodeworks.item.NetworkWrenchItem
import damien.nodeworks.network.ControllerRequired
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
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
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.BlockHitResult

/** Shows every recipe set stored on its network, see [RecipeManagerMenu]. */
class RecipeManagerBlock(properties: Properties) : BaseEntityBlock(properties), Wrenchable {
    companion object {
        val CODEC: MapCodec<RecipeManagerBlock> = simpleCodec(::RecipeManagerBlock)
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
    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = RecipeManagerBlockEntity(pos, state)

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        val held = player.mainHandItem.item
        if (held is NetworkWrenchItem || held is DiagnosticToolItem) return InteractionResult.PASS
        if (level !is ServerLevel || player !is ServerPlayer) return InteractionResult.SUCCESS
        if (ControllerRequired.check(level, pos, player)) RecipeManagerMenu.open(player, pos)
        return InteractionResult.SUCCESS
    }

    override fun playerWillDestroy(level: Level, pos: BlockPos, state: BlockState, player: Player): BlockState {
        (level.getBlockEntity(pos) as? RecipeManagerBlockEntity)?.blockDestroyed = true
        return super.playerWillDestroy(level, pos, state, player)
    }
}

class RecipeManagerBlockEntity(pos: BlockPos, state: BlockState) : NetworkBlockEntity(AnBlockEntities.RECIPE_MANAGER, pos, state) {
    fun stillValid(player: Player): Boolean =
        !isRemoved && level === player.level() && level?.getBlockEntity(worldPosition) === this && player.distanceToSqr(worldPosition.center) <= 64.0
}
