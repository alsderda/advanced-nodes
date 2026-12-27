package alsderda.advancednodes.compat.ae2

import alsderda.advancednodes.antenna.AdvancedAntenna
import alsderda.advancednodes.node.distinctStorages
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
import damien.nodeworks.compat.ae2.Ae2FluidStorageHandle
import damien.nodeworks.compat.ae2.Ae2ItemStorageHandle
import damien.nodeworks.network.CardSnapshot
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.platform.ItemInfo
import damien.nodeworks.platform.FluidStacks
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.script.BufferKey
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkStorageHelper
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.transfer.ResourceHandler
import net.neoforged.neoforge.transfer.fluid.FluidResource
import net.neoforged.neoforge.transfer.transaction.Transaction
import java.util.Collections
import java.util.IdentityHashMap

/**
 * A Nodeworks network's storage as an ME storage. Items go where any other insert into the
 * network goes, with each Storage Card's filter and priority. Nodeworks counts fluids in mB,
 * as AE2 does on NeoForge.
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
        if (amount == 0L) return 0
        val (level, network) = grid.network(source) ?: return 0
        val simulate = mode == Actionable.SIMULATE
        val moved = when (what) {
            is AEItemKey -> items(level, network, what, amount, simulate)
            is AEFluidKey -> fluid(level, network, FluidStacks.idOf(what.toStack(1)), amount, simulate)
            else -> 0
        }
        if (!simulate && moved > 0) listing = null
        return moved
    }

    private fun insertItems(level: ServerLevel, network: NetworkSnapshot, what: AEItemKey, amount: Long, simulate: Boolean): Long {
        val stack = what.toStack(amount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        if (!simulate) return NetworkStorageHelper.insertItemStack(level, network, stack).toLong()
        val cards = NetworkStorageHelper.getStorageCards(network).filter { card ->
            (card.capability as? StorageSideCapability)?.acceptsItem(stack, level.registryAccess()) != false
        }.mapNotNull { NetworkStorageHelper.getStorage(level, it) }
        // As in [Takeable.items]: an ME network may share its room with the others. AE2 opens
        // transactions of its own too, which can't be done inside the one below.
        val inMe = cards.maxOfOrNull { if (it is Ae2ItemStorageHandle) storage.simulateInsertStack(it, stack.copy()).toLong() else 0L } ?: 0L
        // Two cards can share a block, so all of them are simulated together.
        val inOthers = storage.simulateInserts { simulation ->
            var left = stack.count
            for (into in cards) if (left > 0) left -= (simulation.insert(into, stack.copyWithCount(left)) ?: 0).toInt().coerceIn(0, left)
            (stack.count - left).toLong()
        }
        return maxOf(inMe, inOthers).coerceIn(0, stack.count.toLong())
    }

    private fun extractItems(level: ServerLevel, network: NetworkSnapshot, what: AEItemKey, amount: Long, simulate: Boolean): Long {
        val cache = NetworkInventoryCache.existing(network)
        val wanted: (ItemStack) -> Boolean = what::matches
        val id = what.id.toString()
        val patch = what.readOnlyStack.componentsPatch
        var left = amount
        val storages = distinctStorages(level, network)
        val ordered = if (simulate || (storages.size > 1 && storages.any { it.second is Ae2ItemStorageHandle })) {
            val offer = Takeable.items(storages.map { it.second }, what, amount)
            if (simulate) return offer.amount
            val (first, rest) = storages.partition { offer.preferred(it.second) }
            first + rest
        } else storages
        for ((card, from) in ordered) {
            if (left <= 0) break
            val taken = storage.extractStacksByPredicate(from, wanted, left).sumOf { it.count.toLong() }
            if (taken <= 0) continue
            left -= taken
            cache?.onMoved(card, id, patch, -taken)
        }
        return amount - left
    }

    private fun insertFluid(level: ServerLevel, network: NetworkSnapshot, id: String, amount: Long, simulate: Boolean): Long {
        val resource = FluidResource.of(FluidStacks.of(id, 1) ?: return 0)
        val cache = NetworkInventoryCache.existing(network)
        val mes = ArrayList<Triple<CardSnapshot, Ae2FluidStorageHandle, Long>>()
        val tanks = ArrayList<Pair<CardSnapshot, ResourceHandler<FluidResource>>>()
        // Filtered first: of two cards on one side of a block, only one may let the fluid in.
        val cards = cards(level, network) { NetworkStorageHelper.acceptsFluid(it, id) }
        for (card in cards) {
            val me = NetworkStorageHelper.getFluidStorage(level, card) as? Ae2FluidStorageHandle
            if (me != null) mes += Triple(card, me, storage.simulateInsertFluid(me, id, amount))
            else tank(level, card)?.let { tanks += card to it }
        }
        fun fill(most: Long, transaction: Transaction, took: (CardSnapshot, Long) -> Unit): Long {
            var left = most
            for ((card, tank) in tanks) if (left > 0) {
                val n = tank.insert(resource, left.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), transaction).toLong()
                left -= n
                if (n > 0) took(card, n)
            }
            return most - left
        }
        val inMe = mes.maxOfOrNull { it.third } ?: 0L
        val inTanks = Transaction.openRoot().use { rolledBack -> fill(amount, rolledBack) { _, _ -> } }
        if (simulate) return maxOf(inMe, inTanks).coerceIn(0, amount)
        // The usual order, unless it could put in less than was promised: see [extractFluid].
        if (mes.isEmpty() || tanks.isEmpty() || inMe >= amount) return NetworkStorageHelper.insertFluidAcrossNetwork(level, network, id, amount, cache)
        var left = amount
        fun took(card: CardSnapshot, n: Long) {
            left -= n
            cache?.onFluidMoved(card, id, n)
        }
        fun fillTanks() = Transaction.openRoot().use { transaction ->
            fill(left, transaction, ::took)
            transaction.commit()
        }
        if (inTanks > inMe) fillTanks()
        for ((card, me) in mes.sortedByDescending { it.third }) if (left > 0) took(card, storage.insertFluid(me, id, left))
        if (inTanks <= inMe && left > 0) fillTanks()
        return amount - left
    }

    private fun extractFluid(level: ServerLevel, network: NetworkSnapshot, id: String, amount: Long, simulate: Boolean): Long {
        val fluid = FluidStacks.of(id, 1) ?: return 0
        val cache = NetworkInventoryCache.existing(network)
        val networks = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        val mes = ArrayList<Pair<CardSnapshot, MEStorage>>()
        val tanks = ArrayList<Pair<CardSnapshot, ResourceHandler<FluidResource>>>()
        for (card in cards(level, network)) {
            val me = NetworkStorageHelper.getFluidStorage(level, card) as? Ae2FluidStorageHandle
            if (me == null) tank(level, card)?.let { tanks += card to it }
            else if (networks.add(me.me)) mes += card to me.me
        }
        val key = AEFluidKey.of(fluid) ?: return 0
        val shares = mes.map { it to it.second.extract(key, amount, Actionable.SIMULATE, IActionSource.empty()) }
        val inMe = shares.maxOfOrNull { it.second } ?: 0L
        val inTanks = Transaction.openRoot().use { rolledBack ->
            var left = amount
            for ((_, tank) in tanks) left -= Takeable.take(tank, FluidResource.of(fluid), left, rolledBack)
            amount - left
        }
        if (simulate) return maxOf(inMe, inTanks)
        var left = amount
        fun taken(card: CardSnapshot, n: Long) {
            left -= n
            if (n <= 0) return
            cache?.onFluidMoved(card, id, -n)
        }
        fun drainTanks() = Transaction.openRoot().use { transaction ->
            for ((card, tank) in tanks) taken(card, Takeable.take(tank, FluidResource.of(fluid), left, transaction))
            transaction.commit()
        }
        // Whichever has more goes first. A cauldron gives all or nothing, and would keep what was
        // promised if the others had already given a part of it.
        if (inTanks > inMe) drainTanks()
        for ((from, _) in shares.sortedByDescending { it.second }) if (left > 0) taken(from.first, from.second.extract(key, left, Actionable.MODULATE, IActionSource.empty()))
        if (inTanks <= inMe && left > 0) drainTanks()
        return amount - left
    }

    // ---- Storages ------------------------------------------------------------

    /** The Storage Cards to look for fluids through, one per side of a block. Those without a block
     *  entity, like a cauldron, make a new handler for every side, which would promise the fluid twice. */
    private fun cards(level: ServerLevel, network: NetworkSnapshot, only: (CardSnapshot) -> Boolean = { true }): List<CardSnapshot> =
        NetworkStorageHelper.getStorageCards(network).filter { it.capability is StorageSideCapability && only(it) }.distinctBy { card ->
            val side = card.capability as StorageSideCapability
            side.adjacentPos to side.defaultFace.takeIf { level.getBlockEntity(side.adjacentPos) != null }
        }

    private fun tank(level: ServerLevel, card: CardSnapshot): ResourceHandler<FluidResource>? =
        (card.capability as? StorageSideCapability)?.let { level.getCapability(Capabilities.Fluid.BLOCK, it.adjacentPos, it.defaultFace) }

    // ---- Listing -------------------------------------------------------------

    /** Reading a whole network is slow and callers list it several times over, so each tick
     *  reads it once. */
    private var listing: KeyCounter? = null
    private var listedAt = 0L

    /** The items the network's inventory cache knows of, and the version of it they are from. */
    private var items = KeyCounter()
    private var itemKeys = HashMap<BufferKey.Key, AEItemKey>()
    private var itemsOf: NetworkInventoryCache? = null
    private var itemsVersion = 0L

    private fun items(level: ServerLevel, network: NetworkSnapshot): KeyCounter {
        val cache = AdvancedAntenna.inventory(grid.antenna, level, network) ?: return KeyCounter()
        if (itemsOf === cache && itemsVersion == cache.version) return items
        val out = KeyCounter()
        val keys = HashMap<BufferKey.Key, AEItemKey>()
        cache.forEachEntry { key, entry ->
            if (entry.info.count > 0) (itemKeys[key] ?: keyOf(entry.info))?.let {
                keys[key] = it
                out.add(it, entry.info.count)
            }
        }
        items = out
        itemKeys = keys
        itemsOf = cache
        itemsVersion = cache.version
        return out
    }

    private fun keyOf(info: ItemInfo): AEItemKey? {
        val item = Identifier.tryParse(info.itemId)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) } ?: return null
        return AEItemKey.of(ItemStack(item).also { it.applyComponents(info.componentsPatch) })
    }

    private fun listed(): KeyCounter {
        val (level, network) = grid.network() ?: return KeyCounter()
        listing?.let { if (listedAt == level.gameTime) return it }
        val out = KeyCounter()
        out.addAll(items(level, network))
        val inventories = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        // The sides of a block may show other fluids, but what several show is the same.
        val blocks = HashMap<BlockPos, HashSet<AEFluidKey>>()
        for (card in cards(level, network)) {
            val me = NetworkStorageHelper.getFluidStorage(level, card) as? Ae2FluidStorageHandle
            if (me != null) {
                if (!inventories.add(me.me)) continue
                // AE2 keeps the count of a whole network, an Interface with a stock of its own only shows that.
                for (entry in me.grid?.takeIf { it.inventory === me.me }?.cachedInventory ?: me.me.availableStacks) {
                    val key = entry.key
                    if (key is AEFluidKey && entry.longValue > 0) out.add(key, entry.longValue)
                }
                continue
            }
            val tank = tank(level, card) ?: continue
            // The blocks of one large tank usually share it.
            if (!inventories.add(tank)) continue
            val told = blocks.getOrPut(card.capability.adjacentPos) { HashSet() }
            val here = HashSet<AEFluidKey>()
            for (i in 0 until tank.size()) {
                val key = AEFluidKey.of(tank.getResource(i).takeUnless { it.isEmpty }?.toStack(1) ?: continue) ?: continue
                if (key in told) continue
                here += key
                out.add(key, tank.getAmountAsLong(i))
            }
            told += here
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
