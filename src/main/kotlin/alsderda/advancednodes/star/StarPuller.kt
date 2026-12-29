package alsderda.advancednodes.star

import alsderda.advancednodes.card.FluidRules
import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.card.TransferCard
import damien.nodeworks.network.CardSnapshot
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.platform.FluidStacks
import damien.nodeworks.platform.ItemInfo
import damien.nodeworks.platform.MoveDeadline
import damien.nodeworks.platform.MoveSpill
import damien.nodeworks.platform.NeoForgeItemStorageHandle
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.platform.ScanCursor
import damien.nodeworks.script.BufferKey
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkRateLimits
import damien.nodeworks.script.NetworkStorageHelper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.event.TagsUpdatedEvent
import net.neoforged.neoforge.transfer.ResourceHandler
import net.neoforged.neoforge.transfer.fluid.FluidResource
import net.neoforged.neoforge.transfer.item.ItemResource
import net.neoforged.neoforge.transfer.transaction.Transaction
import java.util.UUID

/**
 * Brings what a Micro Star Storage wants, see [StarPull], out of the other storages of its network. The network's
 * counts say what is worth looking for, so nothing is searched while there is nothing to bring. At the limit it goes
 * on, so whatever is too much is cleared out of the network.
 */
internal class StarPuller(private val star: MicroStar) {
    /** What the settings say about one item or fluid. */
    private class Verdict(val listed: Boolean, val more: Boolean)

    private var settings: StarSettings? = null
    private var tags = 0
    private var listed: StorageSideCapability? = null
    private var more: StorageSideCapability? = null
    private val items = HashMap<ItemResource, Verdict>()
    private val fluids = HashMap<String, Verdict>()
    private val resources = HashMap<BufferKey.Key, ItemResource>()
    private val fluidResources = HashMap<String, FluidResource?>()
    /** Where the search goes on in a storage that is too big for one tick. */
    private val cursors = HashMap<Pair<BlockPos, Direction>, ScanCursor>()

    private var network: NetworkSnapshot? = null
    /** The storages with something to bring, the one whose turn is next in front. */
    private var sources = ArrayDeque<CardSnapshot>()
    private var nextRound = 0L

    /** One tick, seen from the block at [pos] on the network [id]. */
    fun tick(level: ServerLevel, pos: BlockPos, id: UUID) {
        val now = level.gameTime
        if (settings !== star.settings || tags != tagUpdates || items.size > MOST_KNOWN || fluids.size > MOST_KNOWN) read(now)
        if (sources.isEmpty() && now < nextRound || !star.isOpen(now) || NetworkDiscovery.isCutOff(level, pos)) return
        val tick = PlatformServices.modState.tickCount
        val budget = NetworkRateLimits.forTransferCards(id)
        if (!budget.mayRun(this, tick)) return
        val found = NetworkDiscovery.discoverNetwork(level, pos)
        if (found !== network) {
            network = found
            sources.clear()
            cursors.clear()
        }
        val own = found.storageCards.firstOrNull { it.capability.adjacentPos.let { at -> at is StarPos && at == star.corner } } ?: return
        val cache = NetworkInventoryCache.getOrCreate(level, pos)
        MoveSpill.onTopOf(level, pos) {
            budget.timedMove(tick, atomic = false) {
                // Also while some are left, a big one can take long and may be out of bounds by now.
                if (now >= nextRound) {
                    nextRound = now + ROUND_TICKS
                    val next = findSources(level, found, own, cache)
                    sources = ArrayDeque(sources.filterTo(LinkedHashSet()) { it in next } + next)
                }
                if (star.settings.fluids) pullFluids(level, own, cache) else pullItems(level, own, cache)
            }
        }
    }

    private fun read(now: Long) {
        val next = star.settings
        if (settings !== next) {
            sources.clear()
            // The button goes through other modes on the way to one, which would take things nobody meant.
            nextRound = now + SETTLE_TICKS
        }
        settings = next
        tags = tagUpdates
        listed = next.pullsListed()
        more = next.pullsMore()
        for (known in listOf(items, fluids, resources, fluidResources)) known.clear()
    }

    // ---- What it wants ----

    private fun verdict(accepts: (StorageSideCapability) -> Boolean) = Verdict(listed?.let(accepts) == true, more?.let(accepts) == true)

    private fun wants(resource: ItemResource, registries: HolderLookup.Provider): Boolean {
        val verdict = items.getOrPut(resource) { resource.toStack(1).let { stack -> verdict { it.acceptsItem(stack, registries) } } }
        return (verdict.listed || verdict.more && star.items.countOf(resource) > 0L) && star.items.takes(resource)
    }

    private fun wants(fluid: String): Boolean {
        val resource = resourceOf(fluid) ?: return false
        val verdict = fluids.getOrPut(fluid) { FluidRules.resource(fluid).let { value -> verdict { it.accepts(value) } } }
        return (verdict.listed || verdict.more && star.fluids.countOf(resource) > 0L) && star.fluids.takes(resource)
    }

    private fun resourceOf(fluid: String): FluidResource? = fluidResources.getOrPut(fluid) { FluidStacks.of(fluid, 1)?.let(FluidResource::of) }

    private fun resourceOf(info: ItemInfo): ItemResource {
        val item = Identifier.tryParse(info.itemId)?.let(BuiltInRegistries.ITEM::getValue) ?: return ItemResource.EMPTY
        return ItemResource.of(ItemStack(item).also { it.applyComponents(info.componentsPatch) })
    }

    // ---- Where it is ----

    private fun findSources(level: ServerLevel, network: NetworkSnapshot, own: CardSnapshot, cache: NetworkInventoryCache): Set<CardSnapshot> {
        val holding = HashSet<Pair<BlockPos, Direction>>()
        if (star.settings.fluids) {
            val wanted = HashSet<String>()
            cache.forEachFluidEntry { id, entry -> if (wants(id) && isElsewhere(entry.info.amount, star.fluids.countOf(resourceOf(id)!!))) wanted += id }
            if (wanted.isEmpty()) return emptySet()
            for (card in network.storageCards) {
                if (NetworkStorageHelper.getFluidStorage(level, card)?.let { PlatformServices.storage.countFluid(it, wanted::contains) > 0L } == true) holding += placeOf(card)
            }
        } else {
            val registries = level.registryAccess()
            val wanted = HashSet<String>()
            cache.forEachEntry { key, entry ->
                // Also has what can only be crafted.
                if (entry.info.count != 0L) {
                    val resource = resources.getOrPut(key) { resourceOf(entry.info) }
                    if (!resource.isEmpty && wants(resource, registries) && isElsewhere(entry.info.count, star.items.countOf(resource))) wanted += key.itemId
                }
            }
            for (id in wanted) cache.storagesHolding(id).mapTo(holding, ::placeOf)
        }
        if (holding.isEmpty()) return emptySet()
        val left = HashSet<Any>()
        for (card in network.storageCards) if (isLeftAlone(level, card)) left.addAll(inventoriesOf(level, card))
        // The cache can still have a card that was just taken out, so only those the network has now.
        return network.storageCards.filterTo(LinkedHashSet()) { placeOf(it) in holding && inventoriesOf(level, it).none(left::contains) }
    }

    /** The network's total can't go above the largest number, so it says nothing once this has that many. */
    private fun isElsewhere(total: Long, here: Long) = total > here || here == Long.MAX_VALUE

    private fun placeOf(card: CardSnapshot): Pair<BlockPos, Direction> =
        card.capability.adjacentPos to ((card.capability as? StorageSideCapability)?.defaultFace ?: Direction.UP)

    /** Two that pull at the same priority would take things from each other forever. */
    private fun isLeftAlone(level: ServerLevel, card: CardSnapshot): Boolean {
        val storage = card.capability as? StorageSideCapability ?: return true
        val pos = storage.adjacentPos
        if (pos is StarPos && pos == star.corner) return true
        if (storage.priority != star.settings.priority) return storage.priority > star.settings.priority
        return pos is StarPos && MicroStars.of(level).at(pos)?.settings?.pull != StarPull.OFF
    }

    /** What stands for the inventory behind [card]. Always its block too: some give out a new object each time they are
     *  asked for their contents. And by inventory, as another card can be on the other half of a chest. */
    private fun inventoriesOf(level: ServerLevel, card: CardSnapshot): List<Any> = listOfNotNull(
        card.capability.adjacentPos,
        if (star.settings.fluids) NetworkStorageHelper.getFluidStorage(level, card)?.let(PlatformServices.storage::sharedInventory)
        else NetworkStorageHelper.inventoryOf(level, card),
    )

    // ---- Bringing it ----

    /** Has [pull] bring up to as much as it is told from each of the [sources]. It says how much that was. */
    private inline fun pull(level: ServerLevel, most: Long, pull: (CardSnapshot, Long) -> Long) {
        var left = most
        while (sources.isNotEmpty() && left > 0L && !MoveDeadline.expired()) {
            val card = sources.removeFirst()
            // Another storage can have begun to pull since the last round.
            if (isLeftAlone(level, card)) continue
            val moved = pull(card, left)
            left -= moved
            // One that has more goes behind the others. One where the time only went into searching waits for the
            // next round, or a huge one could keep it busy for good.
            if (moved > 0L && (left <= 0L || MoveDeadline.expired())) sources.addLast(card)
        }
    }

    private fun pullItems(level: ServerLevel, own: CardSnapshot, cache: NetworkInventoryCache) {
        val registries = level.registryAccess()
        val into = star.itemStorage(level.gameTime) ?: return
        // Only what stays below the limit is noted as stored.
        var held = 0L
        val accept = { resource: ItemResource ->
            held = star.items.countOf(resource)
            wants(resource, registries)
        }
        val note = { card: CardSnapshot, stack: ItemStack, count: Long ->
            val now = star.items.countOf(ItemResource.of(stack))
            cache.onMoved(card, stack, -count)
            cache.onMoved(own, stack, now - held)
            held = now
        }
        pull(level, TransferCard.maxItemsPerRun()) { card, most ->
            val from = NetworkStorageHelper.getStorage(level, card) ?: return@pull 0L
            val cursor = cursors.getOrPut(placeOf(card), ::ScanCursor)
            val slots = (from as? NeoForgeItemStorageHandle)?.routed
            if (slots == null) PlatformServices.storage.moveItems(from, into, { true }, most, cursor, { accept(ItemResource.of(it)) }) { stack, count -> note(card, stack, count) }
            else {
                emptySlots(slots, cursor, accept) { resource, count -> note(card, resource.toStack(1), count) }
                // However many it were, they took no more work than a few.
                if (MoveDeadline.expired()) 1L else 0L
            }
        }
    }

    /** Takes whole slots at once. By the stack, as Nodeworks moves items, a drawer with a billion would take hours. */
    private inline fun emptySlots(from: ResourceHandler<ItemResource>, cursor: ScanCursor, accept: (ItemResource) -> Boolean, note: (ItemResource, Long) -> Unit) {
        val start = cursor.slot.takeIf { it in 0 until from.size() } ?: 0
        for (i in 0 until from.size()) {
            // It can shrink on the way.
            val size = from.size()
            if (size == 0) return
            val slot = (start + i) % size
            while (true) {
                if (MoveDeadline.expired()) {
                    cursor.slot = slot
                    return
                }
                val resource = from.getResource(slot)
                if (resource.isEmpty || !accept(resource)) break
                val moved = Transaction.openRoot().use { transaction ->
                    val taken = from.extract(slot, resource, Int.MAX_VALUE, transaction)
                    if (taken > 0 && star.items.insert(resource, taken, transaction) == taken) taken.also { transaction.commit() } else 0
                }
                if (moved == 0) break
                MoveDeadline.progressed()
                note(resource, moved.toLong())
            }
        }
    }

    private fun pullFluids(level: ServerLevel, own: CardSnapshot, cache: NetworkInventoryCache) {
        val into = star.fluidStorage(level.gameTime) ?: return
        pull(level, TransferCard.MAX_FLUID_PER_RUN) { card, most ->
            val from = NetworkStorageHelper.getFluidStorage(level, card) ?: return@pull 0L
            var moved = 0L
            for (fluid in PlatformServices.storage.findAllFluidInfo(from, ::wants)) {
                if (moved >= most || MoveDeadline.expired()) break
                val id = fluid.fluidId
                val held = star.fluids.countOf(resourceOf(id)!!)
                val amount = PlatformServices.storage.moveFluid(from, into, { it == id }, most - moved)
                if (amount <= 0L) continue
                MoveDeadline.progressed()
                cache.onFluidMoved(card, id, -amount)
                cache.onFluidMoved(own, id, star.fluids.countOf(resourceOf(id)!!) - held)
                moved += amount
            }
            moved
        }
    }

    companion object {
        private const val ROUND_TICKS = 20L
        private const val SETTLE_TICKS = 60L

        /** Items and fluids to remember what the settings say about, before it starts over. */
        private const val MOST_KNOWN = 65_536

        /** Goes up when the tags in the rules may match something else. */
        @Volatile
        private var tagUpdates = 0

        fun onTagsUpdated(@Suppress("UNUSED_PARAMETER") event: TagsUpdatedEvent) {
            tagUpdates++
        }
    }
}
