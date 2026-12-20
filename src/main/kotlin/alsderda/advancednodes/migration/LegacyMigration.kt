package alsderda.advancednodes.migration

import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.ProcessingStorageScreenHandler
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.item.ItemStack
import java.util.concurrent.ConcurrentHashMap

/** A storage can receive its level before or after its saved inventory. Never swap
 * blocks inside either load callback, while the chunk is still being assembled. */
object LegacyMigration {
    private val pending = ConcurrentHashMap.newKeySet<ProcessingStorageBlockEntity>()

    private fun legacy(stack: ItemStack) = stack.item === ModItems.PROCESSING_SET &&
        AdvancedProcessingSet.getRecipeTag(stack).isNotEmpty()

    private fun containsLegacy(storage: Container) =
        (0 until storage.containerSize).any { legacy(storage.getItem(it)) }

    @JvmStatic
    fun loaded(storage: ProcessingStorageBlockEntity) {
        if (storage.level is ServerLevel && containsLegacy(storage)) pending.add(storage)
    }

    fun clear() = pending.clear()

    fun tick() {
        if (pending.isEmpty()) return
        for (storage in pending.take(32)) {
            pending.remove(storage)
            val level = storage.level as? ServerLevel ?: continue
            val pos = storage.blockPos
            if (storage.isRemoved || !level.isLoaded(pos) || level.getBlockEntity(pos) !== storage ||
                !containsLegacy(storage)) continue
            when (storage.blockState.block) {
                ModBlocks.PROCESSING_STORAGE -> {
                    // A menu still pointing at the removed container could swallow new items.
                    for (player in level.players()) {
                        if ((player.containerMenu as? ProcessingStorageScreenHandler)?.storagePos == pos)
                            player.closeContainer()
                    }
                    BlockUpgrade.upgrade(level, pos)
                }
                AnBlocks.ADVANCED_PROCESSING_STORAGE -> convertSets(storage)
            }
        }
    }

    fun convertSets(inventory: Container) {
        for (slot in 0 until inventory.containerSize) {
            val stack = inventory.getItem(slot)
            if (legacy(stack)) inventory.setItem(slot, stack.transmuteCopy(AnItems.ADVANCED_PROCESSING_SET, stack.count))
        }
    }
}
