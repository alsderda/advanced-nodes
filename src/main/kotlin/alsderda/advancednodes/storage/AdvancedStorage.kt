package alsderda.advancednodes.storage

import alsderda.advancednodes.bridge.AdvancedStateHolder
import alsderda.advancednodes.handler.AdvancedHandlerTracker
import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.tag.TagResolution
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.card.ProcessingSet
import net.minecraft.core.HolderLookup
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.level.block.entity.BlockEntity

/**
 * The Advanced Processing Storage's tag index, kept on a Nodeworks
 * [ProcessingStorageBlockEntity] whose type is Advanced Nodes' (see
 * [AnBlockEntities.ADVANCED_PROCESSING_STORAGE]). It holds ordinary Processing Sets and
 * Advanced Processing Sets alike, and Nodeworks discovers both as ordinary recipes: it is
 * a Processing Storage, so clusters, network walks and Broadcast Antennas treat it as one.
 * On top of that it keeps recipe id -> tag for its Advanced sets, which Advanced
 * Multi-Processing Handlers resolve their tag against.
 */
class AdvancedStorage private constructor(val entity: ProcessingStorageBlockEntity) {

    /** One slot's indexed entry and what it was read from. Components are immutable, an
     *  edit sets a new value, so identity tells when to read again. */
    private class Indexed(val stack: ItemStack, val data: CustomData?, val registries: HolderLookup.Provider, val copy: TagResolution.Copy?)

    private val index = arrayOfNulls<Indexed>(ProcessingStorageBlockEntity.TOTAL_SLOTS)

    /** Recipe id and tag of every tagged Advanced Processing Set in this block. */
    fun tagIndex(): List<TagResolution.Copy> {
        val registries = entity.level?.registryAccess() ?: return emptyList()
        val out = ArrayList<TagResolution.Copy>()
        for (slot in 0 until ProcessingStorageBlockEntity.TOTAL_SLOTS) {
            val stack = entity.getItem(slot)
            if (stack.isEmpty || !AdvancedProcessingSet.isAdvanced(stack)) {
                index[slot] = null
                continue
            }
            val data = stack.get(DataComponents.CUSTOM_DATA)
            val hit = index[slot]
            val copy = if (hit != null && hit.stack === stack && hit.data === data && hit.registries === registries) hit.copy else {
                val tag = AdvancedProcessingSet.getRecipeTag(stack)
                val read = if (tag.isEmpty() || !ProcessingSet.hasOutputs(stack)) null
                else TagResolution.Copy(ProcessingSet.computeRecipeId(stack, registries), tag)
                index[slot] = Indexed(stack, data, registries, read)
                read
            }
            copy?.let(out::add)
        }
        return out
    }

    companion object {
        /** The Advanced state of [entity], null when it is not an Advanced Processing Storage. */
        @JvmStatic
        fun of(entity: BlockEntity?): AdvancedStorage? {
            if (entity !is ProcessingStorageBlockEntity || !AnBlockEntities.isAdvancedStorage(entity.type)) return null
            val holder = entity as AdvancedStateHolder
            (holder.advancedNodesState as? AdvancedStorage)?.let { return it }
            return AdvancedStorage(entity).also { holder.advancedNodesState = it }
        }

        /** A set in an Advanced Processing Storage came, went or changed. */
        @JvmStatic
        fun changed(entity: BlockEntity) {
            if (AnBlockEntities.isAdvancedStorage(entity.type)) AdvancedHandlerTracker.markDirty()
        }
    }
}
