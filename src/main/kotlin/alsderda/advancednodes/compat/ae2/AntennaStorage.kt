package alsderda.advancednodes.compat.ae2

import appeng.api.config.Actionable
import appeng.api.networking.IGridNode
import appeng.api.networking.security.IActionSource
import appeng.api.networking.storage.IStorageService
import appeng.api.stacks.AEFluidKey
import appeng.api.stacks.AEItemKey
import appeng.api.stacks.AEKey
import appeng.api.stacks.KeyCounter
import appeng.api.storage.IStorageProvider
import appeng.api.storage.MEStorage
import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkStorageHelper
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack

/**
 * A Nodeworks network's storage as an ME storage. Items go where any other insert into the
 * network goes, with each Storage Card's filter and priority. Nodeworks counts fluids in mB,
 * as AE2 does on NeoForge, and knows them by id only.
 */
internal class AntennaStorage(private val grid: AntennaGrid) : MEStorage, IStorageService {
    private val storage get() = PlatformServices.storage

    override fun insert(what: AEKey, amount: Long, mode: Actionable, source: IActionSource): Long =
        move(what, amount, mode, source, ::insertItems, ::insertFluid)

    override fun extract(what: AEKey, amount: Long, mode: Actionable, source: IActionSource): Long =
        move(what, amount, mode, source, ::extractItems, ::extractFluid)

    private inline fun move(
        what: AEKey, amount: Long, mode: Actionable, source: IActionSource,
        items: (ServerLevel, NetworkSnapshot, AEItemKey, Long, Boolean) -> Long,
        fluid: (ServerLevel, NetworkSnapshot, String, Long, Boolean) -> Long,
    ): Long {
        MEStorage.checkPreconditions(what, amount, mode, source)
        if (amount == 0L || !grid.reaches(source)) return 0
        val (level, network) = grid.network() ?: return 0
        val simulate = mode == Actionable.SIMULATE
        val moved = when (what) {
            is AEItemKey -> items(level, network, what, amount, simulate)
            is AEFluidKey -> if (what.hasComponents()) 0 else fluid(level, network, what.id.toString(), amount, simulate)
            else -> 0
        }
        if (!simulate && moved > 0) listing = null
        return moved
    }

    private fun insertItems(level: ServerLevel, network: NetworkSnapshot, what: AEItemKey, amount: Long, simulate: Boolean): Long {
        val stack = what.toStack(amount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        if (!simulate) return NetworkStorageHelper.insertItemStack(level, network, stack).toLong()
        // Two cards can share a block, so all of them are simulated together.
        return storage.simulateInserts { simulation ->
            var left = stack.count
            val alone = HashSet<BlockPos>()
            for (card in NetworkStorageHelper.getStorageCards(network)) {
                if (left <= 0) break
                val side = card.capability as? StorageSideCapability
                if (side != null && !side.acceptsItem(stack, level.registryAccess())) continue
                val into = NetworkStorageHelper.getStorage(level, card) ?: continue
                val part = stack.copyWithCount(left)
                val fits = simulation.insert(into, part)
                    ?: if (side == null || alone.add(side.adjacentPos)) storage.simulateInsertStack(into, part) else 0
                left -= fits.coerceIn(0, left.toLong()).toInt()
            }
            (stack.count - left).toLong()
        }
    }

    private fun extractItems(level: ServerLevel, network: NetworkSnapshot, what: AEItemKey, amount: Long, simulate: Boolean): Long {
        val cache = NetworkInventoryCache.existing(network.networkId)
        val wanted: (ItemStack) -> Boolean = what::matches
        val id = what.id.toString()
        val patch = what.readOnlyStack.componentsPatch
        var left = amount
        for (card in NetworkStorageHelper.getDedupedStorageCards(network)) {
            if (left <= 0) break
            val from = NetworkStorageHelper.getStorage(level, card) ?: continue
            if (simulate) {
                left -= storage.countStacksByPredicate(from, wanted).coerceIn(0, left)
                continue
            }
            val taken = storage.extractStacksByPredicate(from, wanted, left).sumOf { it.count.toLong() }
            if (taken <= 0) continue
            left -= taken
            cache?.onChannelDelta(card.channel, id, patch, -taken)
            cache?.onExtracted(id, what.hasComponents(), taken, patch)
        }
        return amount - left
    }

    private fun insertFluid(level: ServerLevel, network: NetworkSnapshot, id: String, amount: Long, simulate: Boolean): Long {
        if (!simulate) return NetworkStorageHelper.insertFluidAcrossNetwork(level, network, id, amount, NetworkInventoryCache.existing(network.networkId))
        var left = amount
        for (card in NetworkStorageHelper.getDedupedStorageCards(network)) {
            if (left <= 0) break
            val into = NetworkStorageHelper.getFluidStorage(level, card) ?: continue
            left -= storage.simulateInsertFluid(into, id, left).coerceIn(0, left)
        }
        return amount - left
    }

    private fun extractFluid(level: ServerLevel, network: NetworkSnapshot, id: String, amount: Long, simulate: Boolean): Long {
        val cache = NetworkInventoryCache.existing(network.networkId)
        var left = amount
        for (card in NetworkStorageHelper.getDedupedStorageCards(network)) {
            if (left <= 0) break
            val from = NetworkStorageHelper.getFluidStorage(level, card) ?: continue
            if (simulate) {
                left -= storage.findAllFluidInfo(from) { it == id }.sumOf { it.amount }.coerceIn(0, left)
                continue
            }
            val taken = storage.extractFluid(from, { it == id }, left)
            if (taken <= 0) continue
            left -= taken
            cache?.onChannelFluidDelta(card.channel, id, -taken)
            cache?.onFluidExtracted(id, taken)
        }
        return amount - left
    }

    // ---- Listing -------------------------------------------------------------

    /** Reading a whole network is slow and callers list it several times over, so each tick
     *  reads it once. */
    private var listing: KeyCounter? = null
    private var listedAt = 0L

    private fun listed(): KeyCounter {
        val (level, network) = grid.network() ?: return KeyCounter()
        listing?.let { if (listedAt == level.gameTime) return it }
        val out = KeyCounter()
        for (card in NetworkStorageHelper.getDedupedStorageCards(network)) {
            NetworkStorageHelper.getStorage(level, card)?.let { from ->
                for (info in storage.findAllItemInfo(from) { true }) {
                    val item = Identifier.tryParse(info.itemId)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) } ?: continue
                    AEItemKey.of(ItemStack(item).also { it.applyComponents(info.componentsPatch) })?.let { out.add(it, info.count) }
                }
            }
            NetworkStorageHelper.getFluidStorage(level, card)?.let { from ->
                for (info in storage.findAllFluidInfo(from) { true }) {
                    val fluid = Identifier.tryParse(info.fluidId)?.let { BuiltInRegistries.FLUID.getOptional(it).orElse(null) } ?: continue
                    AEFluidKey.of(fluid)?.let { out.add(it, info.amount) }
                }
            }
        }
        listing = out
        listedAt = level.gameTime
        return out
    }

    override fun getAvailableStacks(out: KeyCounter) = out.addAll(listed())
    override fun getDescription(): Component = Component.translatable("block.advanced_nodes.advanced_broadcast_antenna")

    override fun getInventory(): MEStorage = this
    override fun getCachedInventory(): KeyCounter = listed()
    override fun invalidateCache() {
        listing = null
    }

    // AE2 devices don't connect to this network, so none can add storage to it.
    override fun addGlobalStorageProvider(provider: IStorageProvider) = Unit
    override fun removeGlobalStorageProvider(provider: IStorageProvider) = Unit
    override fun refreshNodeStorageProvider(node: IGridNode) = Unit
    override fun refreshGlobalStorageProvider(provider: IStorageProvider) = Unit
}
