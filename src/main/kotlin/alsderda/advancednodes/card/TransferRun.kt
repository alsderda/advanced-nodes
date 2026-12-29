package alsderda.advancednodes.card

import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.card.TransferCard
import damien.nodeworks.network.CardSnapshot
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.platform.FluidStorageHandle
import damien.nodeworks.platform.ItemStorageHandle
import alsderda.advancednodes.mixin.OfferPassAccessor
import damien.nodeworks.platform.OfferPass
import damien.nodeworks.platform.MoveDeadline
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkStorageHelper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.transfer.item.ItemResource

/** A Storage Card the run may use. What it stores is looked up when the run gets to it, and is
 *  nothing when that is what the card itself faces, through another block: [items] and [fluids]. */
internal class TransferSource(level: ServerLevel, val card: CardSnapshot, items: Any?, fluids: Any?) {
    val storage: ItemStorageHandle? by lazy(LazyThreadSafetyMode.NONE) {
        NetworkStorageHelper.getStorage(level, card)?.takeUnless { items != null && PlatformServices.storage.sharedInventory(it) == items }
    }
    val tank: FluidStorageHandle? by lazy(LazyThreadSafetyMode.NONE) {
        NetworkStorageHelper.getFluidStorage(level, card)?.takeUnless { fluids != null && PlatformServices.storage.sharedInventory(it) == fluids }
    }
    val pos: BlockPos? get() = (card.capability as? StorageSideCapability)?.adjacentPos
}

internal class Reserve<T>(val entry: TransferSettings.Entry, val matches: (T) -> Boolean)

internal class SupplyRule<T>(
    val matches: (T) -> Boolean,
    val direct: (T) -> Boolean,
    val reserves: List<Reserve<T>>,
)

/** The storage the run may trade with, and what it needs to report moves. */
internal class TransferRun(
    val level: ServerLevel,
    val tick: Long,
    val network: NetworkSnapshot,
    /** The block's items, null when it holds none or none are to be moved. */
    val target: ItemStorageHandle?,
    /** The same for its fluids. */
    val tank: FluidStorageHandle?,
    val pos: BlockPos,
    val face: Direction,
    val cards: List<TransferSource>,
    private val cache: NetworkInventoryCache?,
    /** A Storage Card on the same inventory: its items count as stored already. */
    private val counterpart: CardSnapshot?,
    private val fluidCounterpart: CardSnapshot?,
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

    /** Where to look for [item]: only in inventories it was last seen in, or all without one item to look for. */
    fun sources(item: Item?): List<TransferSource> {
        if (item == null || cache == null) return cards
        val holding = cache.storagesHolding(BuiltInRegistries.ITEM.getKey(item).toString())
            .mapNotNullTo(HashSet()) { (it.capability as? StorageSideCapability)?.adjacentPos }
        return if (holding.isEmpty()) emptyList() else cards.filter { it.pos in holding }
    }

    /** How much the Storage Cards have of what a rule [matches] beyond the number it keeps there. */
    fun toSpare(entry: TransferSettings.Entry, matches: (String) -> Boolean): Long =
        MoveDeadline.aside { spare(entry, storedFluid(matches)) }

    fun storedFluid(matches: (String) -> Boolean): Long =
        NetworkStorageHelper.countFluid(level, network, matches, cards = cards.filter { it.tank != null }.map { it.card })

    // A second rule can spend the same surplus only in Craft Missing mode.
    var sharedReserves = false
    private var contents: NetworkStorageHelper.Contents? = null

    fun itemsToSpare(entry: TransferSettings.Entry, matches: (ItemStack) -> Boolean): Long =
        MoveDeadline.aside {
            val current = contents ?: NetworkStorageHelper.contentsOf(level, cards.filter { it.storage != null }.map { it.card }).also { contents = it }
            spare(entry, current.count(entry.single?.let { setOf(it.item().value()) }, matches))
        }

    private fun spare(entry: TransferSettings.Entry, stored: Long) = (stored - entry.options.keep).coerceAtLeast(0L)

    /** Keeps the network's counts in step, as Nodeworks' Transfer Card does. */
    fun note(stack: ItemStack, count: Long, card: CardSnapshot, intoNetwork: Boolean) {
        if (sharedReserves) contents = null
        val inventory = cache ?: return
        val signed = if (intoNetwork) count else -count
        inventory.onMoved(card, stack, signed)
        counterpart?.let { inventory.onMoved(it, stack, -signed) }
    }

    /** [note] for a fluid. */
    fun noteFluid(id: String, amount: Long, card: CardSnapshot, intoNetwork: Boolean) {
        val inventory = cache ?: return
        val signed = if (intoNetwork) amount else -amount
        inventory.onFluidMoved(card, id, signed)
        fluidCounterpart?.let { inventory.onFluidMoved(it, id, -signed) }
    }
}

/** Slot hints only. The mover checks both the item and its components again before taking it. */
internal class TransferSlots {
    private val byItem = HashMap<ItemResource, MutableSet<Int>>()
    private var block: Any? = null
    private var next = 0
    private var completeAt = -1L
    private var tick = -1L
    private var remaining = 0

    fun find(run: TransferRun, stack: ItemStack, pass: OfferPass): Set<Int> {
        val handler = run.level.getCapability(Capabilities.Item.BLOCK, run.pos, run.face) ?: return emptySet()
        val size = handler.size()
        val lifetime = if (size > 256) 20 else 1
        if (block !== run.block || completeAt >= 0 && run.tick - completeAt >= lifetime) {
            block = run.block
            byItem.clear()
            next = 0
            completeAt = -1L
        }
        if (tick != run.tick) {
            tick = run.tick
            remaining = 512
        }
        // Large controllers can be expensive even for empty slots. Keep the position
        // across ticks and share the work between every item found in the same block.
        while (next < size) {
            if (remaining == 0 || MoveDeadline.expired() || size > 256 && pass.mustStop()) {
                (pass as OfferPassAccessor).advancedNodesSetUnfinished(true)
                break
            }
            val item = handler.getResource(next)
            if (!item.isEmpty) byItem.getOrPut(item) { LinkedHashSet() }.add(next)
            next++
            remaining--
        }
        if (next >= size && completeAt < 0L) completeAt = tick
        return byItem[ItemResource.of(stack)].orEmpty()
    }
}
