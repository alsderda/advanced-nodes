package alsderda.advancednodes.card

import alsderda.advancednodes.craft.CpuWait
import alsderda.advancednodes.craft.CraftOrder
import alsderda.advancednodes.craft.CraftProblems
import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.node.AdvancedNodeBlockEntity
import alsderda.advancednodes.text
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.platform.ItemStorageHandle
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.resource.Resource
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.NetworkStorageHelper
import damien.nodeworks.script.cpu.CraftPlan
import damien.nodeworks.script.cpu.CraftTicket
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.transfer.item.ItemResource
import net.neoforged.neoforge.transfer.transaction.Transaction

/** How much of [target] an Always craft card has waiting in storage, as saved. */
private data class Made(val target: CraftTarget, val count: Long) {
    companion object {
        val CODEC: Codec<Made> = RecordCodecBuilder.create { i ->
            i.group(
                CraftTarget.CODEC.fieldOf("item").forGetter(Made::target),
                Codec.LONG.fieldOf("count").forGetter(Made::count),
            ).apply(i, ::Made)
        }
    }
}

internal class TransferCrafting(private val node: AdvancedNodeBlockEntity) {
    inner class Order(var job: CraftOrder? = null, var retryAt: Long = 0L, var failures: Int = 0, var problem: Problem? = null) {
        /** Always craft: made for this card and not brought over yet. */
        var made = 0L
            set(value) {
                if (value == field) return
                field = value
                node.level?.blockEntityChanged(node.blockPos)
            }
        /** The data of what is made, once such an item was in storage. */
        var data: DataComponentPatch? = null
        /** Whether [job] counts for [made]. One from another mode may have been brought over already. */
        var counts = false
        val wait = CpuWait()
    }

    private var settings = TransferSettings()
    private var channel: ChannelFilter = ChannelFilter.All
    private val orders = HashMap<CraftTarget, Order>()

    fun configure(settings: TransferSettings, channel: ChannelFilter) {
        this.settings = settings
        this.channel = channel
        val wanted = if (settings.craft != CraftMode.NEVER && settings.mode != TransferMode.EXTRACT) craftable() else emptySet()
        orders.keys.retainAll(wanted)
        orders.values.forEach {
            it.retryAt = 0L
            it.wait.end()
            it.problem = null
            if (settings.craft != CraftMode.ALWAYS) {
                it.made = 0L
                it.counts = false
            }
        }
    }

    /** What the rules name to craft, of the types that are on. */
    private fun craftable(): Set<CraftTarget> = settings.entries.filter { it.type in settings.types }.mapNotNullTo(HashSet()) { it.target }

    fun save(output: ValueOutput) {
        val jobs = output.list("craftOrders", CraftOrder.CODEC)
        orders.values.forEach { order -> order.job?.let { jobs.add(it.copy(counts = order.counts)) } }
        if (orders.values.none { it.made > 0L }) return
        val list = output.list("made", Made.CODEC)
        orders.forEach { (target, order) -> if (order.made > 0L) list.add(Made(target, order.made)) }
    }

    fun load(input: ValueInput) {
        if (settings.craft == CraftMode.NEVER || settings.mode == TransferMode.EXTRACT) return
        val targets = craftable()
        for (job in input.listOrEmpty("craftOrders", CraftOrder.CODEC)) if (job.target in targets) {
            val order = orders.getOrPut(job.target) { Order() }
            order.job = job
            order.counts = job.counts && settings.craft == CraftMode.ALWAYS
        }
        if (settings.craft != CraftMode.ALWAYS) return
        for ((target, count) in input.listOrEmpty("made", Made.CODEC)) if (target in targets) orders.getOrPut(target) { Order() }.made = count
    }

    fun ordered(plan: CraftPlan) = orders.values.any { it.job?.owns(plan) == true }

    fun problem(): Problem? = orders.firstNotNullOfOrNull { (target, order) ->
        order.problem?.let { Problem(text("transfer_card.item_problem", target.name(), it.title), it.details) }
    }


    fun retrying(now: Long) = orders.values.any { it.retryAt - now in 1L..TransferRules.MISSING_RETRY_TICKS }

    fun pending(run: TransferRun, target: CraftTarget?): Order? {
        if (target == null || settings.craft == CraftMode.NEVER) return null
        return orders.getOrPut(target) { Order() }.also { settle(run, it) }
    }

    fun requestItem(
        run: TransferRun, order: Order, entry: TransferSettings.Entry, inBlock: Long, moved: Long,
        matches: (ItemStack) -> Boolean, takes: (ItemStack) -> Boolean,
    ) {
        val item = entry.item!!
        val supply = Supply(
            room = { max -> room(run, item.create(), max.toInt()) },
            stored = { all -> if (all) stored(run, item, matches, run.cards) else stored(run, item, matches) },
            made = { all -> if (all) stored(run, item, takes, run.cards) else stored(run, item, takes) },
        )
        order(run, order, entry.target!!, supply, (entry.amount - inBlock).coerceAtLeast(0L), moved)
    }

    fun requestFluid(run: TransferRun, order: Order, entry: TransferSettings.Entry, inBlock: Long, moved: Long) {
        val target = entry.target!!
        val resource = target.resource!!
        val stored = { _: Boolean -> stored(run, resource) }
        val room = { max: Long -> resource.type.open(run.level, run.pos, run.face)?.simulateInsert(resource.id, max) ?: 0L }
        order(run, order, target, Supply(room, stored, stored), (entry.amount - inBlock).coerceAtLeast(0L), moved)
    }

    /** What [order] asks about the item or fluid it is for: how much of an amount the block would
     *  still take, how much of it storage has, and how much storage has of what is made for this
     *  card. With true they look in every storage, not only where it was last seen. */
    private class Supply(val room: (Long) -> Long, val stored: (Boolean) -> Long, val made: (Boolean) -> Long)

    /** What was made for this card, not an item of the same kind with a name or enchantments. A recipe
     *  may not know its item's data, or not get it right, so it is only trusted once storage had such an item. */
    fun crafted(run: TransferRun, order: Order, template: ItemStackTemplate, matches: (ItemStack) -> Boolean): (ItemStack) -> Boolean {
        if (!template.components().isEmpty) return matches
        val id = BuiltInRegistries.ITEM.getKey(template.item().value()).toString()
        val set = run.network.findInstructionSet(id)?.instructionSet
        val data = (if (set != null) set.outputComponents // none from an old version, which is mostly right
            else run.network.findProcessingApi(id)?.api?.outputs?.firstOrNull { !it.optional && it.itemId == id }?.stack?.componentsPatch) ?: return matches
        val exact = { stack: ItemStack -> stack.`is`(template.item()) && stack.componentsPatch == data }
        if (order.data != data) {
            if (stored(run, template, exact) == 0L) return matches
            order.data = data
        }
        return exact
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

    /** How much of [resource] the cards of the run store, a tank behind several of them once. */
    private fun stored(run: TransferRun, resource: Resource): Long {
        val counted = HashSet<Any>()
        return run.cards.mapNotNull { source -> NetworkStorageHelper.open(run.level, source.card, resource.type)?.let { source.pos to it } }
            .filter { (_, tank) -> tank.inventory?.let(counted::add) ?: true }
            .groupBy({ it.first }) { it.second.amount(resource.id) }.values.sumOf { it.max() }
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
            if (order.counts) order.made += job.makes
        } else fail(order, run.level.gameTime, job.problem)
    }

    /** Craft what is still missing, one order per item or fluid at a time. */
    private fun order(run: TransferRun, order: Order, target: CraftTarget, supply: Supply, amount: Long, moved: Long) {
        val now = run.level.gameTime
        if (order.job != null || amount <= moved) return
        // Older saves only recorded orders on the CPU.
        val plans = CraftOrder.plansByCpu(run.level, NetworkDiscovery.discoverNetwork(run.level, node.blockPos), node.blockPos)
        // Each is waited for by one card only, or two would take what one craft made.
        plans.firstOrNull { (_, plan) -> CraftOrder.isFor(plan, target) && !node.ordered(plan) }?.let { (cpu, plan) ->
            order.job = CraftOrder(target, CraftTicket(cpu, plan.orderId), plan.rootCount)
            order.counts = settings.craft == CraftMode.ALWAYS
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
        // What was made may have been taken by someone else.
        if (order.made > 0 && supply.made(false) < order.made) order.made = minOf(order.made, supply.made(true))
        val always = settings.craft == CraftMode.ALWAYS
        val limit = if (target.resource != null) TransferSettings.MAX_FLUID_AMOUNT else TransferSettings.MAX_AMOUNT
        val inStorage = if (always) order.made else supply.stored(false)
        val count = TransferRules.toCraft(amount, moved, inStorage, room, limit)
        if (count <= 0) return
        order.wait.end()
        // Some may have come into a storage where none was seen yet.
        val confirm = { TransferRules.toCraft(amount, moved, supply.stored(true), room, limit) }.takeIf { !always }
        val result = if (target.resource != null) BlockCraftSubmitter.submit(run.level, node.blockPos, target.resource, count, channel, confirm)
            else BlockCraftSubmitter.submit(run.level, node.blockPos, target.stack(), count, channel, confirm)
        when (result) {
            is BlockCraftSubmitter.Result.Submitted -> {
                order.job = CraftOrder(target, result)
                run.level.blockEntityChanged(node.blockPos)
                order.counts = always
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
