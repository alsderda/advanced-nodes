package alsderda.advancednodes.policy

import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.handler.ParallelMode
import alsderda.advancednodes.interfaces.InterfaceDispatch
import alsderda.advancednodes.interfaces.InterfaceHandler
import alsderda.advancednodes.interfaces.InterfaceHandlers
import alsderda.advancednodes.mixin.MachineAccessor
import alsderda.advancednodes.mixin.StepSlotAccessor
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity
import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.network.CardSnapshot
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.resource.ResourceType
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.NetworkStorageHelper
import damien.nodeworks.script.cpu.HandlerReservations
import java.util.concurrent.ConcurrentHashMap
import java.util.function.BiPredicate
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.GlobalPos
import net.minecraft.server.level.ServerLevel
import java.util.IdentityHashMap
import org.slf4j.LoggerFactory

/**
 * The dispatch of an Advanced Multi-Processing Handler with Parallel per input card, for
 * the one Handler call Nodeworks is making on this thread. A card never gets a second recipe,
 * even with room left: a call only uses free cards, and holds those it sent to until its
 * outputs are out, see [CardClaims].
 *
 * With Distributed on, a call spreads its batches over every machine with a free card, on one
 * card each (one per input, when no single card takes them all). With it off, and for what the
 * spread had no room for, it fills one such choice of cards after the other.
 *
 * The Mixin on Nodeworks' `BlockProcessingHandler` opens the call with [begin], narrows the
 * machine bank with [bank], narrows the cards of a send to each of [choices] until all batches
 * are out, notes the cards with [sent], and closes the call with [claim] and [end]. Nodeworks
 * still moves the items.
 */
object PerCardDispatch {
    /** How long a call with no card for it steps aside, as Nodeworks does for a busy Handler. */
    const val BUSY_TICKS = 5

    private class Call(val level: ServerLevel, val handler: GlobalPos, val cpu: GlobalPos, val opId: Int) {
        var snapshot: NetworkSnapshot? = null
        val cards = IdentityHashMap<CardSnapshot, CardClaims.Card>()
        /** The cards of each slot before it was narrowed. */
        val allCards = IdentityHashMap<StepSlotAccessor, List<CardSnapshot>>()
        /** The input slots of the call, set once its machine bank is built. */
        var slots: List<Any> = emptyList()
        /** The cards that got a batch. */
        val used = LinkedHashSet<CardClaims.Card>()
        val fedBlocks = HashSet<BlockPos>()
        /** A card that could take the recipe has another one on it. */
        var taken = false
        /** Those that share crafts with the Interface Handler calling, empty for any other handler. */
        var interfaces: List<InterfaceHandler> = emptyList()
        /** Blocks looked into for ingredients of an earlier recipe, with whether there are any. */
        val leftovers = HashMap<Pair<BlockPos, Direction>, Boolean>()
    }

    private val current = ThreadLocal<Call?>()
    private val logger = LoggerFactory.getLogger("advanced_nodes-handler")
    /** Blocks already logged by [fits]. */
    private val failing: MutableSet<BlockPos> = ConcurrentHashMap.newKeySet()

    /**
     * A Handler call starts. True when it has to wait: a job sent under another Parallel
     * mode is still in the machines. Always resets, so a call that threw can't leak.
     */
    @JvmStatic
    fun begin(cpu: CraftingCoreBlockEntity, handler: ProcessingHandlerBlockEntity, opId: Int): Boolean {
        current.remove()
        val advanced = AdvancedHandler.of(handler) ?: return false
        val level = handler.level as? ServerLevel ?: return false
        val pos = GlobalPos.of(level.dimension(), handler.blockPos)
        val owner = CardClaims.ownerOf(cpu)
        return when (advanced.parallelMode) {
            ParallelMode.ON -> false
            // Nodeworks checked for another job holding the Handler, not its cards.
            ParallelMode.OFF -> CardClaims.anyTaken(pos, owner, opId)
            ParallelMode.PER_INPUT_CARD -> {
                val holder = HandlerReservations.holder(level.dimension(), handler.blockPos)
                if (holder != null && (holder.cpu != owner || holder.opId != opId)) return true
                current.set(Call(level, pos, owner, opId).apply { interfaces = advanced.interfaceHandler?.let(InterfaceHandlers::sharing).orEmpty() })
                false
            }
        }
    }

    @JvmStatic
    fun end() = current.remove()

    /** Is the call on this thread one per input card? */
    @JvmStatic
    fun active(): Boolean = current.get() != null

    /** The micro-network the call reads its input cards from. */
    @JvmStatic
    fun snapshot(snapshot: NetworkSnapshot) {
        val call = current.get() ?: return
        if (call.snapshot === snapshot) return
        call.snapshot = snapshot
        for (node in snapshot.nodes) for ((side, cards) in node.sides) for (card in cards) {
            call.cards[card] = CardClaims.Card(call.level.dimension(), node.pos, side, card.slotIndex)
        }
    }

    /** The cards to try for Nodeworks' input [slots]. Each step narrows the slots to one choice. */
    @JvmStatic
    fun choices(slots: List<Any?>): Iterator<Unit> = narrowings(current.get()!!, slots).map { it() }.iterator()

    /**
     * The [machines] of a call with these input [slots] it may spread its batches over, each
     * narrowed to one choice of free cards. Machines another recipe is on through a different card come last. [takesBatch]
     * tells whether narrowed slots have room for a batch.
     */
    @JvmStatic
    fun bank(slots: List<Any>, machines: List<Any>, takesBatch: BiPredicate<ServerLevel, List<Any>>): List<Any> {
        val call = current.get()!!
        call.slots = slots
        val (shared, idle) = machines.partition { machine ->
            (machine as MachineAccessor).advancedNodesSlots().any { slot ->
                (slot as StepSlotAccessor).advancedNodesCards().any { !free(call, it as CardSnapshot) }
            }
        }
        return (idle + shared).filter { machine ->
            val own = (machine as MachineAccessor).advancedNodesSlots()
            val options = narrowings(call, own).iterator()
            if (!options.hasNext()) return@filter false
            val first = options.next()
            first()
            // The bank checks the room itself. Only another choice makes it worth asking here.
            if (options.hasNext() && !takesBatch.test(call.level, own)) {
                while (options.hasNext()) {
                    options.next()()
                    if (takesBatch.test(call.level, own)) return@filter true
                }
                first()
            }
            true
        }
    }

    /** Every choice of free cards for [slots], best first, as the step that narrows them to it. */
    private fun narrowings(call: Call, slots: List<Any?>): Sequence<() -> Unit> {
        val accessors = slots.map { it as StepSlotAccessor }
        // Slots with the same input always share a card.
        val inputs = accessors.groupBy { it.advancedNodesKey() }.values.toList()
        @Suppress("UNCHECKED_CAST")
        val cards = inputs.map { side -> call.allCards.getOrPut(side.first()) { side.first().advancedNodesCards() as List<CardSnapshot> } }
        val kinds = inputs.map { it.first().advancedNodesIngredient().resource?.type }.distinct()
        if (cards.any { side -> side.any { !free(call, it) } }) call.taken = true
        return CardChoice.choices(
            cards,
            block = { it.capability.adjacentPos },
            priority = { (it.capability as? StorageSideCapability)?.priority ?: 0 },
            free = { free(call, it) },
            live = { card -> kinds.any { reaches(call.level, card, it) } },
            fits = { i, card -> fits(call.level, card, inputs[i]) },
            inBatches = AnDispatch.inBatches(),
        ).map { choice ->
            { for ((i, card) in choice.withIndex()) for (slot in inputs[i]) slot.advancedNodesSetCards(listOf(card)) }
        }
    }

    /** The input slots of the call whose machine bank was built with [bank]. */
    @JvmStatic
    fun slots(): List<Any> = current.get()!!.slots

    /** The level the call's machines are in. */
    @JvmStatic
    fun level(): ServerLevel = current.get()!!.level

    /** A batch went in through [slots], each narrowed to one card. */
    @JvmStatic
    fun sent(slots: List<Any?>) {
        val call = current.get() ?: return
        for (slot in slots) for (card in (slot as StepSlotAccessor).advancedNodesCards()) {
            call.used += cardOf(call, card as CardSnapshot)
            call.fedBlocks += card.capability.adjacentPos
        }
    }

    /** Nothing could be sent: is that because another recipe is on a card? */
    @JvmStatic
    fun waitsForCard(): Boolean = current.get()?.taken == true

    /** The call sent something that now runs until [pending] completes. With [refill] the job was running before, on other cards too. */
    @JvmStatic
    fun claim(cpu: CraftingCoreBlockEntity, opId: Int, pending: CraftingHelper.PendingHandlerJob, refill: Boolean) {
        val call = current.get() ?: return
        if (call.used.isNotEmpty()) CardClaims.claim(cpu, opId, CardClaims.Claim(call.handler, call.used.toList()), pending, refill)
    }

    private fun free(call: Call, card: CardSnapshot): Boolean {
        val at = cardOf(call, card)
        if (CardClaims.taken(at, call.cpu, call.opId)) return false
        // What is in the machine of a card the recipe is on already is its own.
        return call.interfaces.isEmpty() || CardClaims.holds(at, call.cpu, call.opId) || !hasLeftovers(call, card)
    }

    /** Another recipe's ingredients are still in the machine, which an Interface Handler never adds to. */
    private fun hasLeftovers(call: Call, card: CardSnapshot): Boolean {
        val pos = card.capability.adjacentPos
        if (pos in call.fedBlocks) return false
        val face = (card.capability as? StorageSideCapability)?.defaultFace ?: Direction.UP
        return call.leftovers.getOrPut(pos to face) { InterfaceDispatch.holdsIngredient(call.level, pos, face, call.interfaces) }
    }

    /** Falls back to what the card faces, should Nodeworks list a card that is on no Node. */
    private fun cardOf(call: Call, card: CardSnapshot): CardClaims.Card = call.cards.getOrPut(card) {
        val side = (card.capability as? StorageSideCapability)?.defaultFace ?: Direction.UP
        CardClaims.Card(call.level.dimension(), card.capability.adjacentPos, side, card.slotIndex)
    }

    /** Whether [card]'s block holds [type], items when null. */
    private fun reaches(level: ServerLevel, card: CardSnapshot, type: ResourceType?): Boolean =
        if (type == null) NetworkStorageHelper.getStorage(level, card) != null else NetworkStorageHelper.open(level, card, type) != null

    private fun fits(level: ServerLevel, card: CardSnapshot, slots: List<StepSlotAccessor>): Boolean {
        val ingredient = slots.first().advancedNodesIngredient()
        val need = slots.sumOf { it.advancedNodesPerBatch() }.coerceAtMost(Int.MAX_VALUE.toLong())
        return try {
            val resource = ingredient.resource
            if (resource != null) (NetworkStorageHelper.open(level, card, resource.type)?.simulateInsert(resource.id, need) ?: 0L) >= need
            else NetworkStorageHelper.getStorage(level, card)?.let { PlatformServices.storage.simulateInsertStack(it, ingredient.stack.copyWithCount(need.toInt())) >= need } == true
        } catch (e: Exception) {
            // Some other mod's inventory. It is asked again on every retry, so it is logged once.
            if (failing.add(card.capability.adjacentPos)) logger.warn("Could not ask the block at {} whether it takes a batch", card.capability.adjacentPos, e)
            false
        }
    }
}
