package alsderda.advancednodes.craft

import alsderda.advancednodes.bridge.OrderedItem
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.resource.ResourceTypes
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.cpu.CraftState
import damien.nodeworks.script.cpu.CraftStatus
import damien.nodeworks.script.cpu.CraftTicket
import damien.nodeworks.script.cpu.CraftPlan
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack

data class CraftOrder(val target: CraftTarget, val ticket: CraftTicket, val makes: Long, val counts: Boolean = false) {
    private var outcome: CraftStatus? = null

    constructor(target: CraftTarget, submitted: BlockCraftSubmitter.Result.Submitted, counts: Boolean = false) :
        this(target, submitted.ticket, submitted.plan.rootCount, counts) {
        (submitted.plan as Any as OrderedItem).advancedNodesOrdered = target.item
        pending = submitted.pending
    }

    private var pending: CraftingHelper.PendingHandlerJob? = null

    // Keep the result while a tool waits for delivery, even if the CPU is reused or removed.
    fun check(level: ServerLevel): CraftStatus = outcome ?: (pending?.outcome ?: ticket.check(level)).also {
        if (!it.waiting) outcome = it
    }

    fun owns(plan: CraftPlan) = ticket.id == plan.orderId

    val problem: Problem get() {
        val result = outcome
        if (result?.state == CraftState.REMOVED) return CraftProblems.CPU_REMOVED
        return CraftProblems.explain(result?.reason, result?.process, result?.output?.let(::nameOf), ::nameOf)
    }

    companion object {
        val CODEC: Codec<CraftOrder> = RecordCodecBuilder.create { i ->
            i.group(
                CraftTarget.CODEC.fieldOf("target").forGetter(CraftOrder::target),
                BlockPos.CODEC.fieldOf("cpu").forGetter { it.ticket.cpu },
                net.minecraft.core.UUIDUtil.CODEC.fieldOf("id").forGetter { it.ticket.id },
                Codec.LONG.fieldOf("makes").forGetter(CraftOrder::makes),
                Codec.BOOL.fieldOf("counts").forGetter(CraftOrder::counts),
            ).apply(i) { target, cpu, id, makes, counts -> CraftOrder(target, CraftTicket(cpu, id), makes, counts) }
        }

        /** Whether [plan] was ordered for [target], and not for a variant of it. One from an old version only knows the item. */
        fun isFor(plan: CraftPlan, target: CraftTarget): Boolean {
            val item = target.item ?: return plan.rootItemId == target.id
            val ordered = (plan as Any as OrderedItem).advancedNodesOrdered
                ?: return plan.rootItemId == target.id
            return ordered.item() == item.item() && ordered.components() == item.components()
        }

        /** The orders of the block at [requester] on the network's CPUs, from before a reload too. */
        fun plansOf(level: ServerLevel, network: NetworkSnapshot, requester: BlockPos): List<CraftPlan> = plansByCpu(level, network, requester).map { it.second }

        /** [plansOf] with the CPU each is on. */
        fun plansByCpu(level: ServerLevel, network: NetworkSnapshot, requester: BlockPos): List<Pair<BlockPos, CraftPlan>> = network.cpus.flatMap { info ->
            val cpu = (if (level.isLoaded(info.pos)) level.getBlockEntity(info.pos) else null) as? CraftingCoreBlockEntity ?: return@flatMap emptyList()
            (listOfNotNull(cpu.scheduler.currentPlan) + cpu.scheduler.queuedPlans).filter { it.requester == requester }.map { info.pos to it }
        }

        fun nameOf(id: String): Component = ResourceTypes.of(id)?.name ?:
            Identifier.tryParse(id)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) }?.let { ItemStack(it).hoverName } ?: Component.literal(id)
    }
}
