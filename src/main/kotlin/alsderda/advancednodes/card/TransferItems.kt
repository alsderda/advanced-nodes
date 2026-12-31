package alsderda.advancednodes.card

import alsderda.advancednodes.mixin.OfferPassAccessor
import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.card.TransferCard
import damien.nodeworks.network.CardSnapshot
import damien.nodeworks.platform.ItemStorageHandle
import damien.nodeworks.platform.MoveDeadline
import damien.nodeworks.platform.OfferPass
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.platform.Refusals
import damien.nodeworks.platform.RoundRobinSpread
import damien.nodeworks.platform.RoundRobinTarget
import damien.nodeworks.platform.ScanCursor
import damien.nodeworks.script.ExactSums
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.capabilities.Capabilities

internal class TransferItems(private val crafting: TransferCrafting) {
    private companion object {
        const val MAX_SLOTS_COUNTED = 256
        const val RECOUNT_TICKS = 20L
    }

    private class Focus(val item: ItemStack, var triedAt: Long) {
        /** Extract: the slots of the block it was last seen in. */
        var slots: Set<Int>? = null
        /** Extract: where in them the next move starts. */
        val cursor = ScanCursor()
        /** Extract: the Storage Card to ask next, and how many were asked since one took it. */
        var card = 0
        var asked = 0
        val matches: (ItemStack) -> Boolean = { ItemStack.isSameItemSameComponents(it, item) }
    }

    private class Search {
        private var movingNanos = 0L
        val pass = OfferPass(clock = { System.nanoTime() - movingNanos })

        // OfferPass already discounts moves inside its search. Direct moves happen outside it.
        inline fun direct(move: () -> Unit) {
            val start = System.nanoTime()
            move()
            movingNanos += System.nanoTime() - start
        }

        fun resuming(index: Int) = pass.unfinished && openEntry == index

        /** The line of the first rule it isn't through with yet. */
        private var openEntry = 0
        private var begunAt = -1L

        // Storage loops check the pass between candidates. Stop there, after the whole
        // transfer (including any round-robin shares) has been accounted for.
        fun found() {
            (pass as OfferPassAccessor).advancedNodesSetUnfinished(true)
        }

        /** Whether the rule on line [entry] can still be searched for in this tick. */
        fun isOpen(entry: Int, tick: Long): Boolean = when {
            begunAt == tick -> !pass.unfinished && entry >= openEntry
            pass.unfinished -> entry == openEntry
            else -> true
        }

        /** Only call this right before searching, what was left open is over otherwise. */
        fun begin(tick: Long) {
            if (begunAt == tick) return
            begunAt = tick
            if (!pass.unfinished) openEntry = 0
            pass.begin(tick)
        }

        fun searched(entry: Int) {
            if (pass.unfinished) openEntry = entry
        }
    }

    private var settings = TransferSettings()
    private val cursors = HashMap<Triple<Int, BlockPos, Direction?>, ScanCursor>()
    /** Round robin: the Storage Card the next run starts at. */
    private var nextCard = 0
    /** A slow refusal can use the entire move budget before the next storage is reached. */
    private val nextSource = HashMap<Int, Int>()
    private var search = Search()
    private var extracting: Focus? = null
    private val byRule = HashMap<Int, Focus>()
    /** Extract: the time per tick for asking the Storage Cards about [extracting]. */
    private var focusPass = OfferPass()
    private var slots = TransferSlots()
    /** Stock: what the block held of a rule when it was last counted in this pass. */
    private val counted = HashMap<Int, Counted>()
    private class Counted(val held: Long, val at: Long)

    val unfinished: Boolean get() = search.pass.unfinished || focusPass.unfinished

    fun configure(settings: TransferSettings) {
        this.settings = settings
        cursors.clear()
        nextSource.clear()
        search = Search()
        extracting = null
        byRule.clear()
        counted.clear()
        focusPass = OfferPass()
        slots = TransferSlots()
    }

    fun dropPass() {
        search.pass.drop()
        focusPass.drop()
    }

    fun retainSources(used: Set<BlockPos>) {
        cursors.keys.removeIf { (_, pos, _) -> pos !in used }
    }

    fun beginEntries() {
        if (!search.pass.unfinished) counted.clear()
    }

    fun due(index: Int, tick: Long, direct: Boolean): Boolean {
        if (!settings.entries[index].isBroad) return direct
        if (search.resuming(index)) return true
        val focus = byRule[index] ?: return search.isOpen(index, tick)
        return tick - focus.triedAt >= settings.runInterval
    }

    /** A search for one rule may finish between two runs of another. */
    fun waitTicks(now: Long, wait: Int, othersAt: Long?): Int {
        fun remaining(at: Long): Int {
            val elapsed = now - at
            return if (elapsed in 1 until settings.runInterval.toLong()) settings.runInterval - elapsed.toInt() else wait
        }
        var delay = othersAt?.let(::remaining) ?: wait
        extracting?.let { delay = minOf(delay, remaining(it.triedAt)) }
        for (focus in byRule.values) delay = minOf(delay, remaining(focus.triedAt))
        return delay
    }

    fun bring(run: TransferRun, index: Int, rule: SupplyRule<ItemStack>) {
        ItemTransfer(run, run.target ?: return, index, settings.entries[index], rule).move()
    }

    fun extract(run: TransferRun, matchers: List<(ItemStack) -> Boolean>, cards: List<CardSnapshot>) {
        val focus = extracting
        if (focus != null && !run.isOver && (focusPass.unfinished || run.tick - focus.triedAt >= settings.runInterval)) {
            val before = run.left
            search.direct { extractFocus(run, focus) }
            if (run.left < before) focus.triedAt = run.tick
            else if (!focusPass.unfinished) extracting = null
        } else if (focus != null && !search.pass.unfinished) return
        while (!run.isOver && !focusPass.unfinished) {
            val found = findExtractItem(run, matchers, cards) ?: break
            extracting = found
            if (!run.isOver) search.direct { extractFocus(run, found) }
        }
    }

    /** With the [face], a block can show other slots on each side. */
    private fun cursor(entry: Int, pos: BlockPos, face: Direction? = null) = cursors.getOrPut(Triple(entry, pos, face)) { ScanCursor() }

    /** Extracts the [focus]. Goes on next tick while [focusPass] is unfinished. */
    private fun extractFocus(run: TransferRun, focus: Focus) {
        val storage = PlatformServices.storage
        val before = run.left
        val item = focus.item.item
        val registries = run.level.registryAccess()
        val count = run.cards.size
        val span = if (settings.roundRobin) minOf(TransferCard.ROUND_ROBIN_WINDOW, count) else 1
        if (!focusPass.unfinished) {
            focus.asked = 0
            if (!settings.roundRobin) focus.card = 0
        }
        focusPass.begin(run.tick)
        val source = focusSource(run, focus)
        var there = source?.let { storage.countStacksOfItems(it, setOf(item), focus.matches) } ?: 0L
        val room = LongArray(span)
        val shares = LongArray(span)
        while (source != null && there > 0L && focus.asked < count && !run.isOver) {
            val stack = focus.item.copyWithCount(minOf(there, run.left, focus.item.maxStackSize.toLong()).toInt())
            fun target(k: Int) = run.cards[(focus.card + k) % count]
            for (k in 0 until span) {
                val accepts = (target(k).card.capability as? StorageSideCapability)?.acceptsItem(stack, registries) != false
                room[k] = if (accepts) target(k).storage?.let { storage.simulateInsertStack(it, stack) } ?: 0L else 0L
            }
            shares.fill(0L)
            val last = RoundRobinSpread.plan(stack.count.toLong(), room, shares)
            // Without round robin a card gets all it has room for.
            if (last >= 0 && !settings.roundRobin) shares[0] = minOf(there, run.left)
            var now = 0L
            for (k in 0 until span) {
                if (shares[k] <= 0L) continue
                val to = target(k)
                now += storage.moveItems(source, to.storage ?: continue, { true }, shares[k], focus.cursor, focus.matches, item) { what, n ->
                    run.note(what, n, to.card, intoNetwork = true)
                }
            }
            there -= now
            run.left -= now
            if (now > 0L) {
                if (settings.roundRobin) {
                    focus.asked = 0
                    focus.card = (focus.card + last + 1) % count
                    nextCard = focus.card
                }
                continue
            }
            focus.asked += span
            focus.card = (focus.card + span) % count
            if (focus.asked < count && focusPass.mustStop()) break
        }
        // A slow but productive destination waits for the interval. Only an unsuccessful
        // walk needs to resume at the next destination when time runs out.
        if (run.isOver && (focus.triedAt == run.tick || run.left < before)) {
            focusPass.drop()
        } else if (there > 0L && focus.asked < count && run.left > 0L && MoveDeadline.expired()) {
            (focusPass as OfferPassAccessor).advancedNodesSetUnfinished(true)
        }
    }

    /** The block, or only its slots with the [focus]. Null when it has none. */
    private fun focusSource(run: TransferRun, focus: Focus): ItemStorageHandle? {
        val target = run.target ?: return null
        val storage = PlatformServices.storage
        if (storage.slotCount(target) < 0) return target
        val block = storage.getSlottedStorage(run.level, run.pos, run.face) ?: return target
        focus.slots?.let { slots ->
            val known = block.filteredBySlots(slots)
            if (storage.countStacksOfItems(known, setOf(focus.item.item), focus.matches) > 0L) return known
        }
        val matches = slots.find(run, focus.item, focusPass)
        focus.slots = matches
        return if (matches.isEmpty()) null else block.filteredBySlots(matches)
    }

    private fun findExtractItem(run: TransferRun, matchers: List<(ItemStack) -> Boolean>, cards: List<CardSnapshot>): Focus? {
        val target = run.target ?: return null
        var found: Focus? = null
        search.begin(run.tick)
        val registries = run.level.registryAccess()
        // A continuation can see the same slot refilled before the next interval.
        val previous = extracting?.takeIf { it.triedAt != run.tick }
        val wanted = { stack: ItemStack ->
            previous?.matches(stack) != true && (matchers.isEmpty() || matchers.any { it(stack) })
        }
        val cursor = cursor(-1, run.pos)
        val refusals = cursor.refusals ?: run {
            val broad = settings.wanted.isEmpty() || settings.entries.any { it.isBroad }
            if (broad) Refusals(search.pass) else Refusals.forgetful(search.pass)
        }.also { cursor.refusals = it }
        refusals.movingInto(cards, null)
        val result = PlatformServices.storage.moveItemsRoundRobin(
            target, run.cards.size,
            { i ->
                val source = run.cards[i]
                val card = source.card
                val cap = card.capability as? StorageSideCapability
                RoundRobinTarget({ source.storage }, cap?.let { c -> { stack: ItemStack -> c.acceptsItem(stack, registries) } }, card)
            },
            wanted, run.left, cursor, nextCard, TransferCard.ROUND_ROBIN_WINDOW, inOrder = !settings.roundRobin,
        ) { to, stack, n ->
            run.note(stack, n, to.tag as CardSnapshot, intoNetwork = true)
            if (found == null) {
                found = Focus(stack.copyWithCount(1), run.tick)
                search.found()
            }
        }
        if (settings.roundRobin) nextCard = result.nextIndex
        run.left -= result.moved
        return found?.also {
            it.card = nextCard
            if (PlatformServices.storage.slotCount(target) > MAX_SLOTS_COUNTED) it.slots = setOf(cursor.slot)
            search.pass.drop()
        }
    }

    /** One Insert or Stock rule in one run. All its sources share the same allowance. */
    private inner class ItemTransfer(
        val run: TransferRun,
        val target: ItemStorageHandle,
        val index: Int,
        val entry: TransferSettings.Entry,
        val rule: SupplyRule<ItemStack>,
    ) {
        private val matches = rule.matches
        private val storage = PlatformServices.storage
        private val stock = settings.mode == TransferMode.STOCK
        private var known = counted[index]?.takeIf { run.tick - it.at < RECOUNT_TICKS }
        private var inBlock = known?.held ?: if (stock) storage.countStacksByPredicate(target, matches) else 0L
        private var wanted = TransferRules.wanted(settings.mode, entry.amount, inBlock, run.left)
        private var moved = 0L
        /** What the rule keeps in storage isn't for this run. Counted before anything moves. */
        private val spare: Long by lazy(LazyThreadSafetyMode.NONE) { run.itemsToSpare(entry, rule.direct) }

        private fun leaveWhatItKeeps() {
            if (wanted > 0L && entry.options.keep > 0) wanted = minOf(wanted, spare)
        }

        fun move() {
            val template = entry.single
            val misfit = template != null && crafting.isMisfit(run, entry) { data -> matches(template.create().also { it.applyComponents(data) }) }
            val order = if (template != null && !misfit) crafting.pending(run, entry.target) else null
            val always = order != null && settings.craft == CraftMode.ALWAYS
            // What was crafted for the card came on top of what was there.
            val limit = wanted
            if (always) wanted = minOf(wanted, order.made)
            else if (misfit && settings.craft == CraftMode.ALWAYS) wanted = 0L
            else leaveWhatItKeeps()
            val made = if (always) order.crafted(template!!) else matches
            val takes: (ItemStack) -> Boolean = if (always) { stack -> made(stack) && matches(stack) } else rule.direct

            if (entry.isBroad) bringMatching()
            else if (wanted > 0L) bringItem(template?.item()?.value(), takes)
            if (template != null && moved < limit && !always) {
                for (pool in rule.reserves) {
                    if (moved >= limit || MoveDeadline.expired()) break
                    val shared = { stack: ItemStack -> matches(stack) && pool.matches(stack) }
                    val available = crafting.shared(run, template, pool, shared, false)
                    if (available == 0L) continue
                    wanted = moved + minOf(limit - moved, available)
                    bringItem(template.item().value(), shared)
                }
            }
            finish()

            if (always) order.collected(moved)
            if (order != null) crafting.requestItem(run, order, entry, inBlock, moved, rule, made)
        }

        private fun finish() {
            updateCount()
            run.left -= moved
            // Other items matching the rule say nothing about how fast the block uses this one.
            val current = byRule[index]?.matches ?: matches
            run.brought(moved) { enough -> if (stock) inBlock + moved else held(run, current, enough) }
        }

        private fun updateCount() {
            if (moved > 0L) {
                counted.remove(index)
                return
            }
            // Avoid recounting a large inventory on every tick of an unfinished search.
            if (!stock || !entry.isBroad || known != null) return
            if (storage.slotCount(target) !in 0..MAX_SLOTS_COUNTED) counted[index] = Counted(inBlock, run.tick)
        }

        private fun bringMatching() {
            val focus = byRule[index]
            if (focus != null && run.tick - focus.triedAt >= settings.runInterval) {
                focus.triedAt = run.tick
                if (wanted > 0L) search.direct { bringItem(focus) }
                if (wanted > 0L && moved == 0L && !MoveDeadline.expired()) byRule.remove(index)
            }
            // A direct move can fail while a different rule owns the unfinished search.
            if (run.isOver || !search.isOpen(index, run.tick)) return
            findItems()
        }

        private fun findItems() {
            search.begin(run.tick)
            val pass = search.pass
            while (pass.place < run.cards.size && moved < wanted && !MoveDeadline.expired() && !pass.mustStop()) {
                val source = run.cards[pass.place]
                val cap = source.card.capability as? StorageSideCapability
                if (cap != null) {
                    val cursor = cursor(index, cap.adjacentPos, cap.defaultFace)
                    (cursor.refusals ?: Refusals(pass).also { cursor.refusals = it }).movingInto(run.block, run.face)
                    val before = moved
                    val previous = byRule[index]?.takeIf { it.triedAt != run.tick }
                    take(source, cursor, null, { !pass.unfinished && previous?.matches(it) != true && matches(it) }) {
                        byRule[index] = Focus(it.copyWithCount(1), run.tick)
                        search.found()
                    }
                    if (moved > before) {
                        pass.drop()
                        if (moved < wanted && !MoveDeadline.expired()) search.direct { bringItem(byRule.getValue(index)) }
                        continue
                    }
                    if (pass.unfinished) break
                }
                pass.place++
            }
            if (!pass.unfinished) pass.place = 0
            search.searched(index)
        }

        private fun bringItem(focus: Focus) = bringItem(focus.item.item, focus.matches, focus.item)

        private fun bringItem(item: Item?, takes: (ItemStack) -> Boolean, remembered: ItemStack? = null) {
            // Keep the search cursor and its refusals out of direct moves.
            val place = if (remembered == null) index else -2 - index
            val sources = run.sources(item)
            val start = nextSource.remove(place)?.takeIf { it in sources.indices } ?: 0
            for (at in start until sources.size) {
                if (moved >= wanted) break
                if (MoveDeadline.expired()) {
                    if (moved == 0L) nextSource[place] = at
                    break
                }
                val source = sources[at]
                val cap = source.card.capability as? StorageSideCapability ?: continue
                if (remembered != null && storage.simulateInsertStack(target, remembered) <= 0L) break
                val cursor = cursor(place, cap.adjacentPos, cap.defaultFace)
                while (moved < wanted && !MoveDeadline.expired() && take(source, cursor, item, takes)) Unit
            }
        }

        /** Returns whether to ask [source] again after a fresh stock count. */
        private fun take(
            source: TransferSource,
            cursor: ScanCursor,
            item: Item?,
            takes: (ItemStack) -> Boolean,
            onMoved: (ItemStack) -> Unit = {},
        ): Boolean {
            // A cached count only lets us keep searching. Recheck on the first match, before
            // moving even one item, since another card may have filled the last gap.
            val cached = known != null
            val most = if (cached) 1L else wanted - moved
            val accept: (ItemStack) -> Boolean = if (!cached) takes else { stack ->
                takes(stack) && stillWanted()
            }
            val brought = storage.moveItems(source.storage ?: return false, target, { true }, most, cursor, accept, item) { stack, n ->
                run.note(stack, n, source.card, intoNetwork = false)
                onMoved(stack)
            }
            moved += brought
            return cached && brought > 0L
        }

        private fun stillWanted(): Boolean {
            if (known != null) {
                known = null
                inBlock = storage.countStacksByPredicate(target, matches)
                wanted = TransferRules.wanted(settings.mode, entry.amount, inBlock, run.left)
                leaveWhatItKeeps()
            }
            return wanted > 0L
        }
    }

    /** How many items in the block match, counted up to [enough]. A block with a great many slots
     *  isn't looked through to the end, that would cost more than running less often saves. */
    private fun held(run: TransferRun, matches: (ItemStack) -> Boolean, enough: Long): Long {
        val handler = run.level.getCapability(Capabilities.Item.BLOCK, run.pos, run.face) ?: return 0L
        var held = 0L
        for (slot in 0 until minOf(handler.size(), MAX_SLOTS_COUNTED)) {
            if (held >= enough) break
            val resource = handler.getResource(slot)
            if (!resource.isEmpty && matches(resource.toStack(1))) held = ExactSums.addCounts(held, handler.getAmountAsLong(slot))
        }
        return held
    }
}
