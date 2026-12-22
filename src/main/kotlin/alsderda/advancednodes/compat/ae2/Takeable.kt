package alsderda.advancednodes.compat.ae2

import appeng.api.config.Actionable
import appeng.api.networking.security.IActionSource
import appeng.api.stacks.AEItemKey
import damien.nodeworks.compat.ae2.Ae2ItemStorageHandle
import damien.nodeworks.platform.ItemStorageHandle
import damien.nodeworks.platform.NeoForgeItemStorageHandle
import damien.nodeworks.platform.PlatformServices
import net.neoforged.neoforge.transfer.ResourceHandler
import net.neoforged.neoforge.transfer.item.ItemResource
import net.neoforged.neoforge.transfer.resource.Resource
import net.neoforged.neoforge.transfer.transaction.Transaction
import net.neoforged.neoforge.transfer.transaction.TransactionContext

/**
 * What storages would really give out. Nodeworks only counts what a storage shows, and some
 * show more than they let go, like a furnace its fuel. AE2 items trust a simulated extract
 * and don't look at what the real one took, so a wrong promise hands out free items.
 */
internal object Takeable {
    private const val MAX_ME_STACKS = 16_384L

    /**
     * How much of [what] a request for [most] is sure to get out of [from]. The other storages are
     * emptied in one transaction, so what two of them share (one block behind another) is promised
     * once. An ME network can't take part in that and may hold the same items, through a storage
     * bus, so its share isn't added: whichever has more is what is sure.
     */
    fun items(from: List<ItemStorageHandle>, what: AEItemKey, most: Long): Long {
        var sure = 0L
        for (storage in from) if (storage is Ae2ItemStorageHandle && sure < most) {
            // The real extract goes by what Nodeworks last saw there, and makes so many stacks at most.
            val seen = PlatformServices.storage.countStacksByPredicate(storage, what::matches)
            val asked = minOf(most, seen, MAX_ME_STACKS * what.maxStackSize)
            if (asked > 0) sure = maxOf(sure, storage.me.extract(what, asked, Actionable.SIMULATE, IActionSource.empty()))
        }
        val resource = ItemResource.of(what.readOnlyStack)
        Transaction.openRoot().use { rolledBack ->
            var left = most
            for (storage in from) (storage as? NeoForgeItemStorageHandle)?.routed?.let { left -= take(it, resource, left, rolledBack) }
            return maxOf(sure, most - left)
        }
    }

    /** Takes up to [most] of exactly [what] out of [from]. */
    fun <T : Resource> take(from: ResourceHandler<T>, what: T, most: Long, transaction: TransactionContext): Long {
        var left = most
        for (slot in 0 until from.size()) {
            if (left <= 0) break
            if (from.getResource(slot) == what) left -= from.extract(slot, what, left.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), transaction)
        }
        return most - left
    }
}
