package alsderda.advancednodes.star

import com.mojang.datafixers.util.Either
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.nbt.CompoundTag
import net.neoforged.neoforge.transfer.ResourceHandler
import net.neoforged.neoforge.transfer.TransferPreconditions
import net.neoforged.neoforge.transfer.resource.Resource
import net.neoforged.neoforge.transfer.transaction.SnapshotJournal
import net.neoforged.neoforge.transfer.transaction.TransactionContext

/**
 * The slots of a Micro Star Storage as the network sees them, for items or for fluids in mB. Something new goes
 * into a free one, there is never more than one of a kind.
 */
class StarSlots<R : Resource>(
    private val empty: R,
    private val fits: (R) -> Boolean,
    private val limit: () -> StarLimit,
    private val onChange: () -> Unit,
) : ResourceHandler<R> {
    /** What is in a slot and how much, as it is saved. */
    data class Saved<R : Resource>(val resource: R, val count: Long)

    /** One item or fluid, or room for one. */
    inner class Slot : SnapshotJournal<Saved<R>>() {
        var resource: R = empty
            private set
        var count = 0L
            private set

        /** What was saved here and can't be read now, mostly because its mod is missing. Kept until it can be. */
        var unknown: CompoundTag? = null
            internal set

        val isFree get() = resource.isEmpty && unknown == null

        internal fun set(resource: R, count: Long) {
            moved(this, resource)
            this.resource = resource
            this.count = count
        }

        fun change(resource: R, count: Long, transaction: TransactionContext) {
            updateSnapshots(transaction)
            if (count > 0L) set(resource, count) else set(empty, 0L)
        }

        override fun createSnapshot() = Saved(resource, count)
        override fun revertToSnapshot(snapshot: Saved<R>) = set(snapshot.resource, snapshot.count)
        override fun onRootCommit(originalState: Saved<R>) = onChange()
    }

    val slots = ArrayList<Slot>()
    private val byResource = HashMap<R, Slot>()
    private var counted = false

    /** The slot with the most in it, null while there is nothing. */
    var largest: Slot? = null
        private set
        get() {
            if (!counted) {
                field = slots.filter { it.count > 0L }.maxByOrNull { it.count }
                counted = true
            }
            return field
        }

    /** The most any slot holds, also of something that can't be read now. */
    val most: Long get() = slots.maxOfOrNull { it.unknown?.getLongOr("count", 0L) ?: it.count } ?: 0L

    val used: Int get() = slots.count { !it.isFree }

    /** Makes it [size] slots. Only an empty one can lose some. */
    internal fun resize(size: Int) {
        while (slots.size < size) slots += Slot()
        while (slots.size > size) slots.removeLast()
    }

    internal fun load(saved: List<Either<Saved<R>, CompoundTag>>) = saved.take(slots.size).forEachIndexed { i, entry ->
        entry.ifLeft { slots[i].set(it.resource, it.count) }.ifRight { if (!it.isEmpty) slots[i].unknown = it }
    }

    /** A free slot before others is an empty entry, so they stay where scripts have them. */
    internal fun save(): List<Either<Saved<R>, CompoundTag>> = slots.dropLastWhile { it.isFree }.map { slot ->
        if (slot.count > 0L) Either.left(Saved(slot.resource, slot.count)) else Either.right(slot.unknown ?: CompoundTag())
    }

    private fun moved(slot: Slot, to: R) {
        counted = false
        if (slot.resource == to) return
        // A cancelled move can give the item back to its old slot before this one lets go of it.
        if (!slot.resource.isEmpty) byResource.remove(slot.resource, slot)
        if (!to.isEmpty) byResource[to] = slot
    }

    override fun size(): Int = slots.size
    override fun getResource(index: Int): R = slots[index].resource
    override fun getAmountAsLong(index: Int): Long = slots[index].count
    override fun getCapacityAsLong(index: Int, resource: R): Long = limit().max
    override fun isValid(index: Int, resource: R): Boolean = fits(resource)

    override fun insert(resource: R, amount: Int, transaction: TransactionContext): Int {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount)
        if (!fits(resource)) return 0
        return insert(byResource[resource] ?: slots.firstOrNull { it.isFree } ?: return 0, resource, amount, transaction)
    }

    override fun insert(index: Int, resource: R, amount: Int, transaction: TransactionContext): Int {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount)
        val slot = slots[index]
        if (!fits(resource) || (byResource[resource] ?: slot) !== slot || !(slot.isFree || slot.resource == resource)) return 0
        return insert(slot, resource, amount, transaction)
    }

    /** Takes all of it, also what is above the limit and lost. */
    private fun insert(slot: Slot, resource: R, amount: Int, transaction: TransactionContext): Int {
        if (amount > 0) slot.change(resource, StarRules.add(slot.count, amount, limit()), transaction)
        return amount
    }

    fun countOf(resource: R): Long = byResource[resource]?.count ?: 0L

    /** How much more of [resource] fits below the limit. */
    fun roomFor(resource: R): Long = when {
        !fits(resource) -> 0L
        resource in byResource -> (limit().max - countOf(resource)).coerceAtLeast(0L)
        else -> if (slots.any { it.isFree }) limit().max else 0L
    }

    /** The same slots, but nothing is lost: what is above the limit isn't taken. */
    val sparing: ResourceHandler<R> = object : ResourceHandler<R> by this {
        private fun fitting(resource: R, amount: Int) = minOf(amount.toLong(), roomFor(resource)).toInt()

        override fun insert(resource: R, amount: Int, transaction: TransactionContext): Int =
            this@StarSlots.insert(resource, fitting(resource, amount), transaction)

        override fun insert(index: Int, resource: R, amount: Int, transaction: TransactionContext): Int =
            this@StarSlots.insert(index, resource, fitting(resource, amount), transaction)
    }

    override fun extract(index: Int, resource: R, amount: Int, transaction: TransactionContext): Int {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount)
        val slot = slots[index]
        if (slot.resource != resource) return 0
        val taken = minOf(amount.toLong(), slot.count)
        if (taken > 0L) slot.change(resource, slot.count - taken, transaction)
        return taken.toInt()
    }

    companion object {
        /** [resource] is saved as [name]. */
        fun <R : Resource> codec(name: String, resource: Codec<R>): Codec<List<Either<Saved<R>, CompoundTag>>> {
            val saved: Codec<Saved<R>> = RecordCodecBuilder.create { i ->
                i.group(
                    // An item that is something else now, such as one that no longer stacks this way, reads as nothing.
                    resource.validate { if (it.isEmpty) DataResult.error { "Nothing in it" } else DataResult.success(it) }.fieldOf(name).forGetter { it.resource },
                    Codec.LONG.fieldOf("count").forGetter { it.count },
                ).apply(i) { kind, count -> Saved(kind, count) }
            }
            return Codec.either(saved, CompoundTag.CODEC).listOf()
        }
    }
}
