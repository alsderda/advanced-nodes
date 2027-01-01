package alsderda.advancednodes.card

import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.interfaces.InterfaceHandlers
import alsderda.advancednodes.interfaces.TransferLine
import alsderda.advancednodes.node.AddonCard
import alsderda.advancednodes.node.AdvancedNodeBlockEntity
import alsderda.advancednodes.node.CardRuntime
import alsderda.advancednodes.node.NodeCardEdit
import alsderda.advancednodes.node.sameInventory
import alsderda.advancednodes.registry.AnMenus
import alsderda.advancednodes.text
import damien.nodeworks.block.entity.ImportChestBlockEntity
import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.card.TransferCard
import damien.nodeworks.network.CardSnapshot
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.platform.FluidStorageHandle
import damien.nodeworks.platform.MoveDeadline
import damien.nodeworks.platform.MoveSpill
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.script.ExactSums
import damien.nodeworks.script.NetworkBudget
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkRateLimits
import damien.nodeworks.script.NetworkStorageHelper
import damien.nodeworks.script.NetworkTransfer
import damien.nodeworks.script.RuleText
import damien.nodeworks.script.cpu.CraftPlan
import damien.nodeworks.script.sumOfCounts
import java.util.function.Consumer
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentUtils
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput

/**
 * Moves items and fluids between the block an Advanced Node's side faces and the network, see
 * [TransferMode]. Insert and Stock can also have the network craft what storage lacks.
 */
class AdvancedTransferCard(properties: Properties) : AddonCard(properties) {
    override val cardType: String = "advanced_transfer"

    override fun createRuntime(node: AdvancedNodeBlockEntity, side: Direction, slot: Int): CardRuntime = TransferRuntime(node, side)

    override fun openInNode(player: ServerPlayer, session: NodeCardEdit.Session) =
        open(player, InteractionHand.MAIN_HAND, session.working, session.node()?.runtime(session.side, session.slot)?.problem(), inNode = true)

    override fun openInHand(player: ServerPlayer, hand: InteractionHand) = open(player, hand, player.getItemInHand(hand), null, inNode = false)

    override val settings get() = TransferSettings.COMPONENT

    private fun open(player: ServerPlayer, hand: InteractionHand, stack: ItemStack, problem: Problem?, inNode: Boolean) {
        val data = TransferCardOpenData(TransferSettings.of(stack), TransferCard.getChannelFilter(stack).toNbtInt(), problem, cardName(stack), inNode)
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
        if (s.runInterval != TransferSettings.DEFAULT_INTERVAL) line(text("transfer_card.item.interval", s.runInterval))
        (TransferCard.getChannelFilter(stack) as? ChannelFilter.Color)?.let { line(text("transfer_card.item.channel", Component.translatable("color.minecraft.${it.color.serializedName}"))) }
        s.face?.let { line(text("transfer_card.item.side", it.displayName)) }
        for (e in s.entries.take(4)) {
            val amount = if (s.mode != TransferMode.STOCK || e.options.except) "" else if (e.isFluid) "${e.amount} mB " else "${e.amount} × "
            tooltip.accept(Component.literal("    $amount").append(if (e.options.except) text("transfer_card.item.except", e.name()) else e.name()).also { line ->
                val notes = RuleText.notes(e.options.prefix() + e.rule)
                if (notes.isNotEmpty()) line.append(notes.joinToString(prefix = " (", postfix = ")"))
            }.withStyle(ChatFormatting.DARK_GRAY))
        }
        if (s.entries.size > 4) tooltip.accept(Component.literal("    ...").withStyle(ChatFormatting.DARK_GRAY))
    }
}

/** One Advanced Transfer Card at work. */
private class TransferRuntime(private val node: AdvancedNodeBlockEntity, private val side: Direction) : CardRuntime {
    private val limits get() = AnServerConfig.advancedTransferCard
    private val crafting = TransferCrafting(node)
    private val transfers = TransferItems(crafting)
    private var settings = TransferSettings()
    private var channel: ChannelFilter = ChannelFilter.All
    private var name = ""
    private var countdown = 0
    /** How often the wait is doubled, up to four times the interval, see [TransferRules.Pace]. */
    private var idle = 0
    /** What each entry moves, read from the rules once. See [rules] and for extract [extracted]. */
    private var matchers: List<(ItemStack) -> Boolean>? = null
    /** The same for fluids. */
    private var fluidMatchers: List<(String) -> Boolean> = emptyList()
    /** Round robin starts the next fluid transfer at this Storage Card. */
    private var nextTank = 0
    private var itemRules = emptyList<SupplyRule<ItemStack>>()
    private var fluidRules = emptyList<SupplyRule<String>>()
    private var sharedReserves = false
    private var passPace = TransferRules.Pace.SLOWER
    /** When fluids and direct transfers last ran during a long search. */
    private var othersAt: Long? = null
    private var allowance = 0L
    /** The line the next run starts at, past the first if the last run ran out of time. */
    private var nextEntry = 0

    override fun configure(stack: ItemStack) {
        settings = TransferSettings.of(stack)
        channel = TransferCard.getChannelFilter(stack)
        name = cardName(stack)
        countdown = 0
        othersAt = null
        idle = 0
        cardsOf = null
        matchers = null
        nextEntry = 0
        passPace = TransferRules.Pace.SLOWER
        transfers.configure(settings)
        crafting.configure(settings, channel)
    }

    override fun suspend() {
        transfers.dropPass()
        countdown = 0
        othersAt = null
        idle = 0
    }

    override fun save(output: ValueOutput) = crafting.save(output)
    override fun load(input: ValueInput) = crafting.load(input)
    override fun ordered(plan: CraftPlan) = crafting.ordered(plan)
    override fun delivered(plan: CraftPlan, stack: ItemStack, count: Int) = crafting.delivered(plan, stack, count)
    override fun problem() = crafting.problem()

    override fun tick(level: ServerLevel) {
        if (countdown-- > 0) return
        if (!ImportChestBlockEntity.shouldRunForRedstone(settings.redstone, level.hasNeighborSignal(node.blockPos))) {
            // Runs right away once the signal changes.
            suspend()
            return
        }
        val connected = node.networkId != null && !NetworkDiscovery.isCutOff(level, node.blockPos)
        if (!connected) transfers.dropPass()
        // One the network has no time for tries again next tick.
        if (connected && !NetworkRateLimits.forTransferCards(node.networkId).mayRun(this, PlatformServices.modState.tickCount)) return
        val pace = if (connected) run(level) else TransferRules.Pace.SLOWER
        passPace = maxOf(passPace, pace)
        // Goes on next tick.
        if (transfers.unfinished && allowance > 0L) return
        val wholePace = passPace
        passPace = TransferRules.Pace.SLOWER
        // One that waits for ingredients tries again soon, however little there is to move.
        val retries = crafting.retrying(level.gameTime)
        idle = if (retries) 0 else wholePace.next(idle)
        val wait = (settings.runInterval shl idle).coerceAtMost(TransferSettings.MAX_INTERVAL)
        countdown = if (connected) transfers.waitTicks(PlatformServices.modState.tickCount, wait, othersAt) - 1 else wait - 1
    }

    /** Whether [type] is on and there is anything to do for it. Without rules extract takes everything. */
    private fun moves(type: TransferType) = type in settings.types &&
        (settings.wanted.any { it.type == type } || (settings.wanted.isEmpty() && settings.mode == TransferMode.EXTRACT))

    private fun <T> rules(about: List<(T) -> Boolean>): List<SupplyRule<T>> {
        val entries = settings.entries
        val excepts = about.filterIndexed { i, _ -> entries[i].options.except }
        val keeping = entries.indices.filter { entries[it].options.keep > 0 && !entries[it].options.except }
        val allowed = about.mapIndexed { i, matches ->
            if (entries[i].options.except) { _: T -> false }
            else if (excepts.isEmpty()) matches
            else { value: T -> matches(value) && excepts.none { it(value) } }
        }
        // Each reserve owns a disjoint set. A tag keeps one amount across all its variants.
        val direct = allowed.mapIndexed { i, matches ->
            val before = keeping.takeWhile { it != i }.map(about::get)
            if (before.isEmpty()) matches else { value: T -> matches(value) && before.none { it(value) } }
        }
        val pools = keeping.associateWith { Reserve(entries[it], direct[it]) }
        return entries.mapIndexed { i, entry ->
            val craft = settings.craft != CraftMode.NEVER && settings.mode != TransferMode.EXTRACT && entry.target != null
            val shared = if (craft && settings.craft == CraftMode.MISSING) {
                keeping.takeWhile { it != i }.map(pools::getValue).filter {
                    it.entry.type == entry.type && (entry.single == null || it.entry.single == null || entry.single.item() == it.entry.single.item())
                }
            } else emptyList()
            SupplyRule(if (craft) allowed[i] else direct[i], direct[i], shared)
        }
    }

    /** What extract takes, empty for everything. */
    private fun <T> extracted(combined: List<(T) -> Boolean>, about: List<(T) -> Boolean>): List<(T) -> Boolean> = when {
        settings.wanted.isNotEmpty() || about.isEmpty() -> combined
        else -> listOf { it -> about.none { except -> except(it) } }
    }

    /** The Storage Cards of [cardsOf] this card may use, but for those at [cardsExclude]. */
    private var cards: List<CardSnapshot> = emptyList()
    private var cardsOf: NetworkSnapshot? = null
    private var cardsExclude: Set<BlockPos> = emptySet()
    private var cardsItems: Any? = null
    private var cardsFluids: Any? = null

    /** A Storage Card on the block the card faces, or on another block of the same inventory. */
    private var itemCounterpart: CardSnapshot? = null
    private var fluidCounterpart: CardSnapshot? = null

    private fun CardSnapshot.at(places: Set<BlockPos>) = (capability as? StorageSideCapability)?.adjacentPos in places

    private fun cards(level: ServerLevel, snapshot: NetworkSnapshot, exclude: Set<BlockPos>, items: Any?, fluids: Any?): List<CardSnapshot> {
        if (cardsOf !== snapshot || cardsExclude != exclude || cardsItems != items || cardsFluids != fluids) {
            cardsItems = items
            cardsFluids = fluids
            val same = snapshot.storageCards.firstOrNull { it.at(exclude) }
            val shared = PlatformServices.storage
            itemCounterpart = same ?: items?.let { own -> snapshot.storageCards.firstOrNull { NetworkStorageHelper.getStorage(level, it)?.let(shared::sharedInventory) == own } }
            fluidCounterpart = same ?: fluids?.let { own -> snapshot.storageCards.firstOrNull { NetworkStorageHelper.getFluidStorage(level, it)?.let(shared::sharedInventory) == own } }
            cards = NetworkTransfer.destinationCards(snapshot, channel, exclude)
            cardsOf = snapshot
            cardsExclude = exclude
            // Those of Storage Cards that are gone. Extract also has one for its own block, which is excluded.
            val used = cards.mapNotNullTo(HashSet(exclude)) { (it.capability as? StorageSideCapability)?.adjacentPos }
            transfers.retainSources(used)
        }
        return cards
    }

    private fun run(level: ServerLevel): TransferRules.Pace {
        val pos = node.blockPos.relative(side)
        val face = settings.face?.resolve(side) ?: side.opposite
        val target = if (moves(TransferType.ITEM)) PlatformServices.storage.getItemStorage(level, pos, face) else null
        val tank = if (moves(TransferType.FLUID)) PlatformServices.storage.getFluidStorage(level, pos, face) else null
        if (target == null) transfers.dropPass()
        if (target == null && tank == null) return TransferRules.Pace.SLOWER
        val network = NetworkDiscovery.discoverNetwork(level, node.blockPos)
        val snapshot = if (settings.mode == TransferMode.EXTRACT) InterfaceHandlers.extractingInto(level, network, channel) else network
        val tick = PlatformServices.modState.tickCount
        val others = othersAt?.let { tick - it >= settings.runInterval } ?: true
        if (others) {
            othersAt = tick
            allowance = limits.itemsPerRun.takeIf { it > 0 }?.toLong() ?: NetworkBudget.presetRunCap()
        }
        val cap = allowance
        val fluidCap = limits.fluidPerRun.toLong()

        // A Storage Card on the same block is no source or target, the card would only
        // move the block's items in circles.
        val excluded = sameInventory(level, pos)
        val items = target?.let(PlatformServices.storage::sharedInventory)
        val fluids = tank?.let(PlatformServices.storage::sharedInventory)
        val run = TransferRun(
            level, tick, snapshot, target, tank, pos, face,
            cards(level, snapshot, excluded, items, fluids).map { TransferSource(level, it, items, fluids) },
            if (settings.mode == TransferMode.EXTRACT) NetworkInventoryCache.existing(snapshot)
            else NetworkInventoryCache.getOrCreate(level, node.blockPos),
            // On another block it is only the same inventory as long as a tank isn't split or an ME network cut.
            itemCounterpart?.takeIf { it.at(excluded) || (items != null && NetworkStorageHelper.getStorage(level, it)?.let(PlatformServices.storage::sharedInventory) == items) },
            fluidCounterpart?.takeIf { it.at(excluded) || (fluids != null && NetworkStorageHelper.getFluidStorage(level, it)?.let(PlatformServices.storage::sharedInventory) == fluids) },
            cap, fluidCap,
        )
        val matchers = matchers ?: run {
            val registries = level.registryAccess()
            val items = settings.entries.map { it.matcher(registries) }
            val fluidsOf = settings.entries.map { it.fluidMatcher(registries) }
            val extracts = settings.mode == TransferMode.EXTRACT
            fluidRules = rules(fluidsOf)
            itemRules = rules(items)
            sharedReserves = itemRules.indices.any { !settings.entries[it].isFluid && itemRules[it].reserves.isNotEmpty() }
            fluidMatchers = fluidRules.map { it.matches }.let { if (extracts) extracted(it, fluidsOf) else it }
            itemRules.map { it.matches }.let { if (extracts) extracted(it, items) else it }.also { matchers = it }
        }
        run.sharedReserves = sharedReserves
        MoveSpill.onTopOf(level, node.blockPos) { NetworkRateLimits.forTransferCards(node.networkId).timedMove(tick, atomic = false) {
            if (settings.mode == TransferMode.EXTRACT) {
                TransferLine.during(name) {
                    if (others) extractFluids(run)
                    transfers.extract(run, matchers, cards)
                }
            } else {
                bringEntries(run, others)
            }
        } }
        allowance = run.left
        val extracted = settings.mode == TransferMode.EXTRACT && (run.left < cap || run.fluidLeft < fluidCap)
        return if (extracted) TransferRules.Pace.FULL else run.pace
    }

    private fun bringEntries(run: TransferRun, others: Boolean) {
        // Ticks between intervals only resume searches. They must not spend the turn
        // reserved for a direct item or fluid rule that ran out of time.
        val from = if (others) nextEntry else 0
        if (others) nextEntry = 0
        transfers.beginEntries()
        for (i in from until settings.entries.size) {
            if (i > from && MoveDeadline.expired()) {
                if (others) nextEntry = i
                break
            }
            val entry = settings.entries[i]
            if (entry.options.except) continue
            // When the time for searching is used up, the others can still have their turn.
            if (!transfers.due(i, run.tick, others)) continue
            if (entry.isFluid) bringFluid(run, entry, fluidRules[i])
            else transfers.bring(run, i, itemRules[i])
        }
    }

    private fun extractFluids(run: TransferRun) {
        val tank = run.tank ?: return
        val storage = PlatformServices.storage
        // One fluid at a time, or one that no Storage Card takes could keep the others from moving.
        for (fluid in storage.findAllFluidInfo(tank) { id -> fluidMatchers.isEmpty() || fluidMatchers.any { it(id) } }) {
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
            ) { i, amount -> run.noteFluid(fluid.fluidId, amount, run.cards[i].card, intoNetwork = true) }
            nextTank = result.nextIndex
            run.fluidLeft -= result.moved
        }
    }

    private fun bringFluid(run: TransferRun, entry: TransferSettings.Entry, rule: SupplyRule<String>) {
        val matches = rule.matches
        val tank = run.tank ?: return
        val storage = PlatformServices.storage
        val inBlock = if (settings.mode == TransferMode.STOCK) storage.countFluid(tank, matches) else 0L
        // As for items, only a rule for one fluid says what to craft.
        val target = entry.target
        val misfit = target != null && crafting.isMisfit(run, entry) { matches(target.resource!!.id) }
        val order = if (misfit) null else crafting.pending(run, target)
        val always = order != null && settings.craft == CraftMode.ALWAYS
        var wanted = TransferRules.wanted(settings.mode, entry.amount, inBlock, run.fluidLeft)
        if (always) wanted = minOf(wanted, order.made)
        else if (misfit && settings.craft == CraftMode.ALWAYS) wanted = 0L
        fun shared(pool: Reserve<String>): Long {
            val held = run.storedFluid { matches(it) && pool.matches(it) }
            return if (held == 0L) 0L else minOf(held, run.toSpare(pool.entry, pool.matches))
        }
        fun available() = ExactSums.addCounts(run.toSpare(entry, rule.direct), rule.reserves.sumOfCounts(::shared))
        val direct = if (!always && wanted > 0L && entry.options.keep > 0) minOf(wanted, run.toSpare(entry, rule.direct)) else wanted
        val takes: (String) -> Boolean = if (always) { id -> id == target!!.resource!!.id && matches(id) } else rule.direct
        var moved = moveFluids(run, tank, takes, direct)
        for (pool in rule.reserves) {
            if (moved >= wanted || MoveDeadline.expired()) break
            moved += moveFluids(run, tank, { matches(it) && pool.matches(it) }, minOf(wanted - moved, shared(pool)))
        }
        run.brought(moved) { if (settings.mode == TransferMode.STOCK) inBlock + moved else storage.countFluid(tank, matches) }
        if (always) order.collected(moved)
        if (order != null) crafting.requestFluid(run, order, entry, inBlock, moved, matches, ::available)
    }

    /** From storage into [tank]. Returns how much. */
    private fun moveFluids(run: TransferRun, tank: FluidStorageHandle, matches: (String) -> Boolean, wanted: Long): Long {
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

    private fun moveFluid(run: TransferRun, from: FluidStorageHandle, to: FluidStorageHandle, id: String, max: Long, card: CardSnapshot, intoNetwork: Boolean): Long {
        val moved = PlatformServices.storage.moveFluid(from, to, { it == id }, max)
        if (moved <= 0L) return 0L
        MoveDeadline.progressed()
        run.fluidLeft -= moved
        run.noteFluid(id, moved, card, intoNetwork)
        return moved
    }
}
