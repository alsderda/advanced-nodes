package alsderda.advancednodes.star

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.text
import com.mojang.serialization.MapCodec
import damien.nodeworks.item.DiagnosticToolItem
import damien.nodeworks.item.NetworkWrenchItem
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.tags.TagKey
import net.minecraft.util.RandomSource
import net.minecraft.util.StringRepresentable
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import net.neoforged.neoforge.event.level.block.BreakBlockEvent

/** What a block of a Micro Star Storage has on one of its sides. */
enum class StarSide(private val key: String) : StringRepresentable {
    OPEN("open"),
    /** Something is connected, for which the glass has a socket. */
    SOCKET("socket"),
    /** Another block of the same finished cube. */
    JOINED("joined");

    override fun getSerializedName(): String = key
}

/** A solid cube of these is a Micro Star Storage, see [MicroStars]. Only a sneaking player can break one. */
class MicroStarBlock(properties: Properties) : NeighborAwareBlock(properties) {
    init {
        registerDefaultState(stateAt(stateDefinition.any(), BlockPos.ZERO, null) { false })
    }

    override fun codec(): MapCodec<out BaseEntityBlock> = CODEC
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(TICKING, *SIDES.values.toTypedArray())
    }
    override fun getRenderShape(state: BlockState): RenderShape = RenderShape.MODEL
    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = MicroStarBlockEntity(pos, state)

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? =
        if (level.isClientSide || type !== AnBlockEntities.MICRO_STAR_STORAGE || !state.getValue(TICKING)) null
        else BlockEntityTicker { l, _, _, entity -> (entity as MicroStarBlockEntity).serverTick(l as ServerLevel) }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        val stars = MicroStars.of(level)
        stars.check(pos)
        stars.claim(pos)
        stars.build(pos)
        stars.show(pos)
    }

    // Some cables disconnect without notifying their neighbors.
    override fun isRandomlyTicking(state: BlockState): Boolean = isEdge(state)

    override fun randomTick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        MicroStars.of(level).show(pos)
    }

    // Light and sight go through it like through glass.
    override fun getVisualShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = Shapes.empty()
    override fun getShadeBrightness(state: BlockState, level: BlockGetter, pos: BlockPos): Float = 1.0f
    override fun propagatesSkylightDown(state: BlockState): Boolean = true

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        super.onPlace(state, level, pos, oldState, movedByPiston)
        // Nothing may be left of one that vanished without a word, by a tool that edits the world for one.
        if (!oldState.`is`(this)) (level as? ServerLevel)?.let { MicroStars.of(it).remove(pos) }
        else if (isEdge(oldState) != isEdge(state)) level.invalidateCapabilities(pos)
    }

    override fun neighborUpdated(level: ServerLevel, pos: BlockPos) {
        (level.getBlockEntity(pos) as? MicroStarBlockEntity)?.look()
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        val held = player.mainHandItem.item
        if (held is NetworkWrenchItem || held is DiagnosticToolItem) return InteractionResult.PASS
        if (level !is ServerLevel || player !is ServerPlayer) return InteractionResult.SUCCESS
        val stars = MicroStars.of(level)
        val star = stars.at(pos)
        when {
            star?.corner != null -> MicroStarMenu.open(player, pos, star)
            stars.isMixed(pos) -> player.sendSystemMessage(text("star.mixed"), true)
            else -> player.sendSystemMessage(text("star.not_built"), true)
        }
        return InteractionResult.SUCCESS
    }

    override fun attack(state: BlockState, level: Level, pos: BlockPos, player: Player) {
        if (!player.isSecondaryUseActive) hint(player)
    }

    override fun getDestroyProgress(state: BlockState, player: Player, level: BlockGetter, pos: BlockPos): Float =
        if (player.isSecondaryUseActive) super.getDestroyProgress(state, player, level, pos) else 0f

    override fun onDestroyedByPlayer(
        state: BlockState, level: Level, pos: BlockPos, player: Player, tool: ItemStack, willHarvest: Boolean, fluid: FluidState,
    ): Boolean {
        // A mover in either hand lets its permission check through, even for a player in creative mode.
        if (!player.isSecondaryUseActive) return false
        fun take() = super.onDestroyedByPlayer(state, level, pos, player, tool, willHarvest, fluid)
        return if (level is ServerLevel) MicroStars.of(level).mining(pos, ::take) else take()
    }

    companion object {
        /** Tools of other mods that move blocks. They ask as if the player broke each one. */
        private val MOVERS = TagKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, "block_movers"))

        val CODEC: MapCodec<MicroStarBlock> = simpleCodec(::MicroStarBlock)

        private val TICKING = BooleanProperty.create("ticking")
        val SIDES: Map<Direction, EnumProperty<StarSide>> = Direction.entries.associateWith { EnumProperty.create(it.serializedName, StarSide::class.java) }

        /** Whether it is on an edge or a corner of a finished cube. Only there can something connect. */
        fun isEdge(state: BlockState): Boolean = SIDES.values.count { state.getValue(it) == StarSide.JOINED } in 3..4

        private fun isJoined(state: BlockState, side: Direction) = state.getValue(SIDES.getValue(side)) == StarSide.JOINED

        /** Whether it is the lowest block that its finished cube has in the chunk section of [pos]. */
        fun isFirstInSection(state: BlockState, pos: BlockPos): Boolean =
            (isJoined(state, Direction.EAST) || isJoined(state, Direction.WEST)) &&
                (pos.x and 15 == 0 || !isJoined(state, Direction.WEST)) &&
                (pos.y and 15 == 0 || !isJoined(state, Direction.DOWN)) &&
                (pos.z and 15 == 0 || !isJoined(state, Direction.NORTH))

        /** The lowest block of the finished cube [pos] is in, by what the blocks look like, which is all a client knows. */
        fun cornerOf(level: BlockGetter, pos: BlockPos): BlockPos {
            val at = pos.mutable()
            for (side in LOWER_SIDES) {
                var steps = 0
                while (++steps < MicroStars.SIZE) {
                    val state = level.getBlockState(at)
                    if (state.block !is MicroStarBlock || !isJoined(state, side)) break
                    at.move(side)
                }
            }
            return at.immutable()
        }

        private val LOWER_SIDES = listOf(Direction.WEST, Direction.DOWN, Direction.NORTH)

        /** [state] for the block at [pos] of the cube at [corner], null for one that isn't in a finished cube. */
        fun stateAt(state: BlockState, pos: BlockPos, corner: BlockPos?, isConnected: (Direction) -> Boolean): BlockState {
            // One per chunk so a partly unloaded cube still pays for its energy.
            val ticking = corner != null && pos.y == corner.y &&
                (pos.x == corner.x || pos.x and 15 == 0) && (pos.z == corner.z || pos.z and 15 == 0)
            val shown = SIDES.entries.fold(state.setValue(TICKING, ticking)) { shown, (side, property) ->
                shown.setValue(property, if (corner != null && MicroStars.isIn(pos.relative(side), corner)) StarSide.JOINED else StarSide.OPEN)
            }
            return if (!isEdge(shown)) shown else SIDES.entries.fold(shown) { with, (side, property) ->
                if (with.getValue(property) == StarSide.OPEN && isConnected(side)) with.setValue(property, StarSide.SOCKET) else with
            }
        }

        /** Also for what breaks blocks without mining them: a player in creative mode, a Breaker or another mod's machine. */
        fun onBreak(event: BreakBlockEvent) {
            if (event.state.block !is MicroStarBlock || event.player.isSecondaryUseActive || event.player.mainHandItem.`is`(MOVERS) || event.player.offhandItem.`is`(MOVERS)) return
            event.isCanceled = true
            hint(event.player)
        }

        private fun hint(player: Player) {
            (player as? ServerPlayer)?.sendSystemMessage(text("star.sneak"), true)
        }
    }
}
