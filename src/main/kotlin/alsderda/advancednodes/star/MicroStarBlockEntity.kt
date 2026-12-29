package alsderda.advancednodes.star

import alsderda.advancednodes.node.NetworkBlockEntity
import alsderda.advancednodes.registry.AnBlockEntities
import damien.nodeworks.network.NetworkIds
import damien.nodeworks.script.NetworkInventoryCache
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.neoforge.transfer.energy.EnergyHandler
import net.neoforged.neoforge.transfer.transaction.TransactionContext
import java.util.UUID

/** One block of a Micro Star Storage. What is in it belongs to the [MicroStar] of the whole cube. */
class MicroStarBlockEntity(pos: BlockPos, state: BlockState) : NetworkBlockEntity(AnBlockEntities.MICRO_STAR_STORAGE, pos, state) {

    private val stars get() = (level as? ServerLevel)?.let(MicroStars::of)
    val star: MicroStar? get() = stars?.at(worldPosition)

    /** Whether to look for a cube on the next tick, after the block or one around it was placed, loaded or broken. */
    private var looking = true

    fun look() {
        looking = true
    }

    fun serverTick(level: ServerLevel) {
        val stars = MicroStars.of(level)
        if (looking) {
            looking = false
            stars.build(level, worldPosition)
            stars.show(level, worldPosition)
        }
        stars.at(worldPosition)?.takeIf { it.corner != null }?.tick(level.gameTime)
    }

    override fun onLoad() {
        super.onLoad()
        star?.loaded(level!!.gameTime)
    }

    override fun preRemoveSideEffects(pos: BlockPos, state: BlockState) {
        super.preRemoveSideEffects(pos, state)
        (level as? ServerLevel)?.let { MicroStars.of(it).remove(it, pos) }
    }

    // As a Node does, so a network without a Controller can use it too.
    override fun isFallbackAnchor(): Boolean = true
    override val fallbackAnchorId: UUID? get() = level?.let { NetworkIds.nodeAnchor(it, worldPosition) }

    override fun setRemoved() {
        val lent = networkId?.takeIf { it == fallbackAnchorId }
        super.setRemoved()
        if (blockDestroyed && level is ServerLevel) lent?.let(NetworkInventoryCache::removeByUUID)
    }

    /** The cube's FE. Stays the same object, so cables don't have to ask again when it is built or taken apart. */
    val energy: EnergyHandler = object : EnergyHandler {
        private val built get() = star?.takeIf { it.corner != null }?.energy

        override fun getAmountAsLong(): Long = built?.amountAsLong ?: 0L
        override fun getCapacityAsLong(): Long = built?.capacityAsLong ?: 0L
        override fun insert(amount: Int, transaction: TransactionContext): Int = built?.insert(amount, transaction) ?: 0
        override fun extract(amount: Int, transaction: TransactionContext): Int = 0
    }
}
