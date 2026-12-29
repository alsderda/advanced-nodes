package alsderda.advancednodes.star

import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.text
import com.mojang.serialization.MapCodec
import damien.nodeworks.item.DiagnosticToolItem
import damien.nodeworks.item.NetworkWrenchItem
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.RandomSource
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.ScheduledTickAccess
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.PipeBlock
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.neoforged.neoforge.event.level.block.BreakBlockEvent

/** Eight of these in a cube are a Micro Star Storage, see [MicroStars]. Only a sneaking player can break one. */
class MicroStarBlock(properties: Properties) : BaseEntityBlock(properties) {
    init {
        registerDefaultState(SOCKETS.values.fold(stateDefinition.any().setValue(BUILT, false).setValue(PART, 0)) { state, socket -> state.setValue(socket, false) })
    }

    override fun codec(): MapCodec<out BaseEntityBlock> = CODEC
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(BUILT, PART, *SOCKETS.values.toTypedArray())
    }
    override fun getRenderShape(state: BlockState): RenderShape = RenderShape.MODEL
    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = MicroStarBlockEntity(pos, state)

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? =
        if (level.isClientSide || type !== AnBlockEntities.MICRO_STAR_STORAGE) null
        else BlockEntityTicker { l, _, _, entity -> (entity as MicroStarBlockEntity).serverTick(l as ServerLevel) }

    // Light and sight go through it like through glass.
    override fun getVisualShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = Shapes.empty()
    override fun getShadeBrightness(state: BlockState, level: BlockGetter, pos: BlockPos): Float = 1.0f
    override fun propagatesSkylightDown(state: BlockState): Boolean = true

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        super.onPlace(state, level, pos, oldState, movedByPiston)
        // Nothing may be left of one that vanished without a word, by a tool that edits the world for one.
        if (!oldState.`is`(this) && level is ServerLevel) MicroStars.of(level).remove(level, pos)
    }

    override fun updateShape(
        state: BlockState, level: LevelReader, ticks: ScheduledTickAccess, pos: BlockPos, side: Direction, neighborPos: BlockPos, neighbor: BlockState, random: RandomSource,
    ): BlockState {
        if (level is ServerLevel) (level.getBlockEntity(pos) as? MicroStarBlockEntity)?.look()
        return super.updateShape(state, level, ticks, pos, side, neighborPos, neighbor, random)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        val held = player.mainHandItem.item
        if (held is NetworkWrenchItem || held is DiagnosticToolItem) return InteractionResult.PASS
        if (level !is ServerLevel || player !is ServerPlayer) return InteractionResult.SUCCESS
        val stars = MicroStars.of(level)
        val star = stars.at(pos)
        when {
            star?.corner != null -> MicroStarMenu.open(player, pos, star)
            stars.isMixed(level, pos) -> player.sendSystemMessage(text("star.mixed"), true)
            else -> player.sendSystemMessage(text("star.not_built"), true)
        }
        return InteractionResult.SUCCESS
    }

    override fun attack(state: BlockState, level: Level, pos: BlockPos, player: Player) {
        if (!player.isSecondaryUseActive) hint(player)
    }

    override fun getDestroyProgress(state: BlockState, player: Player, level: BlockGetter, pos: BlockPos): Float =
        if (player.isSecondaryUseActive) super.getDestroyProgress(state, player, level, pos) else 0f

    companion object {
        val CODEC: MapCodec<MicroStarBlock> = simpleCodec(::MicroStarBlock)

        /** Whether it is part of a finished cube. */
        val BUILT: BooleanProperty = BooleanProperty.create("built")
        /** Which part, as [MicroStars.cube] lists them. */
        val PART: IntegerProperty = IntegerProperty.create("part", 0, 7)

        /** The sides something is connected on, which have a socket on the glass. */
        val SOCKETS: Map<Direction, BooleanProperty> = PipeBlock.PROPERTY_BY_DIRECTION

        /** [state] for the block at [pos] of the cube at [corner], null for one that isn't in a finished cube. */
        fun stateAt(state: BlockState, pos: BlockPos, corner: BlockPos?): BlockState =
            state.setValue(BUILT, corner != null).setValue(PART, if (corner == null) 0 else MicroStars.cube(corner).indexOf(pos))

        /** Also for what breaks blocks without mining them: a player in creative mode, a Breaker or another mod's machine. */
        fun onBreak(event: BreakBlockEvent) {
            if (event.state.block !is MicroStarBlock || event.player.isSecondaryUseActive) return
            event.isCanceled = true
            hint(event.player)
        }

        private fun hint(player: Player) {
            (player as? ServerPlayer)?.sendSystemMessage(text("star.sneak"), true)
        }
    }
}
