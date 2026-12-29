package alsderda.advancednodes.star

import alsderda.advancednodes.node.NetworkBlockEntity
import alsderda.advancednodes.registry.AnBlockEntities
import damien.nodeworks.block.PipeBlock
import damien.nodeworks.network.Connectable
import damien.nodeworks.network.NetworkIds
import damien.nodeworks.script.NetworkInventoryCache
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.SectionPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.transfer.energy.EnergyHandler
import net.neoforged.neoforge.transfer.transaction.TransactionContext
import java.util.UUID

/** One block of a Micro Star Storage. What is in it belongs to the [MicroStar] of the whole cube. */
class MicroStarBlockEntity(pos: BlockPos, state: BlockState) : NetworkBlockEntity(AnBlockEntities.MICRO_STAR_STORAGE, pos, state) {

    private val stars get() = (level as? ServerLevel)?.let(MicroStars::of)
    val star: MicroStar? get() = stars?.at(worldPosition)

    /** Whether to look around on the next tick, for a cube and for what is connected, after the block or one next to it changed or was loaded. */
    private var looking = true

    fun look() {
        looking = true
    }

    fun serverTick(level: ServerLevel) {
        val stars = MicroStars.of(level)
        if (looking) {
            looking = false
            stars.check(level, worldPosition)
            stars.build(level, worldPosition)
            stars.show(level, worldPosition)
        } else if ((level.gameTime + worldPosition.asLong()) % SOCKET_TICKS == 0L) stars.show(level, worldPosition)
        val star = stars.at(worldPosition)?.takeIf { it.corner != null } ?: return
        star.tick(level.gameTime)
        if (star.corner == worldPosition) star.pull(level, this)
    }

    /** Whether a pipe or another block of the network joins it on [side], or one that can bring FE. */
    fun isConnected(level: ServerLevel, side: Direction): Boolean {
        val next = worldPosition.relative(side)
        val other = level.getBlockEntity(next)
        if (other is MicroStarBlockEntity) return false
        val joined = other is Connectable && PipeBlock.computePipeFlag(level, worldPosition, side) && other.usesAdjacency() && other.canConnectAdjacentTo(this)
        return joined || level.getCapability(Capabilities.Energy.BLOCK, next, side.opposite) != null
    }

    override fun toggleForcedPipeBlock(side: Direction) {
        super.toggleForcedPipeBlock(side)
        look()
    }

    override fun onLoad() {
        super.onLoad()
        star?.loaded(level!!.gameTime)
    }

    // As a Node does, so a network without a Controller can use it too.
    override fun isFallbackAnchor(): Boolean = true
    override val fallbackAnchorId: UUID? get() = level?.let { NetworkIds.nodeAnchor(it, worldPosition) }

    override fun setRemoved() {
        val lent = networkId?.takeIf { it == fallbackAnchorId }
        val level = level as? ServerLevel
        val gone = level != null && isGone(level)
        if (gone) blockDestroyed = true
        super.setRemoved()
        if (level == null || !gone) return
        lent?.let(NetworkInventoryCache::removeByUUID)
        MicroStars.of(level).remove(level, worldPosition)
    }

    /** Whether another block is here now, and it isn't just unloaded. `/setblock` and `/fill` tell in no other way. */
    private fun isGone(level: ServerLevel): Boolean {
        val chunk = level.chunkSource.getChunkNow(SectionPos.blockToSectionCoord(worldPosition.x), SectionPos.blockToSectionCoord(worldPosition.z))
        return chunk != null && chunk.getBlockState(worldPosition).block !is MicroStarBlock
    }

    /** The cube's FE. Stays the same object, so cables don't have to ask again when it is built or taken apart. */
    val energy: EnergyHandler = object : EnergyHandler {
        private val built get() = star?.takeIf { it.corner != null }?.energy

        override fun getAmountAsLong(): Long = built?.amountAsLong ?: 0L
        override fun getCapacityAsLong(): Long = built?.capacityAsLong ?: 0L
        override fun insert(amount: Int, transaction: TransactionContext): Int = built?.insert(amount, transaction) ?: 0
        override fun extract(amount: Int, transaction: TransactionContext): Int = 0
    }

    private companion object {
        /** Some cables and covered pipes connect or let go without a word, so the sockets are checked now and then. */
        const val SOCKET_TICKS = 40L
    }
}
