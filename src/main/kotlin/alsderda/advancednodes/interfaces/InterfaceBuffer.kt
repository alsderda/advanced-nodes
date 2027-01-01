package alsderda.advancednodes.interfaces

import com.mojang.serialization.Codec
import damien.nodeworks.script.BufferKey
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.neoforged.neoforge.transfer.ResourceHandler
import net.neoforged.neoforge.transfer.TransferPreconditions
import net.neoforged.neoforge.transfer.resource.Resource
import net.neoforged.neoforge.transfer.transaction.SnapshotJournal
import net.neoforged.neoforge.transfer.transaction.TransactionContext

/**
 * The item slots or the tanks of an Interface Handler. Other blocks can only put things in. Things no craft waits for may
 * take up half of it, so a full storage can't keep the outputs of a craft out.
 */
class InterfaceBuffer<R : Resource>(
    private val empty: R,
    size: Int,
    private val saveKey: String,
    private val codec: Codec<R>,
    private val capacity: (R) -> Int,
    private val keyOf: (R) -> BufferKey.Key,
    /** Whether a craft still waits for more of it than is already here. */
    private val wanted: (BufferKey.Key, String) -> Boolean,
    private val onChange: () -> Unit,
) : ResourceHandler<R> {

    data class Content<R : Resource>(val resource: R, val amount: Int, val line: String)

    inner class Slot : SnapshotJournal<Content<R>>() {
        private val nothing = Content(empty, 0, CraftLines.NONE)
        var content = nothing
            private set
        val resource get() = content.resource
        val amount get() = content.amount
        /** The name of the card it came through, see [CraftLines]. */
        val line get() = content.line
        val isEmpty get() = amount <= 0

        var key: BufferKey.Key? = null
            get() = if (isEmpty) null else field ?: keyOf(resource).also { field = it }
            private set

        internal fun set(to: Content<R>) {
            if (to.resource != content.resource) key = null
            content = if (to.amount <= 0 || to.resource.isEmpty) nothing else to
        }

        internal fun add(resource: R, amount: Int, line: String, transaction: TransactionContext) {
            updateSnapshots(transaction)
            set(Content(resource, this.amount + amount, line))
        }

        /** Outside of any transaction. */
        fun take(taken: Int) {
            set(content.copy(amount = amount - taken))
            onChange()
        }

        override fun createSnapshot() = content
        override fun revertToSnapshot(snapshot: Content<R>) = set(snapshot)
        override fun onRootCommit(originalState: Content<R>) = onChange()
    }

    val slots = List(size) { Slot() }
    val used: Int get() = slots.count { !it.isEmpty }

    /** Takes nothing while its contents are passed on, or they could come right back. */
    var closed = false

    fun held(key: BufferKey.Key): Long = slots.sumOf { if (it.key == key) it.amount.toLong() else 0L }

    override fun size() = slots.size
    override fun getResource(index: Int): R = slots[index].resource
    override fun getAmountAsLong(index: Int): Long = slots[index].amount.toLong()
    override fun getCapacityAsLong(index: Int, resource: R): Long = capacity(resource).toLong()
    override fun isValid(index: Int, resource: R): Boolean = !resource.isEmpty

    override fun insert(index: Int, resource: R, amount: Int, transaction: TransactionContext): Int {
        TransferPreconditions.checkNonEmptyNonNegative(resource, amount)
        if (closed) return 0
        val slot = slots[index]
        val line = TransferLine.current
        if (slot.isEmpty) {
            if (used >= slots.size / 2 && !wanted(keyOf(resource), line)) return 0
        } else if (slot.resource != resource || slot.line != line) return 0
        val taken = minOf(amount, capacity(resource) - slot.amount)
        if (taken <= 0) return 0
        slot.add(resource, taken, line, transaction)
        return taken
    }

    override fun extract(index: Int, resource: R, amount: Int, transaction: TransactionContext): Int = 0

    fun save(output: ValueOutput) {
        if (used == 0) return
        val list = output.childrenList(saveKey)
        for (slot in slots) {
            if (slot.isEmpty) continue
            val o = list.addChild()
            o.store("what", codec, slot.resource)
            o.putInt("amount", slot.amount)
            if (slot.line != CraftLines.NONE) o.putString("line", slot.line)
        }
    }

    fun load(input: ValueInput) {
        val saved = input.childrenListOrEmpty(saveKey).mapNotNull { o ->
            o.read("what", codec).orElse(null)?.let { Content(it, o.getIntOr("amount", 0), o.getStringOr("line", CraftLines.NONE)) }
        }
        slots.forEachIndexed { i, slot -> slot.set(saved.getOrNull(i) ?: Content(empty, 0, CraftLines.NONE)) }
    }
}

/** The name of the card whose items are being moved right now, for [InterfaceBuffer]. */
object TransferLine {
    private val line = ThreadLocal.withInitial { CraftLines.NONE }

    val current: String get() = line.get()

    @JvmStatic
    fun set(name: String?) = line.set(CraftLines.normalize(name))

    @JvmStatic
    fun clear() = line.set(CraftLines.NONE)

    /** [move]s things out of a machine for the card with this [name]. */
    inline fun during(name: String, move: () -> Unit) {
        set(name)
        try {
            move()
        } finally {
            clear()
        }
    }
}
