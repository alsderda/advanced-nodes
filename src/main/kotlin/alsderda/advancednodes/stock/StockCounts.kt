package alsderda.advancednodes.stock

import damien.nodeworks.platform.ItemStorageHandle
import damien.nodeworks.platform.NeoForgeItemStorageHandle
import damien.nodeworks.platform.PlatformServices
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStackTemplate

/** How many of each item a set of storages holds, counted for all of them in one pass over the
 *  slots: reading a slot is what costs, a storage controller has to look up whose it is. */
class StockCounts {
    class Count internal constructor(internal val components: DataComponentPatch) {
        var stored = 0L
            internal set
    }

    private val byItem = Reference2ObjectOpenHashMap<Item, MutableList<Count>>()

    /** The count of [item], which [refresh] keeps from now on. */
    fun of(item: ItemStackTemplate): Count {
        val variants = byItem.computeIfAbsent(item.item().value()) { ArrayList(1) }
        return variants.firstOrNull { it.components == item.components() } ?: Count(item.components()).also(variants::add)
    }

    fun refresh(storages: List<ItemStorageHandle>) {
        for (variants in byItem.values) for (count in variants) count.stored = 0L
        for (storage in storages) {
            if (storage is NeoForgeItemStorageHandle) countSlots(storage)
            else for ((item, variants) in byItem) PlatformServices.storage.forEachVariantOf(storage, item) { patch, amount -> add(variants, patch, amount) }
        }
    }

    private fun countSlots(storage: NeoForgeItemStorageHandle) {
        val slots = storage.routed
        if (slots == null) {
            for (slot in 0 until storage.handler.slots) {
                val stack = storage.handler.getStackInSlot(slot)
                add(byItem[stack.item] ?: continue, stack.componentsPatch, stack.count.toLong())
            }
            return
        }
        for (slot in 0 until slots.size()) {
            val resource = slots.getResource(slot)
            add(byItem[resource.item] ?: continue, resource.componentsPatch, slots.getAmountAsInt(slot).toLong())
        }
    }

    private fun add(variants: List<Count>, patch: DataComponentPatch, amount: Long) {
        for (count in variants) if (count.components == patch) {
            count.stored += amount
            return
        }
    }
}
