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
 * The items of a Micro Star Storage as the network sees them, or its fluids in mB. A slot is for one kind and there is
 * never another for it. It stays for that kind when it is empty, so scripts find each where it was. Only a player frees
 * it, see [free]. While [takesNew], something without a slot gets a free one as it goes in. Each stands for as many of
 * the player's slots as [StarRules.slotsEach] says.
 */
class StarSlots<R : Resource>(
    private val empty: R,
    private val fits: (R) -> Boolean,
    private val limit: () -> StarLimit,
    private val takesNew: () -> Boolean,
    private val onChange: () -> Unit,
) : ResourceHandler<R> {
    /** What a slot is for and how much is in it, as it is saved. */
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

        /** How much is in it, also of something that can't be read now. */
        val held: Long get() = unknown?.getLongOr("count", 0L) ?: count

        internal fun set(resource: R, count: Long) {
            moved(this, resource)
            this.resource = resource
            this.count = count
        }

        fun change(resource: R, count: Long, transaction: TransactionContext) {
            updateSnapshots(transaction)
            set(resource, count)
        }

        override fun createSnapshot() = Saved(resource, count)
        override fun revertToSnapshot(snapshot: Saved<R>) = set(snapshot.resource, snapshot.count)
        override fun onRootCommit(originalState: Saved<R>) = onChange()
    }

    val slots = ArrayList<Slot>()

    /** How many slots may be for something. There can be more, from when it had room for them. */
    var room = 0
        private set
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
    val most: Long get() = slots.maxOfOrNull { it.held } ?: 0L

    /** How many slots are for something, with or without anything in them. */
    val used: Int get() = slots.count { !it.isFree }

    /** Gives it [room]. Free slots go, those that are for something stay even when there are too many. */
    internal fun resize(room: Int) {
        this.room = room
        while (slots.size < room) slots += Slot()
        // Scripts address slots by index, so a gap before an occupied slot must stay.
        while (slots.size > room && slots.last().isFree) slots.removeLast()
    }

    internal fun load(saved: List<Either<Saved<R>, CompoundTag>>) {
        while (slots.size < saved.size) slots += Slot()
        saved.forEachIndexed { i, entry -> entry.ifLeft { slots[i].set(it.resource, it.count) }.ifRight { if (!it.isEmpty) slots[i].unknown = it } }
        resize(room)
    }

    /** A free slot before others is an empty entry, so they stay where scripts have them. */
    internal fun save(): List<Either<Saved<R>, CompoundTag>> = slots.dropLastWhile { it.isFree }.map { slot ->
        if (!slot.resource.isEmpty) Either.left(Saved(slot.resource, slot.count)) else Either.right(slot.unknown ?: CompoundTag())
    }

    private fun moved(slot: Slot, to: R) {
        counted = false
        if (slot.resource == to) return
        // A cancelled move can give the item back to its old slot before this one lets go of it.
        if (!slot.resource.isEmpty) byResource.remove(slot.resource, slot)
        if (!to.isEmpty) byResource[to] = slot
    }

    override fun size(): Int = slots.size
    override fun getResource(index: Int): R = slots[index].let { if (it.count > 0L) it.resource else empty }
    override fun getAmountAsLong(index: Int): Long = slots[index].count
    override fun getCapacityAsLong(index: Int, resource: R): Long = if (resource.isEmpty || isValid(index, resource)) limit().max else 0L
    override fun isValid(index: Int, resource: R): Boolean = takes(slots[index], resource)

    private fun takes(slot: Slot, resource: R): Boolean =
        fits(resource) && (slot.resource == resource || takesNew() && slot.isFree && hasRoom && resource !in byResource)

    override fun insert(resource: R, amount: Int, transaction: TransactionContext): Int {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount)
        if (!fits(resource)) return 0
        return insert(byResource[resource] ?: (if (takesNew()) freeSlot() else null) ?: return 0, resource, amount, transaction)
    }

    override fun insert(index: Int, resource: R, amount: Int, transaction: TransactionContext): Int {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount)
        val slot = slots[index]
        if (!takes(slot, resource)) return 0
        return insert(slot, resource, amount, transaction)
    }

    private val hasRoom get() = used < room
    private fun freeSlot() = if (hasRoom) slots.firstOrNull { it.isFree } else null

    /** Takes all of it, also what is above the limit and lost. */
    private fun insert(slot: Slot, resource: R, amount: Int, transaction: TransactionContext): Int {
        if (amount > 0) slot.change(resource, StarRules.add(slot.count, amount, limit()), transaction)
        return amount
    }

    fun countOf(resource: R): Long = byResource[resource]?.count ?: 0L

    /** Whether [resource] goes in, also when all of it is above the limit and lost. */
    fun takes(resource: R): Boolean = fits(resource) && (resource in byResource || takesNew() && hasRoom)

    /** Whether a slot is for [resource]. */
    operator fun contains(resource: R): Boolean = resource in byResource

    /** Has a free slot be for [resource], the one at [index] if it is free. False when there is none, or already one for it. */
    fun list(resource: R, index: Int = -1): Boolean {
        if (resource.isEmpty || !fits(resource) || resource in byResource) return false
        val free = freeSlot() ?: return false
        (slots.getOrNull(index)?.takeIf { it.isFree } ?: free).set(resource, 0L)
        onChange()
        return true
    }

    /** Frees the slot at [index] while it is empty and still for [resource], which is empty for something that can't be read now. */
    fun free(index: Int, resource: R): Boolean {
        val slot = slots.getOrNull(index)?.takeIf { !it.isFree && it.held == 0L && it.resource == resource } ?: return false
        slot.unknown = null
        slot.set(empty, 0L)
        resize(room)
        onChange()
        return true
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
