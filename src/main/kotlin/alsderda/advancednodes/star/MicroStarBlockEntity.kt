package alsderda.advancednodes.star

import alsderda.advancednodes.node.NetworkBlockEntity
import alsderda.advancednodes.registry.AnBlockEntities
import damien.nodeworks.block.PipeBlock
import damien.nodeworks.network.Connectable
import damien.nodeworks.network.NetworkIds
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.script.NetworkInventoryCache
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.core.SectionPos
import net.minecraft.core.UUIDUtil
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.transfer.energy.EnergyHandler
import net.neoforged.neoforge.transfer.transaction.TransactionContext
import java.util.UUID

/** One block of a Micro Star Storage. What is in it belongs to the [MicroStar] of the whole cube. */
class MicroStarBlockEntity(pos: BlockPos, state: BlockState) : NetworkBlockEntity(AnBlockEntities.MICRO_STAR_STORAGE, pos, state) {

    private val stars get() = (level as? ServerLevel)?.let(MicroStars::of)
    val star: MicroStar? get() = stars?.at(worldPosition)

    /** The storage it is part of. Other mods that move the block take this along, and [MicroStars.claim] finds it again. */
    var starId: UUID? = null
        set(value) {
            if (field == value) return
            field = value
            setChanged()
        }

    /** What the stars in it look like. Only the lowest block of a cube has this on a client. */
    val shown = ShownLook()
    private var sentLook: StarLook? = null

    /** Tells the clients when the stars look different, at most once a second. */
    private fun sendLook(level: ServerLevel, star: MicroStar) {
        if (Math.floorMod(level.gameTime + worldPosition.hashCode(), LOOK_TICKS) != 0) return
        val look = StarLook.of(star)
        if (look == sentLook) return
        sentLook = look
        level.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = super.getUpdateTag(registries).also { tag ->
        val look = star?.takeIf { it.corner == worldPosition }?.let(StarLook::of) ?: return@also
        tag.putInt(STAR_COUNT, look.count)
        tag.putInt(STAR_GLOW, look.glow)
    }

    fun look() {
        (level as? ServerLevel)?.scheduleTick(worldPosition, blockState.block, 1)
    }

    fun serverTick(level: ServerLevel) {
        val star = star?.takeIf { it.corner != null } ?: return
        star.tick(level.gameTime)
        if (star.corner != worldPosition) return
        star.pull(level, this)
        sendLook(level, star)
    }

    /** Whether a pipe or another block of the network joins it on [side], or one that can bring FE. */
    fun isConnected(level: ServerLevel, side: Direction): Boolean {
        val next = worldPosition.relative(side)
        val other = level.getBlockEntity(next)
        if (other is MicroStarBlockEntity) return false
        val joined = other is Connectable && PipeBlock.computePipeFlag(level, worldPosition, side) && other.usesAdjacency() && other.canConnectAdjacentTo(this)
        return joined || level.getCapability(Capabilities.Energy.BLOCK, next, side.opposite) != null
    }

    /** Only the edges of a finished cube are on the network. Pipes ask for this on the client too. */
    override fun usesAdjacency(): Boolean = MicroStarBlock.isEdge(blockState)

    /** It is on an edge of a finished cube now, or no longer. */
    fun edgeChanged(level: ServerLevel) {
        if (usesAdjacency()) return NodeConnectionHelper.queueRevalidation(level, worldPosition)
        val lent = networkId?.takeIf { it == fallbackAnchorId }
        val joined = Direction.entries.map(worldPosition::relative).filter { level.isLoaded(it) && level.getBlockEntity(it) is Connectable } + worldPosition
        for (pos in joined) NodeConnectionHelper.queueRevalidation(level, pos, joined)
        lent?.let(NetworkInventoryCache::removeByUUID)
    }

    override fun toggleForcedPipeBlock(side: Direction) {
        // Where nothing connects, a wrench would cut off what may be an edge later, and nobody would see it.
        if (!usesAdjacency() && !forcedPipeBlocked(side)) return
        super.toggleForcedPipeBlock(side)
        look()
    }

    override fun onLoad() {
        super.onLoad()
        look()
        star?.loaded(level!!.gameTime)
    }

    override fun setLevel(level: Level) {
        super.setLevel(level)
        if (starId != null && level is ServerLevel && level.server.isSameThread) {
            val stars = MicroStars.of(level)
            if (starId != stars.at(worldPosition)?.id) stars.recheck(worldPosition)
        }
    }

    // As a Node does, so a network without a Controller can use it too.
    override fun isFallbackAnchor(): Boolean = usesAdjacency()
    override val fallbackAnchorId: UUID? get() = level?.let { NetworkIds.nodeAnchor(it, worldPosition) }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        // A mover can save a block from an older world before it ticks for the first time.
        val id = starId ?: if ((level as? ServerLevel)?.server?.isSameThread == true) star?.id else null
        output.storeNullable("storage", UUIDUtil.CODEC, id)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        starId = input.read("storage", UUIDUtil.CODEC).orElse(null)
        input.getInt(STAR_COUNT).ifPresent { shown.set(StarLook(it.coerceIn(1, StarLook.MAX_COUNT), input.getIntOr(STAR_GLOW, 0).coerceIn(0, StarLook.MAX_GLOW))) }
        // Some movers load into an existing block, others load it before setting its level.
        if (starId != null) stars?.recheck(worldPosition)
        look()
    }

    override fun setRemoved() {
        val lent = networkId?.takeIf { it == fallbackAnchorId }
        val level = level as? ServerLevel
        val gone = level != null && isGone(level)
        if (gone) blockDestroyed = true
        super.setRemoved()
        if (level == null) return
        if (!gone) return MicroStars.of(level).recheck(worldPosition)
        lent?.let(NetworkInventoryCache::removeByUUID)
        MicroStars.of(level).remove(worldPosition)
    }

    /** Whether another block is here now, and it isn't just unloaded. `/setblock` and `/fill` tell in no other way. */
    private fun isGone(level: ServerLevel): Boolean {
        val chunk = level.chunkSource.getChunkNow(SectionPos.blockToSectionCoord(worldPosition.x), SectionPos.blockToSectionCoord(worldPosition.z))
        return chunk != null && chunk.getBlockState(worldPosition).block !is MicroStarBlock
    }

    /** The cube's FE for what is on [side] of it, or for whom no side matters. */
    fun energyAt(side: Direction?): EnergyHandler? =
        energy.takeIf { usesAdjacency() && (side == null || blockState.getValue(MicroStarBlock.SIDES.getValue(side)) != StarSide.JOINED) }

    private val energy = object : EnergyHandler {
        private val built get() = star?.takeIf { it.corner != null }?.energy

        override fun getAmountAsLong(): Long = built?.amountAsLong ?: 0L
        override fun getCapacityAsLong(): Long = built?.capacityAsLong ?: 0L
        override fun insert(amount: Int, transaction: TransactionContext): Int = built?.insert(amount, transaction) ?: 0
        override fun extract(amount: Int, transaction: TransactionContext): Int = 0
    }

    private companion object {
        /** Only sent to clients, never saved. */
        const val STAR_COUNT = "starCount"
        const val STAR_GLOW = "starGlow"
        const val LOOK_TICKS = 20
    }
}
