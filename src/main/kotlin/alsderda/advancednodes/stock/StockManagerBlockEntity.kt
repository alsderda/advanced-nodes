package alsderda.advancednodes.stock

import alsderda.advancednodes.card.TransferRules
import alsderda.advancednodes.craft.CraftOrder
import alsderda.advancednodes.craft.CraftProblems
import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.node.distinctStorages
import alsderda.advancednodes.registry.AnBlockEntities
import damien.nodeworks.compat.getBlockPosList
import damien.nodeworks.compat.getStringOrNull
import damien.nodeworks.compat.putBlockPosList
import damien.nodeworks.network.CardSnapshot
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.Connectable
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NetworkSettingsRegistry
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.platform.ItemStorageHandle
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.render.NodeConnectionRenderer
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.cpu.CraftPlan
import damien.nodeworks.screen.InventoryTerminalMenu
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStackTemplate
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
 * The Stock Manager: keeps the items of its groups in the network's storage by ordering
 * crafts, a batch at a time, with no more than [StockSettings.maxCpus] running at once.
 *
 * It goes round its items a few per tick, so many items cost no more per tick than a few.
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
    }

    var settings = StockSettings()
        private set
    /** Goes up with every change of [settings]. */
    var revision = 0
        private set
    /** Orders running when they were last counted. */
    var running = 0
        private set

    private val statuses = HashMap<ItemStackTemplate, Status>()
    private var round: List<Pair<StockGroup, ItemStackTemplate>> = emptyList()
    private var craftable: Set<ItemStackTemplate> = emptySet()
    private var next = 0
    private var nextRoundAt = 0L
    /** When each group whose numbers were just changed may order again, by its id. */
    private val editedUntil = HashMap<Int, Long>()
    /** When orders may start, some time after loading. */
    private var settledAt = -1L

    fun status(item: ItemStackTemplate): Status? = statuses[item]

    fun change(to: StockSettings) {
        if (to == settings) return
        val now = level?.gameTime ?: 0L
        for (group in to.groups) {
            val before = settings.group(group.id) ?: continue
            if (before.stock != group.stock || before.batch != group.batch) editedUntil[group.id] = now + StockRules.EDIT_TICKS
        }
        editedUntil.keys.retainAll(to.groups.mapTo(HashSet()) { it.id })
        settings = to
        revision++
        val items = to.groups.flatMapTo(HashSet()) { it.items }
        statuses.keys.retainAll(items)
        // New numbers deserve a new try.
        statuses.values.forEach { it.retryAt = 0L }
        round = emptyList()
        next = 0
        nextRoundAt = 0L
        setChanged()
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
        val snapshot = NetworkDiscovery.discoverNetwork(level, worldPosition, StockRules.ROUND_TICKS)
        if (next >= round.size) {
            if (now < nextRoundAt) return
            nextRoundAt = now + StockRules.ROUND_TICKS
            next = 0
            round = settings.groups.filter { it.enabled }.flatMap { g -> g.items.map { g to it } }
            craftable = if (round.isEmpty()) emptySet() else Craftables.on(level, snapshot)
        }
        val plans = plans(level, snapshot)
        running = count(level, plans)
        if (next >= round.size) return
        val storages = distinctStorages(level, snapshot)
        repeat(minOf(StockRules.ITEMS_PER_TICK, round.size - next)) {
            val (group, item) = round[next++]
            look(level, snapshot, storages, group, item, plans, now)
        }
    }

    private fun plans(level: ServerLevel, snapshot: NetworkSnapshot) = CraftOrder.plansOf(level, snapshot, worldPosition)

    /** An order on a CPU that just unloaded is only in memory, one from before a reload only on its CPU.
     *  One whose CPU is gone doesn't count, also while its group is off and nobody looks at it. */
    private fun count(level: ServerLevel, plans: List<CraftPlan>): Int =
        plans.size + statuses.values.count { s -> s.job?.let { job -> !job.isComplete && !job.isLost(level) && plans.none { it === job.plan } } == true }

    private fun look(level: ServerLevel, snapshot: NetworkSnapshot, storages: List<Pair<CardSnapshot, ItemStorageHandle>>, group: StockGroup, item: ItemStackTemplate, plans: List<CraftPlan>, now: Long) {
        val status = statuses.getOrPut(item) { Status() }
        val components = item.components()
        val only = setOf(item.item().value())
        status.stored = storages.sumOf { (_, storage) ->
            PlatformServices.storage.countStacksOfItems(storage, only) { it.`is`(item.item()) && it.componentsPatch == components }
        }
        status.job?.let { job ->
            if (!job.isComplete && !job.isLost(level)) {
                status.state = StockState.CRAFTING
                return
            }
            status.job = null
            when {
                job.cpuIsGone(level) -> fail(status, now, CraftProblems.CPU_REMOVED)
                // The CPU loaded anew and goes on with it, its plan is found below.
                !job.isComplete -> {}
                job.success -> status.failures = 0
                else -> fail(status, now, job.problem)
            }
        }
        val id = BuiltInRegistries.ITEM.getKey(item.item().value()).toString()
        if (plans.any { it.rootItemId == id }) {
            status.state = StockState.CRAFTING
            return
        }
        val amount = StockRules.order(status.stored, group.stock, group.batch)
        if (amount == 0) {
            status.state = StockState.STOCKED
            status.failures = 0
            status.retryAt = 0L
            return
        }
        if (now < status.retryAt || now < (editedUntil[group.id] ?: 0L)) return
        if (item !in craftable) return fail(status, now, CraftProblems.NO_RECIPE)
        if (!StockRules.mayOrder(running, settings.maxCpus)) {
            status.state = StockState.WAITING
            return
        }
        // [plans] can be from a slightly older look at the network than the order will use.
        if (plans(level, NetworkDiscovery.discoverNetwork(level, worldPosition)).any { it.rootItemId == id }) {
            status.state = StockState.CRAFTING
            return
        }
        when (val result = BlockCraftSubmitter.submit(level, worldPosition, item.create(), amount, ChannelFilter.All)) {
            is BlockCraftSubmitter.Result.Submitted -> {
                status.job = CraftOrder(level, result)
                status.state = StockState.CRAFTING
                running++
            }
            BlockCraftSubmitter.Result.NoNetwork -> fail(status, now, CraftProblems.NO_CONTROLLER)
            BlockCraftSubmitter.Result.NoCpu -> fail(status, now, CraftProblems.NO_CPU)
            is BlockCraftSubmitter.Result.Failed ->
                if (result.reason == CraftingHelper.ALL_CPUS_BUSY) {
                    // Nothing is wrong, others are first.
                    status.state = StockState.WAITING
                    status.retryAt = now + StockRules.BUSY_TICKS
                } else fail(status, now, CraftProblems.explain(result.reason, nameOf = CraftOrder::nameOf))
        }
    }

    private fun fail(status: Status, now: Long, reason: Problem) {
        status.failures++
        status.state = StockState.PROBLEM
        status.problem = reason
        status.retryAt = now + TransferRules.retryDelay(status.failures)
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
        output.store("stock", StockSettings.CODEC, settings)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        connections.clear()
        connections.addAll(input.getBlockPosList("connections"))
        networkId = input.getStringOrNull("networkId")?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        blockedPipes = input.getIntOr("forcedPipeBlocked", 0) and 0x3F
        if (level != null) NetworkSettingsRegistry.notifyBlockSynced(worldPosition)
        settings = input.read("stock", StockSettings.CODEC).orElse(StockSettings())
        revision++
    }

    /** What clients draw. The groups go to whoever has the screen open. */
    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = saveWithoutMetadata(registries).also { it.remove("stock") }
    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)
}
