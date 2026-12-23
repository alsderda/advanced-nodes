package alsderda.advancednodes.compat.ae2

import alsderda.advancednodes.NodeworksTexts
import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.stock.Craftables
import appeng.api.config.Actionable
import appeng.api.crafting.IPatternDetails
import appeng.api.networking.IGridNode
import appeng.api.networking.crafting.CalculationStrategy
import appeng.api.networking.crafting.CraftingSubmitErrorCode
import appeng.api.networking.crafting.ICraftingCPU
import appeng.api.networking.crafting.ICraftingLink
import appeng.api.networking.crafting.ICraftingPlan
import appeng.api.networking.crafting.ICraftingProvider
import appeng.api.networking.crafting.ICraftingRequester
import appeng.api.networking.crafting.ICraftingService
import appeng.api.networking.crafting.ICraftingSimulationRequester
import appeng.api.networking.crafting.ICraftingSubmitResult
import appeng.api.networking.security.IActionSource
import appeng.api.stacks.AEFluidKey
import appeng.api.stacks.AEItemKey
import appeng.api.stacks.AEKey
import appeng.api.stacks.GenericStack
import appeng.api.stacks.KeyCounter
import appeng.api.storage.AEKeyFilter
import com.google.common.collect.ImmutableSet
import damien.nodeworks.platform.FluidStacks
import damien.nodeworks.resource.FluidResourceType
import damien.nodeworks.resource.Resource
import damien.nodeworks.resource.ResourceTypes
import damien.nodeworks.script.CraftTreeBuilder
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.cpu.CpuSelection
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.storage.ValueOutput
import org.slf4j.LoggerFactory
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Future

/**
 * A Nodeworks network's crafting as AE2's: a calculation is Nodeworks' craft tree, a job a
 * craft on a Crafting CPU whose result is handed to whoever asked for it. Nodeworks can't tell
 * others its recipes as AE2 patterns, so [getCraftingFor] stays empty.
 */
internal class AntennaCrafting(private val grid: AntennaGrid) : ICraftingService {

    private var craftables: Set<AEKey> = emptySet()
    private var craftablesAt = Long.MIN_VALUE

    private fun craftables(): Set<AEKey> {
        val (level, network) = grid.network() ?: return emptySet()
        if (craftablesAt == Long.MIN_VALUE || level.gameTime - craftablesAt !in 0L..<20L) {
            craftables = Craftables.on(level, network).mapNotNullTo(LinkedHashSet(), ::keyOf)
            craftablesAt = level.gameTime
        }
        return craftables
    }

    override fun isCraftable(what: AEKey): Boolean = what in craftables()
    override fun getCraftables(filter: AEKeyFilter): Set<AEKey> = craftables().filterTo(HashSet()) { filter.matches(it) }
    override fun getFuzzyCraftable(what: AEKey, filter: AEKeyFilter): AEKey? =
        craftables().firstOrNull { it.primaryKey == what.primaryKey && filter.matches(it) }

    override fun beginCraftingCalculation(
        level: Level, requester: ICraftingSimulationRequester, what: AEKey, amount: Long, strategy: CalculationStrategy,
    ): Future<ICraftingPlan> = CompletableFuture.completedFuture(plan(requester.actionSource, what, amount))

    private fun plan(source: IActionSource?, what: AEKey, amount: Long): Plan {
        val output = GenericStack(what, amount)
        val used = KeyCounter()
        val missing = KeyCounter()
        val network = if (source == null) grid.network() else grid.network(source)
        if (network == null || amount !in 1..Int.MAX_VALUE || !isCraftable(what)) {
            missing.add(what, amount)
            return Plan(output, used, missing)
        }
        val open = ArrayDeque<CraftTreeBuilder.CraftTreeNode>()
        open += CraftTreeBuilder.buildCraftTree(idOf(what), amount.toInt(), network.first, network.second, componentsPatch = patchOf(what))
        while (open.isNotEmpty()) {
            val step = open.removeLast()
            open += step.children
            val into = when (step.source) {
                // Without a handler it can't be made, however much there is of what it needs.
                "missing", "process_no_handler" -> missing
                "storage" -> used
                else -> continue
            }
            // An item that no longer exists can't be named, but still has to stop the craft.
            into.add(key(step.itemId, step.componentsPatch) ?: what, step.count.toLong())
        }
        return Plan(output, used, missing)
    }

    private fun key(id: String, patch: DataComponentPatch?): AEKey? {
        ResourceTypes.of(id)?.let { return keyOf(CraftTarget(it)) }
        val item = Identifier.tryParse(id)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) } ?: return null
        return AEItemKey.of(ItemStack(item).also { stack -> patch?.let(stack::applyComponents) })
    }

    override fun submitJob(
        job: ICraftingPlan, requester: ICraftingRequester?, cpu: ICraftingCPU?, prioritizePower: Boolean, source: IActionSource,
    ): ICraftingSubmitResult {
        val what = (job as? Plan)?.finalOutput()?.what()?.takeIf { it is AEItemKey || it is AEFluidKey } ?: return Refused(CraftingSubmitErrorCode.INCOMPLETE_PLAN)
        if (job.simulation()) return Refused(CraftingSubmitErrorCode.INCOMPLETE_PLAN)
        val (level, network) = grid.network(source) ?: return Refused(CraftingSubmitErrorCode.CPU_OFFLINE)
        val amount = job.finalOutput().amount()
        val result = CraftingHelper.craft(
            idOf(what), amount.toInt(), level, network,
            cache = NetworkInventoryCache.existing(network),
            submitterUuid = source.player().map { it.uuid }.orElse(null),
            omitDeliver = requester != null,
            componentsPatch = patchOf(what),
        ) ?: return Refused(errorFor(CraftingHelper.lastFailReason))
        return Accepted(Link(result, requester, what, amount))
    }

    override fun getCraftingFor(what: AEKey): Collection<IPatternDetails> = emptyList()
    override fun getCpus(): ImmutableSet<ICraftingCPU> = ImmutableSet.of()
    override fun canEmitFor(what: AEKey): Boolean = false
    override fun isRequesting(what: AEKey): Boolean = false
    override fun getRequestedAmount(what: AEKey): Long = 0
    override fun isRequestingAny(): Boolean = false
    override fun refreshNodeCraftingProvider(node: IGridNode) = Unit
    override fun addGlobalCraftingProvider(provider: ICraftingProvider) = Unit
    override fun removeGlobalCraftingProvider(provider: ICraftingProvider) = Unit
    override fun refreshGlobalCraftingProvider(provider: ICraftingProvider) = Unit

    private class Plan(private val output: GenericStack, private val used: KeyCounter, private val missing: KeyCounter) : ICraftingPlan {
        override fun finalOutput(): GenericStack = output
        override fun bytes(): Long = 0
        override fun simulation(): Boolean = !missing.isEmpty
        override fun multiplePaths(): Boolean = false
        override fun usedItems(): KeyCounter = used
        override fun emittedItems(): KeyCounter = KeyCounter()
        override fun missingItems(): KeyCounter = missing
        override fun patternTimes(): Map<IPatternDetails, Long> = emptyMap()
    }

    private class Refused(private val code: CraftingSubmitErrorCode) : ICraftingSubmitResult {
        override fun errorCode(): CraftingSubmitErrorCode = code
        override fun errorDetail(): Any? = null
        override fun link(): ICraftingLink? = null
    }

    private class Accepted(private val link: Link) : ICraftingSubmitResult {
        override fun errorCode(): CraftingSubmitErrorCode? = null
        override fun errorDetail(): Any? = null
        override fun link(): ICraftingLink = link
    }

    /** A craft running on a Crafting CPU. */
    private class Link(
        private val run: CraftingHelper.CraftResult, private val requester: ICraftingRequester?,
        private val what: AEKey, private val amount: Long,
    ) : ICraftingLink {
        private val id = UUID.randomUUID()
        private var done = false
        private var canceled = false

        init {
            run.pendingJob?.onCompleteCallback = ::finished
        }

        override fun isDone(): Boolean = done
        // A CPU that was broken or unloaded no longer reports back.
        override fun isCanceled(): Boolean = canceled || (!done && run.cpu?.isRemoved != false)
        override fun isStandalone(): Boolean = requester == null
        override fun getCraftingID(): UUID = id
        override fun writeToNBT(output: ValueOutput) = Unit

        override fun cancel() {
            if (done || isCanceled) return
            canceled = true
            run.cpu?.cancelJob()
        }

        private fun finished(success: Boolean) {
            if (canceled) return
            if (success && requester != null) {
                deliver(requester)
                // Whatever is left over, extras of a batch among them, goes into storage.
                CraftingHelper.releaseCraftResult(run)
            }
            if (success) done = true else canceled = true
            requester?.jobStateChange(this)
        }

        private fun deliver(requester: ICraftingRequester) {
            val cpu = run.cpu ?: return
            var left = amount
            for ((key, entry) in cpu.bufferState.contents()) {
                if (left <= 0) break
                if (if (what is AEItemKey) !what.matches(entry.template) else key.itemId != idOf(what)) continue
                val offered = minOf(left, entry.count)
                val taken = try {
                    requester.insertCraftedItems(this, what, offered, Actionable.MODULATE).coerceIn(0, offered)
                } catch (e: Exception) {
                    logger.error("{} could not take its crafted {}, which goes into storage", requester, what, e)
                    0
                }
                if (taken > 0) cpu.removeFromBuffer(key, taken)
                left -= taken
            }
        }
    }

    companion object {
        private val logger = LoggerFactory.getLogger("advanced_nodes-antenna")

        /** Null for a kind of thing AE2 has no key for. */
        private fun keyOf(target: CraftTarget): AEKey? {
            val resource = target.resource ?: return AEItemKey.of(target.stack())
            if (resource.type !== FluidResourceType) return null
            return FluidStacks.of(resource.id, 1)?.let { AEFluidKey.of(it) }
        }

        /** What Nodeworks calls [key]. */
        private fun idOf(key: AEKey): String = if (key is AEFluidKey) Resource(FluidResourceType, FluidStacks.idOf(key.toStack(1))).key else key.id.toString()

        private fun patchOf(key: AEKey): DataComponentPatch = (key as? AEItemKey)?.readOnlyStack?.componentsPatch ?: DataComponentPatch.EMPTY

        /** Nodeworks says in words why a craft can't start. */
        fun errorFor(reason: String?): CraftingSubmitErrorCode = when {
            reason == null -> CraftingSubmitErrorCode.INCOMPLETE_PLAN
            reason == CraftingHelper.ALL_CPUS_BUSY -> CraftingSubmitErrorCode.CPU_BUSY
            NodeworksTexts.CPU_TOO_SMALL in reason -> CraftingSubmitErrorCode.CPU_TOO_SMALL
            reason == CpuSelection.NOT_TICKING -> CraftingSubmitErrorCode.CPU_OFFLINE
            reason == NodeworksTexts.NO_CPU || reason == CpuSelection.NO_FORMED_CPU -> CraftingSubmitErrorCode.NO_CPU_FOUND
            else -> CraftingSubmitErrorCode.INCOMPLETE_PLAN
        }
    }
}
