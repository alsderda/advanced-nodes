package alsderda.advancednodes.stock

import alsderda.advancednodes.card.TransferRules
import alsderda.advancednodes.craft.CpuWait
import alsderda.advancednodes.craft.CraftOrder
import alsderda.advancednodes.craft.CraftProblems
import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.registry.AnBlockEntities
import damien.nodeworks.compat.getBlockPosList
import damien.nodeworks.compat.getStringOrNull
import damien.nodeworks.compat.putBlockPosList
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.Connectable
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NetworkSettingsRegistry
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.render.NodeConnectionRenderer
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkStorageHelper
import damien.nodeworks.script.cpu.CraftPlan
import damien.nodeworks.screen.InventoryTerminalMenu
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import java.util.UUID

/** How an item in a group is doing. */
enum class StockState {
    UNKNOWN,
    STOCKED,
    CRAFTING,
    WAITING,
    PROBLEM;

    companion object {
        val BY_URGENCY = listOf(PROBLEM, WAITING, CRAFTING, UNKNOWN, STOCKED)
    }
}

/**
 * The Stock Manager: keeps the items and fluids of its groups in the network's storage by ordering
 * crafts, a batch at a time, with no more than [StockSettings.maxCpus] running at once.
 *
 * It reads what is stored from the network's inventory cache, which knows of a craft's result as soon as it is delivered.
 * Running orders are read from the plans on the network's CPUs, which are saved with them
 * and name the block that ordered them. So nothing is ordered twice after a reload.
 */
class StockManagerBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(AnBlockEntities.STOCK_MANAGER, pos, state), Connectable {

    class Status {
        var state = StockState.UNKNOWN
        var stored = 0L
        var problem: Problem? = null
        internal var job: CraftOrder? = null
        internal var failures = 0
        internal var retryAt = 0L
        /** What Nodeworks said, which [problem] is made from. */
        internal var reason: String? = null
        internal val wait = CpuWait()
    }

    private class Entry(val group: StockGroup, val item: CraftTarget, val status: Status) {
        private val id = item.id

        fun stored(cache: NetworkInventoryCache, channel: ChannelFilter): Long = when {
            item.resource == null -> cache.variantCount(channel, id, item.item!!.components())
            channel is ChannelFilter.Color -> cache.channelFluidCounts(channel.color)[item.resource.id] ?: 0L
            else -> item.resource.type.remembered(cache, item.resource.id) ?: 0L
        }
    }

    var settings = StockSettings()
        private set
    /** Goes up with every change of [settings]. */
    var revision = 0
        private set
    /** Orders running when they were last counted. */
    var running = 0
        private set

    private val statuses = HashMap<CraftTarget, Status>()
    /** The items of the groups that are on, null after a change of [settings]. */
    private var round: List<Entry>? = null
    /** How many items this round has looked at, starting from [first]. */
    private var next = 0
    private var first = 0
    /** Where the last order was. The next round starts after it, or the items at the front would
     *  take every CPU that comes free. */
    private var lastOrder = -1
    private var nextRoundAt = 0L
    /** When each group whose numbers or channel were just changed may order again, by its id. */
    private val editedUntil = HashMap<Int, Long>()
    /** When orders may start, some time after loading. */
    private var settledAt = -1L

    fun status(item: CraftTarget): Status? = statuses[item]

    fun change(to: StockSettings) {
        if (to == settings) return
        val now = level?.gameTime ?: 0L
        for (group in to.groups) {
            val before = settings.group(group.id) ?: continue
            if (before.stock != group.stock || before.batch != group.batch || to.channel != settings.channel) editedUntil[group.id] = now + StockRules.EDIT_TICKS
        }
        editedUntil.keys.retainAll(to.groups.mapTo(HashSet()) { it.id })
        settings = to
        revision++
        val items = to.groups.flatMapTo(HashSet()) { it.items }
        statuses.keys.retainAll(items)
        // New numbers deserve a new try.
        statuses.values.forEach {
            it.retryAt = 0L
            it.wait.end()
        }
        startOver()
        setChanged()
    }

    private fun startOver() {
        round = null
        next = 0
        lastOrder = -1
        nextRoundAt = 0L
    }

    private fun entries(): List<Entry> = round ?: run {
        settings.groups.filter { it.enabled }
            .flatMap { group -> group.items.map { Entry(group, it, statuses.getOrPut(it) { Status() }) } }
            .also { round = it }
    }

    private val viewers = ArrayList<StockViewer>()

    fun opened(player: ServerPlayer, menu: InventoryTerminalMenu) {
        viewers += StockViewer(this, player, menu)
    }

    fun serverTick(level: ServerLevel) {
        if (viewers.isNotEmpty()) viewers.removeIf { !it.tick(level) }
        if (settings.groups.isEmpty() || networkId == null) {
            running = 0
            return
        }
        val now = level.gameTime
        // Chunks load one by one. An order from before may be on a CPU that isn't there yet.
        if (settledAt < 0) settledAt = now + StockRules.SETTLE_TICKS
        if (now < settledAt) return
        val entries = entries()
        val starts = next == 0 || next >= entries.size
        if (starts && now < nextRoundAt) return
        val snapshot = NetworkDiscovery.discoverNetwork(level, worldPosition)
        if (snapshot.isCutOff) return
        val plans = plans(level, snapshot)
        running = count(level, plans)
        if (starts) {
            nextRoundAt = now + StockRules.ROUND_TICKS
            next = 0
            if (entries.isEmpty()) return
            first = lastOrder + 1
        }
        val cache = NetworkInventoryCache.getOrCreate(level, worldPosition)
        var orders = 0
        val end = minOf(entries.size, next + StockRules.ITEMS_PER_TICK)
        while (next < end && orders < StockRules.ORDERS_PER_TICK) {
            val at = (first + next++) % entries.size
            if (look(level, snapshot, cache, entries[at], plans, now)) {
                lastOrder = at
                orders++
            }
        }
    }

    private fun plans(level: ServerLevel, snapshot: NetworkSnapshot) = CraftOrder.plansOf(level, snapshot, worldPosition)

    /** An order on a CPU that just unloaded is only in memory, one from before a reload only on its CPU.
     *  One whose CPU is gone doesn't count, also while its group is off and nobody looks at it. */
    private fun count(level: ServerLevel, plans: List<CraftPlan>): Int =
        plans.size + statuses.values.count { s -> s.job?.let { job -> job.check(level).waiting && plans.none(job::owns) } == true }

    /** Looks after one item. True when it tried to order it. */
    private fun look(level: ServerLevel, snapshot: NetworkSnapshot, cache: NetworkInventoryCache, entry: Entry, plans: List<CraftPlan>, now: Long): Boolean {
        val group = entry.group
        val item = entry.item
        val status = entry.status
        status.stored = entry.stored(cache, settings.channel)
        status.job?.let { job ->
            val result = job.check(level)
            if (result.waiting) {
                status.state = StockState.CRAFTING
                return false
            }
            status.job = null
            setChanged()
            if (result.succeeded) status.failures = 0 else fail(status, now, job.problem)
        }
        if (plans.any { CraftOrder.isFor(it, item) }) {
            status.state = StockState.CRAFTING
            return false
        }
        if (isStocked(status, entry)) return false
        if (now < status.retryAt || now < (editedUntil[group.id] ?: 0L)) return false
        // One that waits had a recipe when it began to, which is checked again once it can start.
        val waited = status.state == StockState.WAITING
        if (!waited && !Craftables.has(level, snapshot, item)) return fail(status, now, CraftProblems.NO_RECIPE)
        if (!StockRules.mayOrder(running, settings.maxCpus) || status.wait.mustWait(level, snapshot, now)) {
            status.state = StockState.WAITING
            return false
        }
        if (waited && !Craftables.has(level, snapshot, item)) return fail(status, now, CraftProblems.NO_RECIPE)
        val channel = settings.channel
        // A craft that can't be delivered anywhere ends up on the ground.
        if (channel is ChannelFilter.Color && NetworkStorageHelper.getStorageCards(snapshot).none { channel.matches(it.channel) })
            return fail(status, now, CraftProblems.noStorageOn(channel.color))
        // [plans] can be from a slightly older look at the network than the order will use.
        if (plans(level, NetworkDiscovery.discoverNetwork(level, worldPosition)).any { CraftOrder.isFor(it, item) }) {
            status.state = StockState.CRAFTING
            return false
        }
        status.wait.end()
        val batch = item.amountOf(group.batch).toInt()
        val result = if (item.resource != null) BlockCraftSubmitter.submit(level, worldPosition, item.resource, batch, channel) {
            status.stored = BlockCraftSubmitter.stored(level, worldPosition, item.resource, channel)
            toOrder(status, entry)
        } else BlockCraftSubmitter.submit(level, worldPosition, item.stack(), batch, channel) {
            status.stored = BlockCraftSubmitter.stored(level, worldPosition, item.stack(), channel)
            toOrder(status, entry)
        }
        when (result) {
            is BlockCraftSubmitter.Result.Submitted -> {
                status.job = CraftOrder(item, result)
                setChanged()
                status.state = StockState.CRAFTING
                running++
            }
            BlockCraftSubmitter.Result.NotNeeded -> isStocked(status, entry)
            BlockCraftSubmitter.Result.NoNetwork -> fail(status, now, CraftProblems.NO_CONTROLLER)
            BlockCraftSubmitter.Result.NoCpu -> fail(status, now, CraftProblems.NO_CPU)
            is BlockCraftSubmitter.Result.Failed ->
                if (result.kind == CraftingHelper.Refusal.BUSY) {
                    // Nothing is wrong, others are first.
                    status.state = StockState.WAITING
                    status.wait.start(level, snapshot, now)
                } else {
                    val known = status.problem?.takeIf { status.reason == result.reason }
                    fail(status, now, known ?: CraftProblems.explain(result.reason, nameOf = CraftOrder::nameOf), result.isMissingIngredients || result.isWaitingForRoom)
                    status.reason = result.reason
                }
        }
        return true
    }

    /** In mB for a fluid. */
    private fun toOrder(status: Status, entry: Entry): Int =
        StockRules.order(status.stored, entry.item.amountOf(entry.group.stock), entry.item.amountOf(entry.group.batch).toInt())

    private fun isStocked(status: Status, entry: Entry): Boolean {
        if (toOrder(status, entry) > 0) return false
        status.state = StockState.STOCKED
        status.failures = 0
        status.retryAt = 0L
        return true
    }

    private fun fail(status: Status, now: Long, reason: Problem, onlyMissing: Boolean = false): Boolean {
        if (!onlyMissing) status.failures++
        status.state = StockState.PROBLEM
        status.problem = reason
        status.reason = null
        status.retryAt = now + if (onlyMissing) TransferRules.MISSING_RETRY_TICKS else TransferRules.retryDelay(status.failures)
        return false
    }

    fun stillValid(player: Player): Boolean =
        !isRemoved && level?.getBlockEntity(worldPosition) === this && player.distanceToSqr(worldPosition.center) <= 64.0

    // ---- Network ------------------------------------------------------------

    private val connections = LinkedHashSet<BlockPos>()
    override var blockDestroyed: Boolean = false
    override var networkId: UUID? = null
    /** One bit per direction, set where a wrench cut the pipe connection. */
    private var blockedPipes = 0

    private fun sync() {
        setChanged()
        level?.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    override fun getConnections(): Collection<BlockPos> = connections
    override fun hasConnection(pos: BlockPos): Boolean = pos in connections
    override fun addConnection(pos: BlockPos): Boolean = connections.add(pos).also { if (it) sync() }
    override fun removeConnection(pos: BlockPos): Boolean = connections.remove(pos).also { if (it) sync() }
    override fun forcedPipeBlocked(side: Direction): Boolean = blockedPipes shr side.ordinal and 1 != 0
    override fun toggleForcedPipeBlock(side: Direction) {
        blockedPipes = blockedPipes xor (1 shl side.ordinal)
        sync()
    }

    override fun setLevel(level: Level) {
        super.setLevel(level)
        if (level is ServerLevel) {
            NodeConnectionHelper.trackNode(level, worldPosition)
            NodeConnectionHelper.queueRevalidation(level, worldPosition)
        }
        NodeConnectionRenderer.trackConnectable(level, worldPosition, true)
    }

    override fun preRemoveSideEffects(pos: BlockPos, state: BlockState) {
        super.preRemoveSideEffects(pos, state)
        blockDestroyed = true
    }

    override fun setRemoved() {
        NodeConnectionRenderer.trackConnectable(level, worldPosition, false)
        (level as? ServerLevel)?.let {
            NodeConnectionHelper.removeAllConnections(it, this)
            NodeConnectionHelper.untrackNode(it, worldPosition)
        }
        super.setRemoved()
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        output.putBlockPosList("connections", connections)
        networkId?.let { output.putString("networkId", it.toString()) }
        if (blockedPipes != 0) output.putInt("forcedPipeBlocked", blockedPipes)
        val jobs = output.list("craftOrders", CraftOrder.CODEC)
        statuses.values.forEach { it.job?.let(jobs::add) }
        output.store("stock", StockSettings.CODEC, settings)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        connections.clear()
        connections.addAll(input.getBlockPosList("connections"))
        networkId = input.getStringOrNull("networkId")?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        blockedPipes = input.getIntOr("forcedPipeBlocked", 0) and 0x3F
        if (level != null) NetworkSettingsRegistry.notifyBlockSynced(worldPosition)
        statuses.clear()
        for (job in input.listOrEmpty("craftOrders", CraftOrder.CODEC)) statuses.getOrPut(job.target) { Status() }.job = job
        settings = input.read("stock", StockSettings.CODEC).orElse(StockSettings())
        startOver()
        revision++
    }

    /** What clients draw. The groups go to whoever has the screen open. */
    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = saveWithoutMetadata(registries).also { it.remove("stock"); it.remove("craftOrders") }
    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)
}
