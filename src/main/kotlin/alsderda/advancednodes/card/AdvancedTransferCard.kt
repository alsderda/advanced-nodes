package alsderda.advancednodes.card

import alsderda.advancednodes.craft.CraftOrder
import alsderda.advancednodes.craft.CraftProblems
import alsderda.advancednodes.craft.IngredientWait
import alsderda.advancednodes.node.AddonCard
import alsderda.advancednodes.node.AdvancedNodeBlockEntity
import alsderda.advancednodes.node.CardRuntime
import alsderda.advancednodes.node.NodeCardEdit
import alsderda.advancednodes.registry.AnMenus
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.card.TransferCard
import damien.nodeworks.network.CardSnapshot
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.platform.ItemStorageHandle
import damien.nodeworks.platform.MoveDeadline
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.platform.ScanCursor
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkRateLimits
import damien.nodeworks.script.NetworkStorageHelper
import damien.nodeworks.script.NetworkTransfer
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.ChestBlock
import net.minecraft.world.level.block.state.properties.ChestType
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.transfer.item.ItemResource
import net.neoforged.neoforge.transfer.transaction.Transaction
import java.util.function.Consumer

/**
 * Moves items between the block an Advanced Node's side faces and the network, see
 * [TransferMode]. Insert and Stock can also have the network craft what storage lacks.
 */
class AdvancedTransferCard(properties: Properties) : AddonCard(properties) {
    override val cardType: String = "advanced_transfer"

    override fun createRuntime(node: AdvancedNodeBlockEntity, side: Direction, slot: Int): CardRuntime = TransferRuntime(node, side)

    override fun openInNode(player: ServerPlayer, session: NodeCardEdit.Session) =
        open(player, InteractionHand.MAIN_HAND, session.working, session.node()?.runtime(session.side, session.slot)?.problem())

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult {
        if (level.isClientSide) return InteractionResult.SUCCESS
        val stack = player.getItemInHand(hand)
        if (player.isShiftKeyDown) {
            if (stack.get(TransferSettings.COMPONENT) == null && !CardChannel.isSet(stack)) return InteractionResult.PASS
            stack.remove(TransferSettings.COMPONENT)
            stack.remove(DataComponents.CUSTOM_DATA)
            (player as ServerPlayer).sendSystemMessage(Component.translatable("message.nodeworks.card_reset"), true)
            return InteractionResult.CONSUME
        }
        open(player as ServerPlayer, hand, stack, null)
        return InteractionResult.CONSUME
    }

    private fun open(player: ServerPlayer, hand: InteractionHand, stack: ItemStack, problem: Component?) {
        val data = TransferCardOpenData(TransferSettings.of(stack), TransferCard.getChannelFilter(stack).toNbtInt(), problem)
        PlatformServices.menu.openExtendedMenu(
            player, Component.translatable("container.advanced_nodes.advanced_transfer_card"), data, TransferCardOpenData.STREAM_CODEC,
            { id, inv, _ -> AdvancedTransferCardMenu(AnMenus.ADVANCED_TRANSFER_CARD, id, inv, hand, data) },
        )
    }

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, display: TooltipDisplay, tooltip: Consumer<Component>, flag: TooltipFlag) {
        super.appendHoverText(stack, context, display, tooltip, flag)
        val s = TransferSettings.of(stack)
        tooltip.accept(Component.translatable("tooltip.advanced_nodes.advanced_node_only").withStyle(ChatFormatting.DARK_AQUA))
        val crafts = if (s.craft && s.mode != TransferMode.EXTRACT) ", crafts what is missing" else ""
        tooltip.accept(Component.literal("Mode: ${s.mode.title}$crafts").withStyle(ChatFormatting.GRAY))
        for (e in s.entries.take(4)) {
            val amount = if (s.mode == TransferMode.STOCK) "${e.amount} × " else ""
            tooltip.accept(Component.literal("    $amount").append(e.item.create().hoverName).withStyle(ChatFormatting.DARK_GRAY))
        }
        if (s.entries.size > 4) tooltip.accept(Component.literal("    ...").withStyle(ChatFormatting.DARK_GRAY))
    }
}

/** One Advanced Transfer Card at work. Only craft orders under way are remembered, and only
 *  while loaded: after a reload a finished order's items are in storage and get used. */
private class TransferRuntime(private val node: AdvancedNodeBlockEntity, private val side: Direction) : CardRuntime {

    private class Order(var job: CraftOrder? = null, var retryAt: Long = 0L, var failures: Int = 0, var problem: String? = null)

    private var settings = TransferSettings()
    private var channel: ChannelFilter = ChannelFilter.All
    private var countdown = 0
    /** Runs in a row that moved nothing, each doubles the wait up to four times the interval. */
    private var idle = 0
    private val orders = HashMap<ItemStackTemplate, Order>()
    private val cursors = HashMap<Pair<Int, BlockPos>, ScanCursor>()

    override fun configure(stack: ItemStack) {
        settings = TransferSettings.of(stack)
        channel = TransferCard.getChannelFilter(stack)
        countdown = 0
        idle = 0
        cursors.clear()
        val wanted = if (settings.craft && settings.mode != TransferMode.EXTRACT) settings.entries.map { it.item }.toSet() else emptySet()
        orders.keys.retainAll(wanted)
        orders.values.forEach { it.retryAt = 0L; it.problem = null }
    }

    override fun suspend() {
        countdown = 0
        idle = 0
    }

    override fun problem(): Component? = orders.entries.firstOrNull { it.value.problem != null }
        ?.let { (item, order) -> item.create().hoverName.copy().append(": ${order.problem}") }

    override fun tick(level: ServerLevel) {
        if (countdown-- > 0) return
        val moved = node.networkId != null && run(level)
        idle = if (moved) 0 else (idle + 1).coerceAtMost(2)
        countdown = (settings.interval shl idle).coerceAtMost(TransferSettings.MAX_INTERVAL) - 1
    }

    /** The storage the run may trade with, and what it needs to report moves. */
    private class Run(
        val level: ServerLevel,
        val snapshot: NetworkSnapshot,
        val target: ItemStorageHandle,
        val pos: BlockPos,
        val face: Direction,
        val cards: List<Pair<CardSnapshot, ItemStorageHandle>>,
        val cache: NetworkInventoryCache?,
        /** The channel of a Storage Card on the same block: its items count as stored already. */
        val counterpart: DyeColor?,
        var left: Long,
    )

    private fun run(level: ServerLevel): Boolean {
        val pos = node.blockPos.relative(side)
        val face = settings.face?.resolve(side) ?: side.opposite
        val target = PlatformServices.storage.getItemStorage(level, pos, face) ?: return false
        val snapshot = NetworkDiscovery.discoverNetwork(level, node.blockPos, TransferCard.SNAPSHOT_MAX_AGE_TICKS)
        val tick = PlatformServices.modState.tickCount
        val itemCap = NetworkRateLimits.forNetwork(node.networkId)
        val cap = minOf(itemCap.availableItems(tick), TransferCard.MAX_ITEMS_PER_RUN)
        if (cap <= 0L) return true

        // A Storage Card on the same block is no source or target, the card would only
        // move the block's items in circles.
        val excluded = sameInventory(level, pos)
        val run = Run(
            level, snapshot, target, pos, face,
            NetworkTransfer.destinationCards(snapshot, channel, excluded)
                .mapNotNull { card -> NetworkStorageHelper.getStorage(level, card)?.let { card to it } },
            NetworkInventoryCache.existing(snapshot.networkId),
            snapshot.storageCards.firstOrNull { (it.capability as? StorageSideCapability)?.adjacentPos in excluded }?.channel,
            cap,
        )
        NetworkRateLimits.forTransferCards(node.networkId).timedMove(tick, atomic = false) {
            if (settings.mode == TransferMode.EXTRACT) extract(run)
            else settings.entries.forEachIndexed { i, entry -> bring(run, i, entry) }
        }
        val moved = cap - run.left
        if (moved > 0L) itemCap.noteItemsMoved(tick, moved)
        return moved > 0L
    }

    private fun sameInventory(level: ServerLevel, pos: BlockPos): Set<BlockPos> {
        val state = level.getBlockState(pos)
        val double = state.block is ChestBlock && state.hasProperty(ChestBlock.TYPE) && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
        return if (double) setOf(pos, pos.relative(ChestBlock.getConnectedDirection(state))) else setOf(pos)
    }

    private fun cursor(entry: Int, pos: BlockPos) = cursors.getOrPut(entry to pos) { ScanCursor() }

    private fun extract(run: Run) {
        val registries = run.level.registryAccess()
        for ((card, storage) in run.cards) {
            if (run.left <= 0L || MoveDeadline.expired()) return
            val cap = card.capability as? StorageSideCapability ?: continue
            run.left -= PlatformServices.storage.moveItems(
                run.target, storage, { true }, run.left, cursor(-1, cap.adjacentPos),
                { stack -> (settings.entries.isEmpty() || settings.entries.any { it.matches(stack) }) && cap.acceptsItem(stack, registries) },
            ) { stack, n -> note(run, stack, n, card.channel, intoNetwork = true) }
        }
    }

    private fun bring(run: Run, index: Int, entry: TransferSettings.Entry) {
        val storage = PlatformServices.storage
        val inBlock = if (settings.mode == TransferMode.STOCK) storage.countStacksByPredicate(run.target, entry::matches) else 0L
        val wanted = TransferRules.wanted(settings.mode, entry.amount, inBlock, run.left)
        val id = BuiltInRegistries.ITEM.getKey(entry.item.item().value()).toString()
        var moved = 0L
        for ((card, source) in run.cards) {
            if (moved >= wanted || MoveDeadline.expired()) break
            val cap = card.capability as? StorageSideCapability ?: continue
            moved += storage.moveItems(
                source, run.target, { it == id }, wanted - moved, cursor(index, cap.adjacentPos), entry::matches,
            ) { stack, n -> note(run, stack, n, card.channel, intoNetwork = false) }
        }
        run.left -= moved
        if (settings.craft) order(run, entry, (entry.amount - inBlock).coerceAtLeast(0L), moved)
    }

    /** Craft what is still missing, one order per item at a time. */
    private fun order(run: Run, entry: TransferSettings.Entry, amount: Long, moved: Long) {
        val order = orders.getOrPut(entry.item) { Order() }
        val now = run.level.gameTime
        order.job?.let { job ->
            val gone = job.cpuIsGone(run.level)
            if (!job.isComplete && !gone) return
            order.job = null
            if (job.success) order.failures = 0
            else if (job.wasRobbed && order.failures == 0) order.failures = 1
            else fail(order, now, if (gone) CraftProblems.CPU_REMOVED else job.problem)
        }
        if (amount <= moved || now < order.retryAt) return
        val item = entry.item.create()
        val room = room(run, item, (amount - moved).toInt())
        if (room <= 0L) return
        val inStorage = run.cards.sumOf { (_, storage) -> PlatformServices.storage.countStacksOfItems(storage, setOf(item.item), entry::matches) }
        val count = TransferRules.toCraft(amount, moved, inStorage, room)
        if (count <= 0) return
        if (IngredientWait.mustWait(run.level, run.snapshot, item, count)) {
            order.retryAt = now + IngredientWait.TICKS
            return
        }
        when (val result = BlockCraftSubmitter.submit(run.level, node.blockPos, item, count, channel)) {
            is BlockCraftSubmitter.Result.Submitted -> {
                order.job = CraftOrder(run.level, result)
                order.problem = null
            }
            BlockCraftSubmitter.Result.NoNetwork -> fail(order, now, CraftProblems.NO_CONTROLLER)
            BlockCraftSubmitter.Result.NoCpu -> fail(order, now, CraftProblems.NO_CPU)
            is BlockCraftSubmitter.Result.Failed -> fail(order, now, CraftProblems.explain(result.reason, nameOf = CraftOrder::nameOf))
        }
    }

    private fun fail(order: Order, now: Long, reason: String) {
        order.failures++
        order.problem = reason
        order.retryAt = now + TransferRules.retryDelay(order.failures)
    }

    /** How many of [item] the block would still take, up to [max]. Nothing is moved. */
    private fun room(run: Run, item: ItemStack, max: Int): Long {
        val handler = run.level.getCapability(Capabilities.Item.BLOCK, run.pos, run.face) ?: return 0L
        return Transaction.openRoot().use { handler.insert(ItemResource.of(item), max, it) }.toLong()
    }

    /** Keeps an open terminal's counts in step, as Nodeworks' Transfer Card does. */
    private fun note(run: Run, stack: ItemStack, count: Long, channel: DyeColor, intoNetwork: Boolean) {
        val cache = run.cache ?: return
        val id = BuiltInRegistries.ITEM.getKey(stack.item).toString()
        val patch = stack.componentsPatch
        val signed = if (intoNetwork) count else -count
        if (run.counterpart != null) {
            // The block is network storage too: the totals stand, only the channels shift.
            if (run.counterpart == channel) return
            cache.onChannelDelta(run.counterpart, id, patch, -signed)
        } else if (intoNetwork) cache.onInserted(id, !patch.isEmpty, count, patch)
        else cache.onExtracted(id, !patch.isEmpty, count, patch)
        cache.onChannelDelta(channel, id, patch, signed)
    }
}
