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
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.platform.ScanCursor
import damien.nodeworks.script.BufferKey
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkRateLimits
import damien.nodeworks.script.NetworkStorageHelper
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.transfer.fluid.FluidResource
import net.neoforged.neoforge.transfer.item.ItemResource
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
    private var readAt = 0L
    private var listed: StorageSideCapability? = null
    private var more: StorageSideCapability? = null
    private val items = HashMap<ItemResource, Verdict>()
    private val fluids = HashMap<String, Verdict>()
    private val resources = HashMap<BufferKey.Key, ItemResource>()
    private val fluidResources = HashMap<String, FluidResource?>()
    /** Where the search goes on in a storage that is too big for one tick. */
    private val cursors = HashMap<BlockPos, ScanCursor>()

    private var network: NetworkSnapshot? = null
    /** The storages with something to bring that are left in this round. */
    private val sources = ArrayDeque<CardSnapshot>()
    private var nextRound = 0L

    /** One tick, seen from the block at [pos] on the network [id]. */
    fun tick(level: ServerLevel, pos: BlockPos, id: UUID) {
        val now = level.gameTime
        if (star.settings.pull == StarPull.OFF) {
            sources.clear()
            settings = null
            return
        }
        if (settings !== star.settings || now - readAt >= REREAD_TICKS) read(now)
        if (sources.isEmpty() && now < nextRound || !star.isOpen(now) || NetworkDiscovery.isCutOff(level, pos)) return
        val tick = PlatformServices.modState.tickCount
        val budget = NetworkRateLimits.forTransferCards(id)
        if (!budget.mayRun(this, tick)) return
        val found = NetworkDiscovery.discoverNetwork(level, pos)
        if (found !== network) {
            network = found
            sources.clear()
        }
        val own = found.storageCards.firstOrNull { it.capability.adjacentPos.let { at -> at is StarPos && at == star.corner } } ?: return
        val cache = NetworkInventoryCache.getOrCreate(level, pos)
        MoveSpill.onTopOf(level, pos) {
            budget.timedMove(tick, atomic = false) {
                if (sources.isEmpty()) {
                    nextRound = now + ROUND_TICKS
                    sources += findSources(level, found, own, cache)
                }
                if (star.settings.fluids) pullFluids(level, own, cache) else pullItems(level, own, cache)
            }
        }
    }

    private fun read(now: Long) {
        val next = star.settings
        if (settings !== next) {
            sources.clear()
            nextRound = now
        }
        settings = next
        readAt = now
        listed = next.pullsListed()
        more = next.pullsMore()
        for (known in listOf(items, fluids, resources, fluidResources, cursors)) known.clear()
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

    private fun findSources(level: ServerLevel, network: NetworkSnapshot, own: CardSnapshot, cache: NetworkInventoryCache): Collection<CardSnapshot> {
        val holding = LinkedHashSet<CardSnapshot>()
        if (star.settings.fluids) {
            val wanted = HashSet<String>()
            cache.forEachFluidEntry { id, entry -> if (wants(id) && entry.info.amount > star.fluids.countOf(resourceOf(id)!!)) wanted += id }
            if (wanted.isEmpty()) return emptyList()
            network.storageCards.filterTo(holding) { card ->
                NetworkStorageHelper.getFluidStorage(level, card)?.let { PlatformServices.storage.countFluid(it, wanted::contains) > 0L } == true
            }
        } else {
            val registries = level.registryAccess()
            val wanted = HashSet<String>()
            cache.forEachEntry { key, entry ->
                // Also has what can only be crafted.
                if (entry.info.count > 0L) {
                    val resource = resources.getOrPut(key) { resourceOf(entry.info) }
                    if (!resource.isEmpty && wants(resource, registries) && entry.info.count > star.items.countOf(resource)) wanted += key.itemId
                }
            }
            wanted.flatMapTo(holding, cache::storagesHolding)
        }
        if (holding.isEmpty()) return emptyList()
        // By inventory, another card can be on the other half of a chest.
        val left = network.storageCards.filter { it.capability.adjacentPos == own.capability.adjacentPos || isLeftAlone(level, it) }.mapTo(HashSet()) { inventoryOf(level, it) }
        return holding.filter { inventoryOf(level, it) !in left }
    }

    /** Two that pull at the same priority would take things from each other forever. */
    private fun isLeftAlone(level: ServerLevel, card: CardSnapshot): Boolean {
        val storage = card.capability as? StorageSideCapability ?: return true
        if (storage.priority != star.settings.priority) return storage.priority > star.settings.priority
        val pos = storage.adjacentPos
        return pos is StarPos && MicroStars.of(level).at(pos)?.settings?.pull != StarPull.OFF
    }

    private fun inventoryOf(level: ServerLevel, card: CardSnapshot): Any =
        if (!star.settings.fluids) NetworkStorageHelper.inventoryOf(level, card)
        else NetworkStorageHelper.getFluidStorage(level, card)?.let(PlatformServices.storage::sharedInventory) ?: card.capability.adjacentPos

    // ---- Bringing it ----

    /** Has [pull] bring up to as much as it is told from each of the [sources]. It says how much that was. */
    private inline fun pull(most: Long, pull: (CardSnapshot, Long) -> Long) {
        var left = most
        while (sources.isNotEmpty() && left > 0L && !MoveDeadline.expired()) {
            val moved = pull(sources.first(), left)
            left -= moved
            // Goes on in the next tick with one that has more. One where the time only went into searching waits
            // for the next round, or a huge one could keep it busy for good.
            if (left > 0L && (moved == 0L || !MoveDeadline.expired())) sources.removeFirst()
        }
    }

    private fun pullItems(level: ServerLevel, own: CardSnapshot, cache: NetworkInventoryCache) {
        val registries = level.registryAccess()
        val into = star.itemStorage(level.gameTime) ?: return
        // Only what stays below the limit is noted as stored.
        var held = 0L
        pull(TransferCard.maxItemsPerRun()) { card, most ->
            val from = NetworkStorageHelper.getStorage(level, card) ?: return@pull 0L
            val cursor = cursors.getOrPut(card.capability.adjacentPos, ::ScanCursor)
            PlatformServices.storage.moveItems(from, into, { true }, most, cursor, { stack ->
                val resource = ItemResource.of(stack)
                held = star.items.countOf(resource)
                wants(resource, registries)
            }) { stack, count ->
                val now = star.items.countOf(ItemResource.of(stack))
                cache.onMoved(card, stack, -count)
                cache.onMoved(own, stack, now - held)
                held = now
            }
        }
    }

    private fun pullFluids(level: ServerLevel, own: CardSnapshot, cache: NetworkInventoryCache) {
        val into = star.fluidStorage(level.gameTime) ?: return
        pull(TransferCard.MAX_FLUID_PER_RUN) { card, most ->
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

    private companion object {
        const val ROUND_TICKS = 20L

        /** Tags in the rules can change with the data packs, and what is known grows with every item seen. */
        const val REREAD_TICKS = 1200L
    }
}
