package alsderda.advancednodes.craft

import alsderda.advancednodes.bridge.OrderedItem
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.resource.ResourceTypes
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.cpu.CraftPlan
import damien.nodeworks.script.cpu.Operation
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack

/** A craft of [target] that a block or card just ordered and waits for. */
class CraftOrder(level: ServerLevel, private val target: CraftTarget, submitted: BlockCraftSubmitter.Result.Submitted) {
    val plan: CraftPlan? = CraftingHelper.currentPlan?.also { (it as Any as OrderedItem).advancedNodesOrdered = target.item }
    private val pending = submitted.pending
    private val cpu = submitted.cpuPos?.let { level.getBlockEntity(it) as? CraftingCoreBlockEntity }

    /** How many it makes, in mB for a fluid: a recipe only runs whole, so it can be more than was asked for. */
    val makes: Long = plan?.rootCount ?: 0L

    /** Why it failed. Only the CPU knows, and only until its next craft, so it is asked right then. */
    var problem: Problem = CraftProblems.explain(null)
        private set

    val isComplete get() = pending.isComplete
    val success get() = pending.success

    init {
        pending.onCompleteCallback = { ok -> if (!ok) problem = ask() }
    }

    private fun ask(): Problem {
        val scheduler = cpu?.scheduler ?: return problem
        val reason = scheduler.currentFailureReason
        val step = scheduler.currentPlan?.ops?.filterIsInstance<Operation.Process>()
            ?.firstOrNull { it.processingApiName.isNotEmpty() && reason?.contains(it.processingApiName) == true }
        return CraftProblems.explain(reason, step?.processingApiName, step?.outputs?.firstOrNull()?.let { nameOf(it.first) }, ::nameOf)
    }

    /** Nobody will hear of it again: its CPU was broken, or loaded anew with its chunk. */
    fun isLost(level: ServerLevel): Boolean = !isComplete && cpu != null && cpu.isRemoved && level.isLoaded(cpu.blockPos)

    fun cpuIsGone(level: ServerLevel): Boolean = isLost(level) && level.getBlockEntity(cpu!!.blockPos) !is CraftingCoreBlockEntity

    /** After [isLost]: the CPU loaded anew and still has this craft. */
    fun goesOn(level: ServerLevel): Boolean {
        val scheduler = (level.getBlockEntity(cpu?.blockPos ?: return false) as? CraftingCoreBlockEntity)?.scheduler ?: return false
        val same = (listOfNotNull(scheduler.currentPlan) + scheduler.queuedPlans).filter {
            it.requester == plan?.requester && isFor(it, target) && it.rootCount == plan?.rootCount
        }
        if (same.any { it === resumed?.plan }) return true
        // One that something else waits for already is another order for the same.
        resumed = PlanWatch.on(same.firstOrNull { !PlanWatch.isWatched(it) } ?: return false)
        return true
    }

    /** Whether [other] is this order, also after its CPU loaded anew. */
    fun owns(other: CraftPlan, level: ServerLevel): Boolean = other === plan || (isLost(level) && goesOn(level) && other === resumed?.plan)

    /** The craft as the CPU loaded it again. */
    private var resumed: PlanWatch? = null

    /** Whether it was seen to finish after its CPU loaded anew. */
    val finishedLater get() = resumed?.succeeded == true

    companion object {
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
