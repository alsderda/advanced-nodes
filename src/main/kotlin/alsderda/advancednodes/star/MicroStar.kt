package alsderda.advancednodes.star

import com.mojang.datafixers.util.Either
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.codecs.RecordCodecBuilder
import damien.nodeworks.platform.ItemStorageHandle
import damien.nodeworks.platform.NeoForgeItemStorageHandle
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.neoforged.neoforge.items.IItemHandler
import net.neoforged.neoforge.transfer.ResourceHandler
import net.neoforged.neoforge.transfer.TransferPreconditions
import net.neoforged.neoforge.transfer.energy.EnergyHandler
import net.neoforged.neoforge.transfer.item.ItemResource
import net.neoforged.neoforge.transfer.transaction.SnapshotJournal
import net.neoforged.neoforge.transfer.transaction.TransactionContext
import java.util.Optional

/**
 * What one Micro Star Storage holds and how it is set. It belongs to no single block: [MicroStars] keeps it
 * for as long as one of its [blocks] is left, so it can be moved by building it again a few blocks further.
 */
class MicroStar(
    blocks: Collection<BlockPos> = emptyList(),
    /** The lowest block of the finished cube, null while it isn't one. */
    var corner: BlockPos? = null,
    slots: Int = 0,
    saved: List<Either<Saved, CompoundTag>> = emptyList(),
    energy: Long = 0L,
    running: Boolean = false,
    settings: StarSettings = StarSettings(),
) {
    /** An item type and how many there are, as they are saved. */
    data class Saved(val item: ItemResource, val count: Long)

    val blocks: MutableSet<BlockPos> = blocks.toHashSet()

    /** Marks the world's data as changed. */
    internal var onChange: () -> Unit = {}

    var settings: StarSettings = settings
        set(value) {
            field = value
            onChange()
        }

    val items = Items()
    val energy = Energy(energy)

    /** False while it is out of FE. Its items are locked then. */
    var running: Boolean = running
        private set

    private var tickedAt = Long.MIN_VALUE

    init {
        items.addSlots(slots.coerceIn(0, StarRules.MAX_SLOTS))
        saved.take(items.size()).forEachIndexed { i, entry -> items.load(i, entry) }
    }

    val cost: Long get() = StarRules.cost(items.largest?.count ?: 0L)
    val capacity: Long get() = StarRules.capacity(cost, energy.stored)

    /** Pays for one tick. Each of its blocks calls this, so it goes on when some of them are unloaded. */
    fun tick(now: Long) {
        if (tickedAt == now) return
        tickedAt = now
        val cost = cost
        if (!running && energy.stored >= StarRules.restartAt(cost)) running = true
        if (running) {
            if (energy.stored >= cost) energy.stored -= cost else running = false
            onChange()
        }
    }

    /** One of its blocks was loaded. The network looks at it before the first tick. */
    fun loaded(now: Long) {
        tickedAt = maxOf(tickedAt, now - 1)
    }

    /** What the network can use at [now]. Null while it isn't built or out of FE, and in chunks that don't
     *  tick, where nobody would pay for it. */
    fun storage(now: Long): ItemStorageHandle? = if (corner != null && running && now - tickedAt in 0L..MISSED_TICKS) handle else null

    private val handle by lazy(LazyThreadSafetyMode.NONE) { NeoForgeItemStorageHandle(IItemHandler.of(items), items) }

    /** One item type, or room for one. */
    inner class Slot : SnapshotJournal<Saved>() {
        var item: ItemResource = ItemResource.EMPTY
            private set
        var count = 0L
            private set

        /** What was saved here and can't be read now, mostly because its mod is missing. Kept until it can be. */
        var unknown: CompoundTag? = null
            internal set

        val isFree get() = item.isEmpty && unknown == null

        internal fun set(item: ItemResource, count: Long) {
            items.moved(this, item)
            this.item = item
            this.count = count
        }

        fun change(item: ItemResource, count: Long, transaction: TransactionContext) {
            updateSnapshots(transaction)
            if (count > 0L) set(item, count) else set(ItemResource.EMPTY, 0L)
        }

        override fun createSnapshot() = Saved(item, count)
        override fun revertToSnapshot(snapshot: Saved) = set(snapshot.item, snapshot.count)
        override fun onRootCommit(originalState: Saved) = onChange()
    }

    /** The slots as the network sees them. A new item goes into a free one, there is never more than one of a kind. */
    inner class Items : ResourceHandler<ItemResource> {
        val slots = ArrayList<Slot>()
        private val byItem = HashMap<ItemResource, Slot>()
        private var counted = false

        /** The slot with the most of one item, null while there is nothing. */
        var largest: Slot? = null
            private set
            get() {
                if (!counted) {
                    field = slots.filter { it.count > 0L }.maxByOrNull { it.count }
                    counted = true
                }
                return field
            }

        val used: Int get() = slots.count { !it.isFree }

        fun addSlots(count: Int) {
            repeat(count) { slots += Slot() }
            onChange()
        }

        internal fun load(index: Int, entry: Either<Saved, CompoundTag>) {
            entry.ifLeft { slots[index].set(it.item, it.count) }.ifRight { slots[index].unknown = it }
        }

        internal fun moved(slot: Slot, to: ItemResource) {
            counted = false
            if (slot.item == to) return
            // A cancelled move can give the item back to its old slot before this one lets go of it.
            if (!slot.item.isEmpty) byItem.remove(slot.item, slot)
            if (!to.isEmpty) byItem[to] = slot
        }

        override fun size(): Int = slots.size
        override fun getResource(index: Int): ItemResource = slots[index].item
        override fun getAmountAsLong(index: Int): Long = slots[index].count
        override fun getCapacityAsLong(index: Int, resource: ItemResource): Long = settings.limit.max
        override fun isValid(index: Int, resource: ItemResource): Boolean = resource.maxStackSize > 1

        override fun insert(resource: ItemResource, amount: Int, transaction: TransactionContext): Int {
            TransferPreconditions.checkNonEmptyNonNegative(resource, amount)
            if (resource.maxStackSize <= 1) return 0
            return insert(byItem[resource] ?: slots.firstOrNull { it.isFree } ?: return 0, resource, amount, transaction)
        }

        override fun insert(index: Int, resource: ItemResource, amount: Int, transaction: TransactionContext): Int {
            TransferPreconditions.checkNonEmptyNonNegative(resource, amount)
            val slot = slots[index]
            if (resource.maxStackSize <= 1 || (byItem[resource] ?: slot) !== slot || !(slot.isFree || slot.item == resource)) return 0
            return insert(slot, resource, amount, transaction)
        }

        /** Takes all of it, also what is above the limit and lost. */
        private fun insert(slot: Slot, resource: ItemResource, amount: Int, transaction: TransactionContext): Int {
            if (amount > 0) slot.change(resource, StarRules.add(slot.count, amount, settings.limit), transaction)
            return amount
        }

        override fun extract(index: Int, resource: ItemResource, amount: Int, transaction: TransactionContext): Int {
            TransferPreconditions.checkNonEmptyNonNegative(resource, amount)
            val slot = slots[index]
            if (slot.item != resource) return 0
            val taken = minOf(amount.toLong(), slot.count)
            if (taken > 0L) slot.change(resource, slot.count - taken, transaction)
            return taken.toInt()
        }
    }

    /** Its FE, filled by any mod's cables. Nothing can be taken out again. */
    inner class Energy(internal var stored: Long) : SnapshotJournal<Long>(), EnergyHandler {
        override fun getAmountAsLong(): Long = stored
        override fun getCapacityAsLong(): Long = capacity

        override fun insert(amount: Int, transaction: TransactionContext): Int {
            TransferPreconditions.checkNonNegative(amount)
            val taken = minOf(amount.toLong(), capacity - stored).toInt()
            if (taken <= 0) return 0
            updateSnapshots(transaction)
            stored += taken
            return taken
        }

        override fun extract(amount: Int, transaction: TransactionContext): Int = 0

        override fun createSnapshot(): Long = stored
        override fun revertToSnapshot(snapshot: Long) {
            stored = snapshot
        }
        override fun onRootCommit(originalState: Long) = onChange()
    }

    private fun save(): List<Either<Saved, CompoundTag>> = items.slots.mapNotNull { slot ->
        slot.unknown?.let { Either.right(it) } ?: if (slot.count > 0L) Either.left(Saved(slot.item, slot.count)) else null
    }

    companion object {
        /** A tick can start before or after its blocks had their turn. */
        private const val MISSED_TICKS = 2L

        private val ITEM: Codec<Saved> = RecordCodecBuilder.create { i ->
            i.group(
                // An item that is something else now, such as one that no longer stacks this way, reads as nothing.
                ItemResource.CODEC.validate { if (it.isEmpty) DataResult.error { "Not an item" } else DataResult.success(it) }.fieldOf("item").forGetter(Saved::item),
                Codec.LONG.fieldOf("count").forGetter(Saved::count),
            ).apply(i, ::Saved)
        }

        val CODEC: Codec<MicroStar> = RecordCodecBuilder.create { i ->
            i.group(
                BlockPos.CODEC.listOf().fieldOf("blocks").forGetter { it.blocks.toList() },
                BlockPos.CODEC.optionalFieldOf("corner").forGetter { Optional.ofNullable(it.corner) },
                Codec.INT.fieldOf("slots").forGetter { it.items.size() },
                Codec.either(ITEM, CompoundTag.CODEC).listOf().fieldOf("items").forGetter(MicroStar::save),
                Codec.LONG.fieldOf("energy").forGetter { it.energy.stored },
                Codec.BOOL.fieldOf("running").forGetter(MicroStar::running),
                StarSettings.CODEC.optionalFieldOf("settings", StarSettings()).forGetter(MicroStar::settings),
            ).apply(i) { blocks, corner, slots, items, energy, running, settings ->
                MicroStar(blocks, corner.orElse(null), slots, items, energy, running, settings)
            }
        }
    }
}
