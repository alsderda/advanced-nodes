package alsderda.advancednodes.block

import alsderda.advancednodes.handler.AdvancedHandlerTracker
import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.tag.TagResolution
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.card.ProcessingSet
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.level.block.state.BlockState

/**
 * Processing Storage that also indexes recipe tags. It holds ordinary Processing Sets and
 * Advanced Processing Sets alike, and Nodeworks discovers both as ordinary recipes: it is
 * a Processing Storage, so clusters, network walks and Broadcast Antennas treat it as one.
 * On top of that it keeps recipe id -> tag for its Advanced sets, which Advanced
 * Multi-Processing Handlers resolve their tag against.
 */
class AdvancedProcessingStorageBlockEntity(
    pos: BlockPos,
    state: BlockState,
) : ProcessingStorageBlockEntity(AnBlockEntities.ADVANCED_PROCESSING_STORAGE, pos, state) {

    /** One slot's indexed entry and what it was read from. Components are immutable, an
     *  edit sets a new value, so identity tells when to read again. */
    private class Indexed(val stack: ItemStack, val data: CustomData?, val registries: HolderLookup.Provider, val copy: TagResolution.Copy?)

    private val index = arrayOfNulls<Indexed>(TOTAL_SLOTS)

    /** Recipe id and tag of every tagged Advanced Processing Set in this block. */
    fun tagIndex(): List<TagResolution.Copy> {
        val registries = level?.registryAccess() ?: return emptyList()
        val out = ArrayList<TagResolution.Copy>()
        for (slot in 0 until TOTAL_SLOTS) {
            val stack = getItem(slot)
            if (stack.isEmpty || stack.item !is AdvancedProcessingSet) {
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

    override fun setChanged() {
        super.setChanged()
        AdvancedHandlerTracker.markDirty()
    }
}
