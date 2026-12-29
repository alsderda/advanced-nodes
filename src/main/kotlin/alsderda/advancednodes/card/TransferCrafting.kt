package alsderda.advancednodes.card

import alsderda.advancednodes.craft.CpuWait
import alsderda.advancednodes.craft.CraftOrder
import alsderda.advancednodes.craft.CraftProblems
import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.node.AdvancedNodeBlockEntity
import alsderda.advancednodes.stock.Craftables
import alsderda.advancednodes.text
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.platform.ItemStorageHandle
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.CraftTreeBuilder
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkStorageHelper
import damien.nodeworks.script.cpu.CraftPlan
import damien.nodeworks.script.cpu.CraftTicket
import damien.nodeworks.script.cpu.Operation
import java.util.IdentityHashMap
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.transfer.item.ItemResource
import net.neoforged.neoforge.transfer.transaction.Transaction

/** One variant delivered for a rule. A zero count records the expected output of a pending order. */
private data class Made(val target: CraftTarget, val count: Long, val data: DataComponentPatch) {
    companion object {
        val CODEC: Codec<Made> = RecordCodecBuilder.create { i ->
            i.group(
                CraftTarget.CODEC.fieldOf("item").forGetter(Made::target),
                Codec.LONG.fieldOf("count").forGetter(Made::count),
                DataComponentPatch.CODEC.optionalFieldOf("data", DataComponentPatch.EMPTY).forGetter(Made::data),
            ).apply(i, ::Made)
        }
    }
}

internal class TransferCrafting(private val node: AdvancedNodeBlockEntity) {
    inner class Order(var job: CraftOrder? = null, var retryAt: Long = 0L, var failures: Int = 0, var problem: Problem? = null) {
        /** The CPU can deliver several variants in one order. Collect one at a time,
         *  and only after the whole order succeeded. */
        val delivered = linkedMapOf<DataComponentPatch, Long>()
        var expected: DataComponentPatch = DataComponentPatch.EMPTY
        val made: Long get() = if (job == null) delivered.values.firstOrNull() ?: 0L else 0L

        fun collected(count: Long) {
            if (count <= 0) return
            val data = delivered.keys.first()
            val left = made - count
            if (left > 0) delivered[data] = left else delivered.remove(data)
            node.level?.blockEntityChanged(node.blockPos)
        }

        fun crafted(template: ItemStackTemplate): (ItemStack) -> Boolean {
            val data = delivered.keys.firstOrNull() ?: template.components()
            return { it.`is`(template.item()) && it.componentsPatch == data }
        }

        /** Whether [job] counts for [made]. One from another mode may have been brought over already. */
        var counts = false
        val wait = CpuWait()
    }

    private var settings = TransferSettings()
    private var channel: ChannelFilter = ChannelFilter.All
    private val orders = HashMap<CraftTarget, Order>()
    /** By rule, whether what would be crafted for it isn't what it wants, and when that was looked up. */
    private val misfits = IdentityHashMap<TransferSettings.Entry, Pair<Long, Boolean>>()

    fun configure(settings: TransferSettings, channel: ChannelFilter) {
        if (this.channel != channel) orders.clear()
        this.settings = settings
        this.channel = channel
        val wanted = if (settings.craft != CraftMode.NEVER && settings.mode != TransferMode.EXTRACT) craftable() else emptySet()
        orders.keys.retainAll(wanted)
        misfits.clear()
        orders.values.forEach {
            it.retryAt = 0L
            it.wait.end()
            it.problem = null
            if (settings.craft != CraftMode.ALWAYS) {
                it.delivered.clear()
                it.counts = false
            }
        }
    }

    /** What the rules name to craft, of the types that are on. */
    private fun craftable(): Set<CraftTarget> = settings.entries.filter { it.type in settings.types }.mapNotNullTo(HashSet()) { it.target }

    fun save(output: ValueOutput) {
        if (orders.values.none { it.job != null || it.made > 0L }) return
        output.putInt("craftChannel", channel.toNbtInt())
        val jobs = output.list("craftOrders", CraftOrder.CODEC)
        val list = output.list("made", Made.CODEC)
        orders.forEach { (target, order) ->
            order.job?.let { jobs.add(it.copy(counts = order.counts)) }
            for ((data, count) in order.delivered) list.add(Made(target, count, data))
            if (order.job != null && order.counts && order.delivered.isEmpty() && !order.expected.isEmpty)
                list.add(Made(target, 0L, order.expected))
        }
    }

    fun load(input: ValueInput) {
        if (settings.craft == CraftMode.NEVER || settings.mode == TransferMode.EXTRACT) return
        // The card stack can change between the last tick of its runtime and saving the node.
        if (input.getIntOr("craftChannel", channel.toNbtInt()) != channel.toNbtInt()) return
        val targets = craftable()
        for (job in input.listOrEmpty("craftOrders", CraftOrder.CODEC)) if (job.target in targets) {
            val order = orders.getOrPut(job.target) { Order() }
            order.job = job
            order.counts = job.counts && settings.craft == CraftMode.ALWAYS
            order.expected = job.target.item?.components() ?: DataComponentPatch.EMPTY
        }
        if (settings.craft != CraftMode.ALWAYS) return
        for ((target, count, data) in input.listOrEmpty("made", Made.CODEC)) if (target in targets) {
            val order = orders.getOrPut(target) { Order() }
            val variant = target.item?.components()?.takeUnless { it.isEmpty } ?: data
            if (count > 0) order.delivered[variant] = count else order.expected = variant
        }
    }

    fun ordered(plan: CraftPlan) = orders.values.any { it.job?.owns(plan) == true }

    fun delivered(plan: CraftPlan, stack: ItemStack, count: Int) {
        val order = orders.values.firstOrNull { it.counts && it.job?.owns(plan) == true } ?: return
        val item = order.job?.target?.item ?: return
        if (!stack.`is`(item.item()) || (!item.components().isEmpty && stack.componentsPatch != item.components())) return
        order.delivered.merge(stack.componentsPatch, count.toLong(), Long::plus)
        node.level?.blockEntityChanged(node.blockPos)
    }

    fun problem(): Problem? = orders.firstNotNullOfOrNull { (target, order) -> order.problem?.let { about(target, it) } }
        ?: misfits.entries.firstOrNull { it.value.second }?.key?.target?.let { about(it, CraftProblems.NO_RECIPE) }

    private fun about(target: CraftTarget, problem: Problem) = Problem(text("transfer_card.item_problem", target.name(), problem.title), problem.details)

    /** Whether [entry] doesn't take what the recipe makes. It has no part in the order then, which other rules
     *  for the same item share. */
    fun isMisfit(run: TransferRun, entry: TransferSettings.Entry, fits: (DataComponentPatch) -> Boolean): Boolean {
        if (settings.craft == CraftMode.NEVER) return false
        val target = entry.target ?: return false
        // A plain item takes any variant.
        if (entry.item != null && !entry.options.asksForData && settings.entries.none { it.options.except }) return false
        val now = run.level.gameTime
        misfits[entry]?.let { (at, misfit) -> if (now - at in 0 until TransferRules.MISSING_RETRY_TICKS) return misfit }
        return (output(run, target)?.let { !fits(it) } ?: false).also { misfits[entry] = now to it }
    }

    fun retrying(now: Long) = orders.values.any { it.retryAt - now in 1L..TransferRules.MISSING_RETRY_TICKS }

    fun pending(run: TransferRun, target: CraftTarget?): Order? {
        if (target == null || settings.craft == CraftMode.NEVER) return null
        return orders.getOrPut(target) { Order() }.also { settle(run, it) }
    }

    fun requestItem(
        run: TransferRun, order: Order, entry: TransferSettings.Entry, inBlock: Long, moved: Long,
        rule: SupplyRule<ItemStack>, takes: (ItemStack) -> Boolean,
    ) {
        val item = entry.single!!
        // What the rule keeps in storage is as good as not there.
        fun toUse(stored: Long) = (stored - entry.options.keep).coerceAtLeast(0L)
        val supply = Supply(
            room = { max -> room(run, item.create(), max.toInt()) },
            stored = { all ->
                val direct = stored(run, item, rule.direct, if (all) run.cards else run.sources(item.item().value()))
                toUse(direct) + rule.reserves.sumOf { pool ->
                    shared(run, item, pool, { rule.matches(it) && pool.matches(it) }, all)
                }
            },
            made = { all -> if (all) stored(run, item, takes, run.cards) else stored(run, item, takes) },
            fits = { data -> rule.matches(item.create().also { it.applyComponents(data) }) },
        )
        order(run, order, entry.target!!, supply, (entry.amount - inBlock).coerceAtLeast(0L), moved)
    }

    fun shared(run: TransferRun, item: ItemStackTemplate, pool: Reserve<ItemStack>, matches: (ItemStack) -> Boolean, all: Boolean): Long {
        val held = stored(run, item, matches, if (all) run.cards else run.sources(item.item().value()))
        return if (held == 0L) 0L else minOf(held, run.itemsToSpare(pool.entry, pool.matches))
    }

    fun requestFluid(run: TransferRun, order: Order, entry: TransferSettings.Entry, inBlock: Long, moved: Long, matches: (String) -> Boolean, available: () -> Long) {
        val target = entry.target!!
        val resource = target.resource!!
        val made = { _: Boolean -> run.storedFluid { it == resource.id } }
        val room = { max: Long -> resource.type.open(run.level, run.pos, run.face)?.simulateInsert(resource.id, max) ?: 0L }
        order(run, order, target, Supply(room, { available() }, made, { matches(resource.id) }), (entry.amount - inBlock).coerceAtLeast(0L), moved)
    }

    /** What [order] asks about the item or fluid it is for: how much of an amount the block would
     *  still take, how much of it storage has, and how much storage has of what is made for this
     *  card. With true they look in every storage, not only where it was last seen. */
    private class Supply(
        val room: (Long) -> Long, val stored: (Boolean) -> Long, val made: (Boolean) -> Long,
        /** Whether the rule takes what a recipe makes with this data. If not, it would be crafted again and again. */
        val fits: (DataComponentPatch) -> Boolean = { true },
    )

    // Without a recipe the CPU can still succeed by pulling the requested item and delivering it again.
    private fun output(run: TransferRun, target: CraftTarget): DataComponentPatch? {
        val item = target.item ?: return DataComponentPatch.EMPTY.takeIf { Craftables.has(run.level, run.network, target) }
        val batch = CraftTreeBuilder.batchOf(target.id, item.components(), run.level, run.network, NetworkInventoryCache.existing(run.network))
            ?: return null
        if (!batch.made.`is`(item.item())) return null
        return batch.made.componentsPatch.takeIf { item.components().isEmpty || item.components() == it }
    }

    private fun CraftPlan.deliversHere(): Boolean {
        val delivery = terminalOpIds.singleOrNull()?.let(::op) as? Operation.Deliver ?: return false
        return delivery.outputChannel == channel && delivery.dependsOn.any { op(it) is Operation.Execute || op(it) is Operation.Process }
    }

    /** Counted in [from], by default only where the item was last seen. */
    private fun stored(run: TransferRun, template: ItemStackTemplate, matches: (ItemStack) -> Boolean, from: List<TransferSource> = run.sources(template.item().value())): Long =
        from.mapNotNull { source -> source.storage?.let { source.card to it } }
            .groupBy { (card, storage) -> NetworkStorageHelper.inventoryOf(run.level, card, storage) }.values
            .sumOf { sides ->
                val variants = HashSet<DataComponentPatch>()
                fun count(storage: ItemStorageHandle, matches: (ItemStack) -> Boolean) =
                    PlatformServices.storage.countStacksOfItems(storage, setOf(template.item().value()), matches)
                val most = sides.maxOf { (_, storage) -> count(storage) { stack -> matches(stack).also { if (it) variants.add(stack.componentsPatch) } } }
                // Each side of a block may hold another variant, but what two sides both show can be the same item.
                if (sides.size == 1 || variants.size < 2) most
                else variants.sumOf { variant -> sides.maxOf { (_, storage) -> count(storage) { it.componentsPatch == variant && matches(it) } } }
            }

    /** Takes note of an order that ended. */
    private fun settle(run: TransferRun, order: Order) {
        val job = order.job ?: return
        val result = job.check(run.level)
        if (result.waiting) return
        order.job = null
        node.level?.blockEntityChanged(node.blockPos)
        if (result.succeeded) {
            order.failures = 0
            // Fluids and deliveries while this node was unloaded have only the recipe to go by.
            if (order.counts && order.delivered.isEmpty()) order.delivered[order.expected] = job.makes
        } else {
            order.delivered.clear()
            fail(order, run.level.gameTime, job.problem)
        }
    }

    /** Craft what is still missing, one order per item or fluid at a time. */
    private fun order(run: TransferRun, order: Order, target: CraftTarget, supply: Supply, amount: Long, moved: Long) {
        val now = run.level.gameTime
        if (order.job != null || amount <= moved) return
        // The matchers still refer to the first variant this run tried to collect.
        if (order.made > 0 && moved == 0L && supply.made(false) < order.made) {
            order.collected(order.made - supply.made(true))
        }
        if (order.made > 0) return
        // Older saves only recorded orders on the CPU.
        val plans = CraftOrder.plansByCpu(run.level, run.network, node.blockPos)
        // Each is waited for by one card only, or two would take what one craft made.
        plans.firstOrNull { (_, plan) -> CraftOrder.isFor(plan, target) && plan.deliversHere() && !node.ordered(plan) }?.let { (cpu, plan) ->
            order.job = CraftOrder(target, CraftTicket(cpu, plan.orderId), plan.rootCount)
            order.counts = settings.craft == CraftMode.ALWAYS
            if (order.counts) order.expected = output(run, target) ?: DataComponentPatch.EMPTY
            run.level.blockEntityChanged(node.blockPos)
            return
        }
        if (!node.settled || now < order.retryAt) return
        val room = supply.room(amount - moved)
        if (room < amount - moved) return
        if (order.wait.mustWait(run.level, run.network, now)) {
            order.problem = CraftProblems.CPUS_BUSY
            return
        }
        val always = settings.craft == CraftMode.ALWAYS
        val limit = if (target.resource != null) TransferSettings.MAX_FLUID_AMOUNT else TransferSettings.MAX_AMOUNT
        val inStorage = if (always) 0L else supply.stored(false)
        val count = TransferRules.toCraft(amount, moved, inStorage, room, limit)
        if (count <= 0) return
        order.wait.end()
        val data = output(run, target) ?: return fail(order, now, CraftProblems.NO_RECIPE)
        // Since it was last looked up. Another rule may still take it.
        if (!supply.fits(data)) return
        // Some may have come into a storage where none was seen yet.
        val confirm = { TransferRules.toCraft(amount, moved, supply.stored(true), room, limit) }.takeIf { !always }
        val result = if (target.resource != null) BlockCraftSubmitter.submit(run.level, node.blockPos, target.resource, count, channel, confirm)
            else BlockCraftSubmitter.submit(run.level, node.blockPos, target.stack(), count, channel, confirm)
        when (result) {
            is BlockCraftSubmitter.Result.Submitted -> {
                order.job = CraftOrder(target, result)
                run.level.blockEntityChanged(node.blockPos)
                order.counts = always
                order.expected = data
                order.problem = null
            }
            BlockCraftSubmitter.Result.NotNeeded -> {
                order.problem = null
                order.retryAt = now + TransferRules.MISSING_RETRY_TICKS
            }
            BlockCraftSubmitter.Result.NoNetwork -> fail(order, now, CraftProblems.NO_CONTROLLER)
            BlockCraftSubmitter.Result.NoCpu -> fail(order, now, CraftProblems.NO_CPU)
            is BlockCraftSubmitter.Result.Failed -> {
                val reason = CraftProblems.explain(result.reason, nameOf = CraftOrder::nameOf)
                if (result.kind == CraftingHelper.Refusal.BUSY) {
                    // Nothing is wrong, others are first.
                    order.problem = reason
                    order.wait.start(run.level, run.network, now)
                } else fail(order, now, reason, result.isMissingIngredients || result.isWaitingForRoom)
            }
        }
    }

    private fun fail(order: Order, now: Long, reason: Problem, onlyMissing: Boolean = false) {
        if (!onlyMissing) order.failures++
        order.problem = reason
        order.retryAt = now + if (onlyMissing) TransferRules.MISSING_RETRY_TICKS else TransferRules.retryDelay(order.failures)
    }

    /** How many of [item] the block would still take, up to [max]. Nothing is moved. */
    private fun room(run: TransferRun, item: ItemStack, max: Int): Long {
        val handler = run.level.getCapability(Capabilities.Item.BLOCK, run.pos, run.face) ?: return 0L
        return Transaction.openRoot().use { handler.insert(ItemResource.of(item), max, it) }.toLong()
    }
}
