package alsderda.advancednodes.terminal

import net.minecraft.core.component.DataComponentPatch
import net.minecraft.world.item.ItemStack

/** Drops item data a crafting recipe doesn't need, such as a log's name, as Nodeworks' own
 *  editor does: a slot saved with data only takes items with that very data. */
internal object NeededData {
    private const val MAX_LOOKUPS = 64

    fun of(grid: List<ItemStack>, output: ItemStack, craft: (List<ItemStack>) -> ItemStack): List<ItemStack> {
        val out = grid.toMutableList()
        var lookups = 0
        fun works(slot: Int, trial: ItemStack): Boolean {
            if (++lookups > MAX_LOOKUPS) return false
            val result = craft(out.toMutableList().also { it[slot] = trial })
            return result.count == output.count && ItemStack.isSameItemSameComponents(result, output)
        }
        for (slot in out.indices) {
            val stack = out[slot]
            if (stack.isEmpty || stack.componentsPatch.isEmpty) continue
            fun with(data: DataComponentPatch) = ItemStack(stack.item).also { it.applyComponents(data) }
            if (works(slot, with(DataComponentPatch.EMPTY))) {
                out[slot] = with(DataComponentPatch.EMPTY)
                continue
            }
            for (type in stack.componentsPatch.entrySet().map { it.key }) {
                val less = with(out[slot].componentsPatch.forget { it == type })
                if (works(slot, less)) out[slot] = less
            }
        }
        return out
    }
}
