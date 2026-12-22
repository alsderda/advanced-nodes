package alsderda.advancednodes.compat.ae2

import appeng.api.config.Actionable
import appeng.api.networking.security.IActionSource
import appeng.api.stacks.AEItemKey
import damien.nodeworks.compat.ae2.Ae2ItemStorageHandle
import damien.nodeworks.platform.ItemStorageHandle
import damien.nodeworks.platform.NeoForgeItemStorageHandle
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

    /** How much of [what] all of [from] give together. In one transaction, so what two of them
     *  share (one block behind another) is promised once. */
    fun items(from: List<ItemStorageHandle>, what: AEItemKey, most: Long): Long {
        var left = most
        // AE2 opens transactions of its own, which can't be done inside another.
        for (storage in from) if (storage is Ae2ItemStorageHandle && left > 0) left -= storage.me.extract(what, left, Actionable.SIMULATE, IActionSource.empty())
        val resource = ItemResource.of(what.readOnlyStack)
        Transaction.openRoot().use { rolledBack ->
            for (storage in from) (storage as? NeoForgeItemStorageHandle)?.routed?.let { left -= take(it, resource, left, rolledBack) }
        }
        return most - left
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
