package alsderda.advancednodes.policy

import alsderda.advancednodes.bridge.CardClaimsHolder
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.cpu.HandlerReservations
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.GlobalPos
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput

/**
 * The input cards recipes are on, for Handlers with Parallel per input card. A claim is a
 * Nodeworks [HandlerReservations] entry under the card instead of the Handler, so it ends
 * with the job, is dropped with its craft and is held while the CPU is unloaded, exactly
 * as a Handler with Parallel off is. [OfCpu] keeps it over a reload. Server thread only.
 */
object CardClaims {
    /** Where a card sits: a slot on one side of a Node. */
    data class Card(val dimension: ResourceKey<Level>, val node: BlockPos, val side: Direction, val slot: Int)

    /** The cards one job is on, and the Handler that sent it there. */
    class Claim(val handler: GlobalPos, val cards: List<Card>)

    private class Owner(val cpu: GlobalPos, val opId: Int)

    /** The cards each Handler's jobs took. Entries whose job is over are dropped when read. */
    private val byHandler = HashMap<GlobalPos, HashMap<Card, Owner>>()

    /** Is a job other than op [opId] of [cpu] on [card]? */
    fun taken(card: Card, cpu: GlobalPos, opId: Int): Boolean {
        val holder = HandlerReservations.holder(card as Any) ?: return false
        return holder.cpu != cpu || holder.opId != opId
    }

    /** Is op [opId] of [cpu] on [card]? */
    fun holds(card: Card, cpu: GlobalPos, opId: Int): Boolean =
        HandlerReservations.holder(card as Any)?.let { it.cpu == cpu && it.opId == opId } == true

    /** Is a job other than op [opId] of [cpu] on any card [handler] sent it to? */
    fun anyTaken(handler: GlobalPos, cpu: GlobalPos, opId: Int): Boolean {
        val cards = byHandler[handler] ?: return false
        cards.entries.removeIf { (card, owner) ->
            val holder = HandlerReservations.holder(card as Any)
            holder == null || holder.cpu != owner.cpu || holder.opId != owner.opId
        }
        if (cards.isEmpty()) byHandler.remove(handler)
        return cards.values.any { it.cpu != cpu || it.opId != opId }
    }

    /** A job that just went in takes its cards until [pending] completes. With [refill] it keeps those it has. */
    fun claim(cpu: CraftingCoreBlockEntity, opId: Int, claim: Claim, pending: CraftingHelper.PendingHandlerJob, refill: Boolean) {
        val before = if (refill) of(cpu).cards(opId) else emptyList()
        val all = Claim(claim.handler, (before + claim.cards).distinct())
        of(cpu).put(opId, all)
        cpu.setChanged()
        reserve(ownerOf(cpu), opId, all, pending)
    }

    private fun reserve(cpu: GlobalPos, opId: Int, claim: Claim, pending: CraftingHelper.PendingHandlerJob) {
        for (card in claim.cards) {
            if (HandlerReservations.reserve(card as Any, HandlerReservations.Holder(cpu, opId, pending))) {
                byHandler.getOrPut(claim.handler) { HashMap() }[card] = Owner(cpu, opId)
            }
        }
    }

    fun reset() = byHandler.clear()

    /** [cpu] as Nodeworks names the owner of a reservation. */
    fun ownerOf(cpu: CraftingCoreBlockEntity): GlobalPos = GlobalPos.of(cpu.level?.dimension() ?: Level.OVERWORLD, cpu.blockPos)

    @JvmStatic
    fun of(cpu: CraftingCoreBlockEntity): OfCpu {
        val holder = cpu as Any as CardClaimsHolder
        return holder.advancedNodesCardClaims as? OfCpu ?: OfCpu().also { holder.advancedNodesCardClaims = it }
    }

    /**
     * The claims of one Crafting CPU by op, saved with it beside Nodeworks' resume records
     * and gone when the op's record is. After a load the cards are taken again before
     * anything dispatches, and freed when the resumed job clears its record.
     */
    class OfCpu {
        private val byOp = HashMap<Int, Claim>()
        /** Stand-ins for the jobs of a loaded save, completed when their record goes. */
        private val restored = HashMap<Int, CraftingHelper.PendingHandlerJob>()

        internal fun put(opId: Int, claim: Claim) {
            byOp[opId] = claim
        }

        internal fun cards(opId: Int): List<Card> = byOp[opId]?.cards.orEmpty()

        fun clear(opId: Int) {
            byOp.remove(opId)
            restored.remove(opId)?.complete(true)
        }

        fun clearAll() {
            byOp.clear()
            for (pending in restored.values) pending.complete(true)
            restored.clear()
        }

        fun save(cpu: CraftingCoreBlockEntity, output: ValueOutput) {
            val live = byOp.filterKeys { it in cpu.opResumeInfo }
            if (live.isEmpty()) return
            val list = output.childrenList(KEY)
            for ((opId, claim) in live) {
                val c = list.addChild()
                c.putInt("op", opId)
                c.putString("hdim", claim.handler.dimension().identifier().toString())
                c.putLong("hpos", claim.handler.pos().asLong())
                val cards = c.childrenList("cards")
                for (card in claim.cards) {
                    val o = cards.addChild()
                    o.putString("dim", card.dimension.identifier().toString())
                    o.putLong("node", card.node.asLong())
                    o.putInt("side", card.side.ordinal)
                    o.putInt("slot", card.slot)
                }
            }
        }

        /** After Nodeworks read its resume records: claims without one are over. */
        fun load(cpu: CraftingCoreBlockEntity, input: ValueInput) {
            clearAll()
            for (c in input.childrenListOrEmpty(KEY)) {
                val opId = c.getIntOr("op", -1)
                if (opId !in cpu.opResumeInfo) continue
                val handler = dimension(c.getStringOr("hdim", "")) ?: continue
                val cards = c.childrenListOrEmpty("cards").mapNotNull { o ->
                    val dim = dimension(o.getStringOr("dim", "")) ?: return@mapNotNull null
                    val side = Direction.entries.getOrNull(o.getIntOr("side", -1)) ?: return@mapNotNull null
                    Card(dim, BlockPos.of(o.getLongOr("node", 0L)), side, o.getIntOr("slot", 0))
                }
                if (cards.isNotEmpty()) byOp[opId] = Claim(GlobalPos.of(handler, BlockPos.of(c.getLongOr("hpos", 0L))), cards)
            }
            restore(cpu)
        }

        /** Take the loaded claims' cards again, once the CPU has both its save and its level. */
        fun restore(cpu: CraftingCoreBlockEntity) {
            if (cpu.level !is ServerLevel) return
            for ((opId, claim) in byOp) {
                val pending = restored.getOrPut(opId) { CraftingHelper.PendingHandlerJob() }
                reserve(ownerOf(cpu), opId, claim, pending)
            }
        }

        private fun dimension(id: String): ResourceKey<Level>? =
            id.takeIf { it.isNotEmpty() }?.let { Identifier.tryParse(it) }?.let { ResourceKey.create(Registries.DIMENSION, it) }

        private companion object {
            const val KEY = "advancedNodesCardClaims"
        }
    }
}
