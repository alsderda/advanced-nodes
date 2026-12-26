package alsderda.advancednodes.card

import alsderda.advancednodes.craft.CpuWait
import alsderda.advancednodes.craft.CraftOrder
import alsderda.advancednodes.craft.CraftProblems
import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.craft.PlanWatch
import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.node.AddonCard
import alsderda.advancednodes.node.AdvancedNodeBlockEntity
import alsderda.advancednodes.node.CardRuntime
import alsderda.advancednodes.node.NodeCardEdit
import alsderda.advancednodes.node.distinctInventories
import alsderda.advancednodes.node.sameInventory
import alsderda.advancednodes.registry.AnMenus
import alsderda.advancednodes.text
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import damien.nodeworks.block.entity.ImportChestBlockEntity
import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.card.TransferCard
import damien.nodeworks.network.CardSnapshot
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.platform.FluidStorageHandle
import damien.nodeworks.platform.ItemStorageHandle
import damien.nodeworks.platform.MoveDeadline
import damien.nodeworks.platform.MoveSpill
import damien.nodeworks.platform.OfferPass
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.platform.Refusals
import damien.nodeworks.platform.RoundRobinTarget
import damien.nodeworks.platform.ScanCursor
import damien.nodeworks.resource.Resource
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.cpu.CraftPlan
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkRateLimits
import damien.nodeworks.script.NetworkStorageHelper
import damien.nodeworks.script.NetworkTransfer
import damien.nodeworks.script.ServerPolicy
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentUtils
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.transfer.item.ItemResource
import net.neoforged.neoforge.transfer.transaction.Transaction
import java.util.function.Consumer

/**
 * Moves items and fluids between the block an Advanced Node's side faces and the network, see
 * [TransferMode]. Insert and Stock can also have the network craft what storage lacks.
 */
class AdvancedTransferCard(properties: Properties) : AddonCard(properties) {
    override val cardType: String = "advanced_transfer"

    override fun createRuntime(node: AdvancedNodeBlockEntity, side: Direction, slot: Int): CardRuntime = TransferRuntime(node, side)

    override fun openInNode(player: ServerPlayer, session: NodeCardEdit.Session) =
        open(player, InteractionHand.MAIN_HAND, session.working, session.node()?.runtime(session.side, session.slot)?.problem())

    override fun openInHand(player: ServerPlayer, hand: InteractionHand) = open(player, hand, player.getItemInHand(hand), null)

    override val settings get() = TransferSettings.COMPONENT

    private fun open(player: ServerPlayer, hand: InteractionHand, stack: ItemStack, problem: Problem?) {
        val data = TransferCardOpenData(TransferSettings.of(stack), TransferCard.getChannelFilter(stack).toNbtInt(), problem, cardName(stack))
        PlatformServices.menu.openExtendedMenu(
            player, Component.translatable("container.advanced_nodes.advanced_transfer_card"), data, TransferCardOpenData.STREAM_CODEC,
            { id, inv, _ -> AdvancedTransferCardMenu(AnMenus.ADVANCED_TRANSFER_CARD, id, inv, hand, data) },
        )
    }

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, display: TooltipDisplay, tooltip: Consumer<Component>, flag: TooltipFlag) {
        super.appendHoverText(stack, context, display, tooltip, flag)
        val s = TransferSettings.of(stack)
        tooltip.accept(Component.translatable("tooltip.advanced_nodes.advanced_node_only").withStyle(ChatFormatting.DARK_AQUA))
        val crafts = s.craft != CraftMode.NEVER && s.mode != TransferMode.EXTRACT
        val mode = if (crafts) text("transfer_card.item.mode_crafting", s.mode.title, s.craft.title) else text("transfer_card.item.mode", s.mode.title)
        tooltip.accept(mode.withStyle(ChatFormatting.GRAY))
        if (s.types != TransferSettings.DEFAULT_TYPES) {
            val types = if (s.types.isEmpty()) text("transfer_card.item.no_types") else
                text("transfer_card.item.types", ComponentUtils.formatList(s.types.sorted(), Component.literal(", ")) { it.title })
            tooltip.accept(types.withStyle(ChatFormatting.GRAY))
        }
        fun line(text: Component) = tooltip.accept(text.copy().withStyle(ChatFormatting.GRAY))
        if (s.interval != TransferSettings.DEFAULT_INTERVAL) line(text("transfer_card.item.interval", s.interval))
        (TransferCard.getChannelFilter(stack) as? ChannelFilter.Color)?.let { line(text("transfer_card.item.channel", Component.translatable("color.minecraft.${it.color.serializedName}"))) }
        s.face?.let { line(text("transfer_card.item.side", it.displayName)) }
        for (e in s.entries.take(4)) {
            val amount = if (s.mode != TransferMode.STOCK) "" else if (e.isFluid) "${e.amount} mB " else "${e.amount} × "
            tooltip.accept(Component.literal("    $amount").append(e.name()).withStyle(ChatFormatting.DARK_GRAY))
        }
        if (s.entries.size > 4) tooltip.accept(Component.literal("    ...").withStyle(ChatFormatting.DARK_GRAY))
    }
}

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

/** One Advanced Transfer Card at work. Craft orders under way are only remembered while
 *  loaded, after a reload they are found on the CPUs. What was made and still waits in
 *  storage is saved with the node. */
private class TransferRuntime(private val node: AdvancedNodeBlockEntity, private val side: Direction) : CardRuntime {
    private companion object {
        const val MAX_SLOTS_COUNTED = 256
        const val RECOUNT_TICKS = 20L
        /** The place in [cursors] of the scans for the [Focus]. */
        const val FOCUS = -2
        /** An item that never runs out may use up this many runs in a row, then the others get one. */
        const val MAX_FOCUS_STREAK = 8
    }

    /**
     * The item that was moved last by the rule on line [entry]. It goes first until there is no more
     * of it or no room, without looking through all that is refused to get back to it.
     */
    private class Focus(val entry: Int, val item: ItemStack, tick: Long) {
        /** Extract: the slots of the block it is in, null when they have to be looked up. */
        var slots: Set<Int>? = null
        /** Extract: where its own scan is. */
        val cursor = ScanCursor()
        var triedAt = tick
        var movedAt = tick
        val matches: (ItemStack) -> Boolean = { ItemStack.isSameItemSameComponents(it, item) }
    }

    private inner class Order(var job: CraftOrder? = null, var retryAt: Long = 0L, var failures: Int = 0, var problem: Problem? = null) {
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
        /** An order from before a reload, and the CPU it is on, while it runs. */
        var earlier: Pair<BlockPos, PlanWatch>? = null
        val wait = CpuWait()
    }

    private var settings = TransferSettings()
    private var channel: ChannelFilter = ChannelFilter.All
    private var countdown = 0
    /** How often the wait is doubled, up to four times the interval, see [TransferRules.Pace]. */
    private var idle = 0
    private val orders = HashMap<CraftTarget, Order>()
    private val cursors = HashMap<Triple<Int, BlockPos, Direction?>, ScanCursor>()
    /** What each entry matches, read from its rule once. */
    private var matchers: List<(ItemStack) -> Boolean>? = null
    /** The same for fluids, null in the lines for items. */
    private var fluidMatchers: List<((String) -> Boolean)?> = emptyList()
    /** Round robin: the Storage Card the next run starts at. */
    private var nextCard = 0
    /** The same for fluids. */
    private var nextTank = 0
    /** What the rules still have to offer the block, and the pace of the runs that did so far. */
    private var pass = OfferPass()
    private var passPace = TransferRules.Pace.SLOWER
    /** The line of the first rule the pass isn't through with yet. */
    private var openEntry = 0
    private var focus: Focus? = null
    /** Extract: the time per tick for asking the Storage Cards about the [focus]. */
    private var focusPass = OfferPass()
    /** Runs in a row that the [focus] left nothing for the others. */
    private var focusStreak = 0
    /** Stock: what the block held of a rule when it was last counted in this pass. */
    private val counted = HashMap<Int, Counted>()
    private class Counted(val held: Long, val at: Long)
    /** The line the next run starts at, past the first if the last run ran out of time. */
    private var nextEntry = 0

    override fun configure(stack: ItemStack) {
        settings = TransferSettings.of(stack)
        channel = TransferCard.getChannelFilter(stack)
        countdown = 0
        idle = 0
        cursors.clear()
        cardsOf = null
        matchers = null
        nextEntry = 0
        pass = OfferPass()
        passPace = TransferRules.Pace.SLOWER
        focus = null
        focusPass = OfferPass()
        focusStreak = 0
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

    private fun dropPass() {
        pass.drop()
        focusPass.drop()
    }

    override fun suspend() {
        dropPass()
        countdown = 0
        idle = 0
    }

    override fun save(output: ValueOutput) {
        if (orders.values.none { it.made > 0L }) return
        val list = output.list("made", Made.CODEC)
        orders.forEach { (target, order) -> if (order.made > 0L) list.add(Made(target, order.made)) }
    }

    override fun load(input: ValueInput) {
        if (settings.craft != CraftMode.ALWAYS || settings.mode == TransferMode.EXTRACT) return
        val targets = craftable()
        for ((target, count) in input.listOrEmpty("made", Made.CODEC)) if (target in targets) orders.getOrPut(target) { Order() }.made = count
    }

    override fun ordered(plan: CraftPlan): Boolean {
        val level = node.level as? ServerLevel ?: return false
        return orders.values.any { it.job?.owns(plan, level) == true || it.earlier?.second?.plan === plan }
    }

    override fun problem(): Problem? = orders.firstNotNullOfOrNull { (target, order) ->
        order.problem?.let { Problem(text("transfer_card.item_problem", target.name(), it.title), it.details) }
    }

    override fun tick(level: ServerLevel) {
        if (countdown-- > 0) return
        if (!ImportChestBlockEntity.shouldRunForRedstone(settings.redstone, level.hasNeighborSignal(node.blockPos))) {
            // Runs right away once the signal changes.
            suspend()
            return
        }
        val connected = node.networkId != null && !NetworkDiscovery.isCutOff(level, node.blockPos)
        if (!connected) dropPass()
        val pace = if (connected) run(level) else TransferRules.Pace.SLOWER
        passPace = maxOf(passPace, pace)
        // Goes on next tick.
        if (pass.unfinished || focusPass.unfinished) return
        val wholePace = passPace
        passPace = TransferRules.Pace.SLOWER
        // One that waits for ingredients tries again soon, however little there is to move.
        val retries = orders.values.any { it.retryAt - level.gameTime in 1L..TransferRules.MISSING_RETRY_TICKS }
        idle = if (retries) 0 else wholePace.next(idle)
        countdown = (settings.interval shl idle).coerceAtMost(TransferSettings.MAX_INTERVAL) - 1
    }

    /** The storage the run may trade with, and what it needs to report moves. */
    private class Run(
        val level: ServerLevel,
        val tick: Long,
        val network: NetworkSnapshot,
        /** The block's items, null when it holds none or none are to be moved. */
        val target: ItemStorageHandle?,
        /** The same for its fluids. */
        val tank: FluidStorageHandle?,
        val pos: BlockPos,
        val face: Direction,
        val cards: List<Source>,
        val cache: NetworkInventoryCache?,
        /** A Storage Card on the same inventory: its items count as stored already. */
        val counterpart: CardSnapshot?,
        val fluidCounterpart: CardSnapshot?,
        var left: Long,
        var fluidLeft: Long = TransferCard.MAX_FLUID_PER_RUN,
    ) {
        /** What stands for the block as long as it is the same one. */
        val block: Any by lazy(LazyThreadSafetyMode.NONE) { level.getBlockEntity(pos) ?: level.getBlockState(pos) }

        /** Whether nothing more may move. */
        val isOver: Boolean get() = left <= 0L || MoveDeadline.expired()

        var pace = TransferRules.Pace.SLOWER
            private set

        /** The rule in the greatest hurry decides. [held] is only asked when something [moved]. */
        fun brought(moved: Long, held: (Long) -> Long) {
            if (moved <= 0L) return
            val now = if (left <= 0L || fluidLeft <= 0L || MoveDeadline.expired()) TransferRules.Pace.FULL
                else TransferRules.pace(moved, held(moved * TransferRules.PLENTY))
            pace = maxOf(pace, now)
        }
    }

    /** Whether [type] is on and there is anything to do for it. Without rules extract takes everything. */
    private fun moves(type: TransferType) = type in settings.types &&
        (settings.entries.any { it.type == type } || (settings.entries.isEmpty() && settings.mode == TransferMode.EXTRACT))

    /** A Storage Card the run may use. What it stores is looked up when the run gets to it, and is
     *  nothing when that is what the card itself faces, through another block: [items] and [fluids]. */
    private class Source(level: ServerLevel, val card: CardSnapshot, items: Any?, fluids: Any?) {
        val storage: ItemStorageHandle? by lazy(LazyThreadSafetyMode.NONE) {
            NetworkStorageHelper.getStorage(level, card)?.takeUnless { items != null && PlatformServices.storage.sharedInventory(it) == items }
        }
        val tank: FluidStorageHandle? by lazy(LazyThreadSafetyMode.NONE) {
            NetworkStorageHelper.getFluidStorage(level, card)?.takeUnless { fluids != null && PlatformServices.storage.sharedInventory(it) == fluids }
        }
        val pos: BlockPos? get() = (card.capability as? StorageSideCapability)?.adjacentPos
    }

    /** The Storage Cards of [cardsOf] this card may use, but for those at [cardsExclude]. */
    private var cards: List<CardSnapshot> = emptyList()
    private var cardsOf: NetworkSnapshot? = null
    private var cardsExclude: Set<BlockPos> = emptySet()
    private var cardsItems: Any? = null

    /** A Storage Card on the block the card faces, or on another block of the same inventory. */
    private var itemCounterpart: CardSnapshot? = null
    private var fluidCounterpart: CardSnapshot? = null

    private fun CardSnapshot.at(places: Set<BlockPos>) = (capability as? StorageSideCapability)?.adjacentPos in places

    private fun cards(level: ServerLevel, snapshot: NetworkSnapshot, exclude: Set<BlockPos>, items: Any?, fluids: Any?): List<CardSnapshot> {
        if (cardsOf !== snapshot || cardsExclude != exclude || cardsItems != items) {
            cardsItems = items
            val same = snapshot.storageCards.firstOrNull { it.at(exclude) }
            val shared = PlatformServices.storage
            itemCounterpart = same ?: items?.let { own -> snapshot.storageCards.firstOrNull { NetworkStorageHelper.getStorage(level, it)?.let(shared::sharedInventory) == own } }
            fluidCounterpart = same ?: fluids?.let { own -> snapshot.storageCards.firstOrNull { NetworkStorageHelper.getFluidStorage(level, it)?.let(shared::sharedInventory) == own } }
            cards = NetworkTransfer.destinationCards(snapshot, channel, exclude)
            cardsOf = snapshot
            cardsExclude = exclude
            // Those of Storage Cards that are gone. Extract also has one for its own block, which is excluded.
            val used = cards.mapNotNullTo(HashSet(exclude)) { (it.capability as? StorageSideCapability)?.adjacentPos }
            cursors.keys.removeIf { (_, pos, _) -> pos !in used }
        }
        return cards
    }

    /** Where to look for [item]: only in inventories it was last seen in, or all without one item to look for. */
    private fun sources(run: Run, item: Item?): List<Source> {
        if (item == null || run.cache == null) return run.cards
        val holding = run.cache.storagesHolding(BuiltInRegistries.ITEM.getKey(item).toString())
            .mapNotNullTo(HashSet()) { (it.capability as? StorageSideCapability)?.adjacentPos }
        return if (holding.isEmpty()) emptyList() else run.cards.filter { it.pos in holding }
    }

    private fun run(level: ServerLevel): TransferRules.Pace {
        val pos = node.blockPos.relative(side)
        val face = settings.face?.resolve(side) ?: side.opposite
        val target = if (moves(TransferType.ITEM)) PlatformServices.storage.getItemStorage(level, pos, face) else null
        val tank = if (moves(TransferType.FLUID)) PlatformServices.storage.getFluidStorage(level, pos, face) else null
        if (target == null) dropPass()
        if (target == null && tank == null) return TransferRules.Pace.SLOWER
        val snapshot = NetworkDiscovery.discoverNetwork(level, node.blockPos)
        val tick = PlatformServices.modState.tickCount
        val cap = TransferCard.maxItemsPerRun()

        // A Storage Card on the same block is no source or target, the card would only
        // move the block's items in circles.
        val excluded = sameInventory(level, pos)
        val items = target?.let(PlatformServices.storage::sharedInventory)
        val fluids = tank?.let(PlatformServices.storage::sharedInventory)
        val run = Run(
            level, tick, snapshot, target, tank, pos, face,
            cards(level, snapshot, excluded, items, fluids).map { Source(level, it, items, fluids) },
            if (settings.mode == TransferMode.EXTRACT) NetworkInventoryCache.existing(snapshot)
            else NetworkInventoryCache.getOrCreate(level, node.blockPos),
            // On another block it is only the same inventory as long as a tank isn't split or an ME network cut.
            itemCounterpart?.takeIf { it.at(excluded) || (items != null && NetworkStorageHelper.getStorage(level, it)?.let(PlatformServices.storage::sharedInventory) == items) },
            fluidCounterpart?.takeIf { it.at(excluded) || (fluids != null && NetworkStorageHelper.getFluidStorage(level, it)?.let(PlatformServices.storage::sharedInventory) == fluids) },
            cap,
        )
        val matchers = matchers ?: settings.entries.map { it.matcher(level.registryAccess()) }.also {
            matchers = it
            fluidMatchers = settings.entries.map { entry -> if (entry.isFluid) entry.fluidMatcher(level.registryAccess()) else null }
        }
        MoveSpill.onTopOf(level, node.blockPos) { NetworkRateLimits.forTransferCards(node.networkId).timedMove(tick, atomic = false) {
            val goesOn = pass.unfinished
            if (settings.mode == TransferMode.EXTRACT && extractFocus(run)) return@timedMove
            pass.begin(tick)
            val others = pass.othersDue(settings.interval)
            if (settings.mode == TransferMode.EXTRACT) {
                if (others) extractFluids(run)
                if (!run.isOver) extract(run, matchers)
            } else {
                val from = if (goesOn) 0 else nextEntry
                nextEntry = 0
                if (!goesOn) {
                    openEntry = 0
                    counted.clear()
                }
                for (i in from until settings.entries.size) {
                    if (i > from && MoveDeadline.expired()) {
                        nextEntry = i
                        break
                    }
                    val entry = settings.entries[i]
                    // When the time for searching is used up, the others can still have their turn.
                    val search = entry.isBroad && !pass.unfinished && i >= openEntry
                    val focused = focus?.takeIf { entry.isBroad && it.entry == i && others && isDue(it, tick) }
                    if (if (entry.isBroad) !search && focused == null else !others) continue
                    val fluids = fluidMatchers[i]
                    if (fluids != null) bringFluid(run, entry, fluids)
                    else bring(run, i, entry, matchers[i], search, focused)
                    if (search && pass.unfinished) openEntry = i
                }
            }
        } }
        val extracted = settings.mode == TransferMode.EXTRACT && (run.left < cap || run.fluidLeft < TransferCard.MAX_FLUID_PER_RUN)
        return if (extracted) TransferRules.Pace.FULL else run.pace
    }

    /** With the [face], a block can show other slots on each side. */
    private fun cursor(entry: Int, pos: BlockPos, face: Direction? = null) = cursors.getOrPut(Triple(entry, pos, face)) { ScanCursor() }

    /** Whether it is time to move [focus] again. One that had nothing to move for long is tried less often. */
    private fun isDue(focus: Focus, tick: Long): Boolean {
        val wait = minOf((focus.triedAt - focus.movedAt) / 2, ServerPolicy.current.refusedItemRetryTicks.toLong())
        if (tick - focus.triedAt < maxOf(wait, settings.interval.toLong())) return false
        if (focusStreak < MAX_FOCUS_STREAK) return true
        focusStreak = 0
        focus.triedAt = tick
        return false
    }

    private fun tried(run: Run, focus: Focus, moved: Long) {
        focus.triedAt = run.tick
        if (moved > 0L) focus.movedAt = run.tick
        focusStreak = if (run.isOver) focusStreak + 1 else 0
    }

    /** The search for something to move found [stack]. */
    private fun found(run: Run, entry: Int, stack: ItemStack) {
        val same = focus?.takeIf { it.entry == entry && it.matches(stack) }
            ?: return run { focus = Focus(entry, stack.copyWithCount(1), run.tick) }
        same.movedAt = run.tick
        same.slots = null
    }

    /** Extracts the [focus]. Returns whether that goes on next tick, before anything else. */
    private fun extractFocus(run: Run): Boolean {
        val focus = focus ?: return false
        val target = run.target ?: return false
        if (!focusPass.unfinished && !isDue(focus, run.tick)) return false
        val storage = PlatformServices.storage
        val source = if (storage.slotCount(target) < 0) target else {
            val slots = focus.slots ?: slotsWith(run, focus).also { focus.slots = it }
            storage.getSlottedStorage(run.level, run.pos, run.face)?.filteredBySlots(slots) ?: return false
        }
        focusPass.begin(run.tick)
        val refusals = focus.cursor.refusals ?: Refusals.forgetful(focusPass).also { focus.cursor.refusals = it }
        refusals.movingInto(cards, null)
        val moved = extract(run, source, focus.cursor, focus.matches) {}
        // Only a long search for a Storage Card with room goes on, what moved has its next turn at the interval.
        if (moved > 0L) focusPass.drop()
        // More of it may come in another slot.
        else if (!focusPass.unfinished) focus.slots = null
        tried(run, focus, moved)
        return focusPass.unfinished
    }

    private fun slotsWith(run: Run, focus: Focus): Set<Int> {
        val handler = run.level.getCapability(Capabilities.Item.BLOCK, run.pos, run.face) ?: return emptySet()
        return (0 until handler.size()).filterTo(LinkedHashSet()) { slot ->
            handler.getResource(slot).let { it.item === focus.item.item && focus.matches(it.toStack(1)) }
        }
    }

    private fun extract(run: Run, matchers: List<(ItemStack) -> Boolean>) {
        val target = run.target ?: return
        val wanted: (ItemStack) -> Boolean = { stack -> matchers.isEmpty() || matchers.any { it(stack) } }
        val cursor = cursor(-1, run.pos)
        val refusals = cursor.refusals
            ?: (if (settings.entries.isEmpty() || settings.entries.any { it.isBroad }) Refusals(pass) else Refusals.forgetful(pass)).also { cursor.refusals = it }
        refusals.movingInto(cards, null)
        extract(run, target, cursor, wanted) { found(run, -1, it) }
    }

    private fun extract(run: Run, from: ItemStorageHandle, cursor: ScanCursor, wanted: (ItemStack) -> Boolean, onMoved: (ItemStack) -> Unit): Long {
        val registries = run.level.registryAccess()
        val result = PlatformServices.storage.moveItemsRoundRobin(
            from, run.cards.size,
            { i ->
                val source = run.cards[i]
                val card = source.card
                val cap = card.capability as? StorageSideCapability
                RoundRobinTarget({ source.storage }, cap?.let { c -> { stack: ItemStack -> c.acceptsItem(stack, registries) } }, card)
            },
            wanted, run.left, cursor, nextCard, TransferCard.ROUND_ROBIN_WINDOW, inOrder = !settings.roundRobin,
        ) { to, stack, n ->
            note(run, stack, n, to.tag as CardSnapshot, intoNetwork = true)
            onMoved(stack)
        }
        if (settings.roundRobin) nextCard = result.nextIndex
        run.left -= result.moved
        return result.moved
    }

    /** A rule for many items brings the [focus] first when it is given, then the others if it is to [search] for them. */
    private fun bring(run: Run, index: Int, entry: TransferSettings.Entry, matches: (ItemStack) -> Boolean, search: Boolean, focus: Focus?) {
        val target = run.target ?: return
        val storage = PlatformServices.storage
        val stock = settings.mode == TransferMode.STOCK
        // Counting a big block takes long, so a search that goes on over many ticks doesn't each time.
        var known = counted[index]?.takeIf { run.tick - it.at < RECOUNT_TICKS }
        var inBlock = known?.held ?: if (stock) storage.countStacksByPredicate(target, matches) else 0L
        // A rule doesn't say which of its items to craft, so it only uses storage.
        val order = if (settings.craft != CraftMode.NEVER && entry.item != null) orders.getOrPut(entry.target!!) { Order() } else null
        order?.let { settle(run, it) }
        val always = order != null && settings.craft == CraftMode.ALWAYS
        var wanted = TransferRules.wanted(settings.mode, entry.amount, inBlock, run.left)
        if (always) wanted = minOf(wanted, order.made)
        val takes = if (always && order.made > 0) crafted(run, order, entry.item!!, matches) else matches
        var moved = 0L
        /** Returns whether to ask [source] again. */
        fun take(source: Source, cursor: ScanCursor, item: Item?, takes: (ItemStack) -> Boolean, onMoved: (ItemStack) -> Unit = {}): Boolean {
            // Someone else may have brought some since it was counted. One goes, then it is counted again.
            val most = if (known != null) 1L else wanted - moved
            val brought = storage.moveItems(source.storage ?: return false, target, { true }, most, cursor, takes, item) { stack, n ->
                note(run, stack, n, source.card, intoNetwork = false)
                onMoved(stack)
            }
            moved += brought
            if (brought <= 0L || known == null) return false
            known = null
            inBlock = storage.countStacksByPredicate(target, matches) - moved
            wanted = moved + TransferRules.wanted(settings.mode, entry.amount, inBlock + moved, run.left - moved)
            return true
        }
        val tries = focus?.takeIf { wanted > 0L }
        if (tries != null) {
            for (source in sources(run, tries.item.item)) {
                val cap = source.card.capability as? StorageSideCapability ?: continue
                val cursor = cursor(FOCUS, cap.adjacentPos, cap.defaultFace)
                while (moved < wanted && !MoveDeadline.expired() && take(source, cursor, tries.item.item, tries.matches)) Unit
                if (moved >= wanted || MoveDeadline.expired()) break
            }
        }
        val focused = moved
        val sources = if (wanted > moved && (search || !entry.isBroad)) sources(run, entry.item?.item()?.value()) else emptyList()
        var at = if (entry.isBroad) pass.place else 0
        while (at < sources.size && moved < wanted && !MoveDeadline.expired() && !(entry.isBroad && pass.mustStop())) {
            val source = sources[at++]
            val cap = source.card.capability as? StorageSideCapability ?: continue
            val cursor = cursor(index, cap.adjacentPos, cap.defaultFace)
            // A rule may match a great many items the block never takes.
            if (entry.isBroad) (cursor.refusals ?: Refusals(pass).also { cursor.refusals = it }).movingInto(run.block, run.face)
            if (take(source, cursor, entry.item?.item()?.value(), takes) { if (entry.isBroad) found(run, index, it) }) at--
            if (entry.isBroad) {
                if (pass.unfinished) break
                pass.place = at
            }
        }
        if (search && !pass.unfinished) pass.place = 0
        if (moved > 0L) counted.remove(index) else if (stock && entry.isBroad && known == null && storage.slotCount(target) !in 0..MAX_SLOTS_COUNTED) counted[index] = Counted(inBlock, run.tick)
        run.left -= moved
        if (tries != null) tried(run, tries, focused)
        // Everything else a rule for many items matches says nothing about how fast the block uses this one.
        val current = this.focus?.takeIf { it.entry == index }?.matches ?: matches
        run.brought(moved) { enough -> if (stock) inBlock + moved else held(run, current, enough) }
        if (always) order.made -= moved
        if (order != null) {
            val item = entry.item!!
            val supply = Supply(
                room = { max -> room(run, item.create(), max.toInt()) },
                stored = { all -> if (all) stored(run, item, matches, run.cards) else stored(run, item, matches) },
                made = { all -> if (all) stored(run, item, takes, run.cards) else stored(run, item, takes) },
            )
            order(run, order, entry.target!!, supply, (entry.amount - inBlock).coerceAtLeast(0L), moved)
        }
    }

    /** What [order] asks about the item or fluid it is for: how much of an amount the block would
     *  still take, how much of it storage has, and how much storage has of what is made for this
     *  card. With true they look in every storage, not only where it was last seen. */
    private class Supply(val room: (Long) -> Long, val stored: (Boolean) -> Long, val made: (Boolean) -> Long)

    private fun extractFluids(run: Run) {
        val tank = run.tank ?: return
        val storage = PlatformServices.storage
        // One fluid at a time, or one that no Storage Card takes could keep the others from moving.
        for (fluid in storage.findAllFluidInfo(tank) { id -> settings.entries.isEmpty() || fluidMatchers.any { it != null && it(id) } }) {
            if (!settings.roundRobin) {
                for (to in run.cards) {
                    if (run.fluidLeft <= 0L || MoveDeadline.expired()) return
                    if (!NetworkStorageHelper.acceptsFluid(to.card, fluid.fluidId)) continue
                    moveFluid(run, tank, to.tank ?: continue, fluid.fluidId, run.fluidLeft, to.card, intoNetwork = true)
                }
                continue
            }
            if (run.fluidLeft <= 0L || MoveDeadline.expired()) return
            val result = storage.moveFluidRoundRobin(
                tank, fluid.fluidId, run.cards.size,
                { i -> run.cards[i].let { to -> if (NetworkStorageHelper.acceptsFluid(to.card, fluid.fluidId)) to.tank else null } },
                run.fluidLeft, nextTank, TransferCard.ROUND_ROBIN_WINDOW,
            ) { i, amount -> noteFluid(run, fluid.fluidId, amount, run.cards[i].card, intoNetwork = true) }
            nextTank = result.nextIndex
            run.fluidLeft -= result.moved
        }
    }

    private fun bringFluid(run: Run, entry: TransferSettings.Entry, matches: (String) -> Boolean) {
        val tank = run.tank ?: return
        val storage = PlatformServices.storage
        val inBlock = if (settings.mode == TransferMode.STOCK) storage.countFluid(tank, matches) else 0L
        // As for items, only a rule for one fluid says what to craft.
        val target = entry.target.takeIf { settings.craft != CraftMode.NEVER }
        val order = target?.let { orders.getOrPut(it) { Order() } }
        order?.let { settle(run, it) }
        val always = order != null && settings.craft == CraftMode.ALWAYS
        var wanted = TransferRules.wanted(settings.mode, entry.amount, inBlock, run.fluidLeft)
        if (always) wanted = minOf(wanted, order.made)
        val moved = moveFluids(run, tank, matches, wanted)
        run.brought(moved) { if (settings.mode == TransferMode.STOCK) inBlock + moved else storage.countFluid(tank, matches) }
        if (always) order.made -= moved
        if (order == null) return
        val resource = target.resource!!
        val stored = { _: Boolean -> stored(run, resource) }
        val room = { max: Long -> resource.type.open(run.level, run.pos, run.face)?.simulateInsert(resource.id, max) ?: 0L }
        order(run, order, target, Supply(room, stored, stored), (entry.amount - inBlock).coerceAtLeast(0L), moved)
    }

    /** From storage into [tank]. Returns how much. */
    private fun moveFluids(run: Run, tank: FluidStorageHandle, matches: (String) -> Boolean, wanted: Long): Long {
        var moved = 0L
        for (source in run.cards) {
            if (moved >= wanted) break
            val from = source.tank ?: continue
            for (fluid in PlatformServices.storage.findAllFluidInfo(from, matches)) {
                if (moved >= wanted || MoveDeadline.expired()) return moved
                moved += moveFluid(run, from, tank, fluid.fluidId, wanted - moved, source.card, intoNetwork = false)
            }
        }
        return moved
    }

    private fun moveFluid(run: Run, from: FluidStorageHandle, to: FluidStorageHandle, id: String, max: Long, card: CardSnapshot, intoNetwork: Boolean): Long {
        val moved = PlatformServices.storage.moveFluid(from, to, { it == id }, max)
        if (moved <= 0L) return 0L
        MoveDeadline.progressed()
        run.fluidLeft -= moved
        noteFluid(run, id, moved, card, intoNetwork)
        return moved
    }

    /** What was made for this card, not an item of the same kind with a name or enchantments. A recipe
     *  may not know its item's data, or not get it right, so it is only trusted once storage had such an item. */
    private fun crafted(run: Run, order: Order, template: ItemStackTemplate, matches: (ItemStack) -> Boolean): (ItemStack) -> Boolean {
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
    private fun stored(run: Run, template: ItemStackTemplate, matches: (ItemStack) -> Boolean, from: List<Source> = sources(run, template.item().value())): Long =
        distinctInventories(run.level, from.mapNotNull { source -> source.storage?.let { source.card to it } }).sumOf { (_, storage) -> PlatformServices.storage.countStacksOfItems(storage, setOf(template.item().value()), matches) }

    /** How much of [resource] the cards of the run store, a tank behind several of them once. */
    private fun stored(run: Run, resource: Resource): Long {
        val counted = HashSet<Any>()
        return run.cards.mapNotNull { NetworkStorageHelper.open(run.level, it.card, resource.type) }
            .filter { tank -> tank.inventory?.let(counted::add) ?: true }.sumOf { it.amount(resource.id) }
    }

    /** Takes note of an order that ended. */
    private fun settle(run: Run, order: Order) {
        val job = order.job ?: return
        val gone = job.cpuIsGone(run.level)
        // A CPU that loaded anew finishes the craft but tells nobody, so it is done once the CPU no longer has it.
        val reloaded = !job.isComplete && !gone && job.isLost(run.level)
        if (!job.isComplete && !gone && (!reloaded || job.goesOn(run.level))) return
        order.job = null
        if (job.success || reloaded) {
            order.failures = 0
            // One nobody saw finish may have been cancelled, and what is in storage isn't this card's then.
            if (order.counts && (job.success || job.finishedLater)) order.made += job.makes
        } else fail(order, run.level.gameTime, if (gone) CraftProblems.CPU_REMOVED else job.problem)
    }

    /** Craft what is still missing, one order per item or fluid at a time. */
    private fun order(run: Run, order: Order, target: CraftTarget, supply: Supply, amount: Long, moved: Long) {
        val now = run.level.gameTime
        if (order.job != null || amount <= moved) return
        // After a reload only the CPU knows of an order.
        val plans = CraftOrder.plansByCpu(run.level, NetworkDiscovery.discoverNetwork(run.level, node.blockPos), node.blockPos)
        order.earlier?.let { (cpu, watch) ->
            if (!run.level.isLoaded(cpu) || plans.any { it.second === watch.plan }) return
            order.earlier = null
            if (watch.succeeded && settings.craft == CraftMode.ALWAYS) order.made += watch.makes
        }
        // Each is waited for by one card only, or two would take what one craft made.
        plans.firstOrNull { (_, plan) -> CraftOrder.isFor(plan, target) && !node.ordered(plan) }?.let { (cpu, plan) ->
            order.earlier = cpu to PlanWatch.on(plan)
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
                order.job = CraftOrder(run.level, target, result)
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
                if (result.reason == CraftingHelper.ALL_CPUS_BUSY) {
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
    private fun room(run: Run, item: ItemStack, max: Int): Long {
        val handler = run.level.getCapability(Capabilities.Item.BLOCK, run.pos, run.face) ?: return 0L
        return Transaction.openRoot().use { handler.insert(ItemResource.of(item), max, it) }.toLong()
    }

    /** How many items in the block match, counted up to [enough]. A block with a great many slots
     *  isn't looked through to the end, that would cost more than running less often saves. */
    private fun held(run: Run, matches: (ItemStack) -> Boolean, enough: Long): Long {
        val handler = run.level.getCapability(Capabilities.Item.BLOCK, run.pos, run.face) ?: return 0L
        var held = 0L
        for (slot in 0 until minOf(handler.size(), MAX_SLOTS_COUNTED)) {
            if (held >= enough) break
            val resource = handler.getResource(slot)
            if (!resource.isEmpty && matches(resource.toStack(1))) held += handler.getAmountAsLong(slot)
        }
        return held
    }

    /** Keeps the network's counts in step, as Nodeworks' Transfer Card does. */
    private fun note(run: Run, stack: ItemStack, count: Long, card: CardSnapshot, intoNetwork: Boolean) {
        val cache = run.cache ?: return
        val signed = if (intoNetwork) count else -count
        cache.onMoved(card, stack, signed)
        run.counterpart?.let { cache.onMoved(it, stack, -signed) }
    }

    /** [note] for a fluid. */
    private fun noteFluid(run: Run, id: String, amount: Long, card: CardSnapshot, intoNetwork: Boolean) {
        val cache = run.cache ?: return
        val signed = if (intoNetwork) amount else -amount
        cache.onFluidMoved(card, id, signed)
        run.fluidCounterpart?.let { cache.onFluidMoved(it, id, -signed) }
    }
}
