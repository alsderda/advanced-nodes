package alsderda.advancednodes.policy

import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.handler.ParallelMode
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
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.GlobalPos
import net.minecraft.server.level.ServerLevel
import java.util.IdentityHashMap
import org.slf4j.LoggerFactory

/**
 * The dispatch of an Advanced Multi-Processing Handler with Parallel per input card, for
 * the one Handler call Nodeworks is making on this thread. A call takes one input card for
 * all its batches (one per input, when no single card takes them all) and holds it until
 * its outputs are out, see [CardClaims], so every other card stays open to another recipe.
 *
 * The Mixin on Nodeworks' `BlockProcessingHandler` opens the call with [begin], hands
 * Nodeworks no machine bank, narrows the cards of the pooled send to each of [choices]
 * until one takes a batch, and closes the call with [claim] and [end]. Nodeworks still
 * moves the items.
 */
object PerCardDispatch {
    /** How long a call with no card for it steps aside, as Nodeworks does for a busy Handler. */
    const val BUSY_TICKS = 5

    private class Call(val level: ServerLevel, val handler: GlobalPos, val cpu: GlobalPos, val opId: Int) {
        var snapshot: NetworkSnapshot? = null
        val cards = IdentityHashMap<CardSnapshot, CardClaims.Card>()
        var chosen: List<CardSnapshot> = emptyList()
        /** A card that could take the recipe has another one on it. */
        var taken = false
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
                current.set(Call(level, pos, owner, opId))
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
    fun choices(slots: List<Any?>): Iterator<Unit> {
        val call = current.get()!!
        val accessors = slots.map { it as StepSlotAccessor }
        // Slots with the same input always share a card.
        val inputs = accessors.groupBy { it.advancedNodesKey() }.values.toList()
        @Suppress("UNCHECKED_CAST")
        val cards = inputs.map { it.first().advancedNodesCards() as List<CardSnapshot> }
        val kinds = inputs.map { it.first().advancedNodesIngredient().resource?.type }.distinct()
        call.taken = cards.any { side -> side.any { !free(call, it) } }
        return CardChoice.choices(
            cards,
            block = { it.capability.adjacentPos },
            priority = { (it.capability as? StorageSideCapability)?.priority ?: 0 },
            free = { free(call, it) },
            live = { card -> kinds.any { reaches(call.level, card, it) } },
            fits = { i, card -> fits(call.level, card, inputs[i]) },
        ).map { choice ->
            for ((i, card) in choice.withIndex()) for (slot in inputs[i]) slot.advancedNodesSetCards(listOf(card))
            call.chosen = choice
        }.iterator()
    }

    /** Nothing could be sent: is that because another recipe is on a card? */
    @JvmStatic
    fun waitsForCard(): Boolean {
        val call = current.get() ?: return false
        call.chosen = emptyList()
        return call.taken
    }

    /** The call sent something that now runs until [pending] completes. */
    @JvmStatic
    fun claim(cpu: CraftingCoreBlockEntity, opId: Int, pending: CraftingHelper.PendingHandlerJob) {
        val call = current.get() ?: return
        val cards = call.chosen.map { cardOf(call, it) }.distinct()
        if (cards.isNotEmpty()) CardClaims.claim(cpu, opId, CardClaims.Claim(call.handler, cards), pending)
    }

    private fun free(call: Call, card: CardSnapshot): Boolean = !CardClaims.taken(cardOf(call, card), call.cpu, call.opId)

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
