package alsderda.advancednodes.client

import alsderda.advancednodes.terminal.EncodeRules
import net.minecraft.world.item.ItemStack

/** How a ghost slot (a slot that shows an item without holding one) reacts to clicks. */
object GhostSlots {
    fun click(current: ItemStack, carried: ItemStack, right: Boolean): ItemStack = when {
        carried.isEmpty && !right -> ItemStack.EMPTY
        carried.isEmpty -> if (current.count <= 1) ItemStack.EMPTY else current.copyWithCount(current.count - 1)
        right && ItemStack.isSameItemSameComponents(current, carried) ->
            current.copyWithCount((current.count + 1).coerceAtMost(EncodeRules.MAX_COUNT))
        right -> carried.copyWithCount(1)
        else -> carried.copyWithCount(carried.count.coerceIn(1, EncodeRules.MAX_COUNT))
    }

    /** [stacks] as they are when they fit [slots] slots, equal ones merged and gaps closed
     *  when they don't. Anything past [max] is left out. */
    fun fit(stacks: List<ItemStack>, slots: Int, max: Int = slots): List<ItemStack> {
        if (stacks.size <= slots) return stacks
        val merged = ArrayList<ItemStack>()
        for (stack in stacks) {
            if (stack.isEmpty) continue
            val i = merged.indexOfFirst { ItemStack.isSameItemSameComponents(it, stack) }
            if (i < 0) merged += stack.copy()
            else merged[i] = merged[i].copyWithCount((merged[i].count + stack.count).coerceAtMost(EncodeRules.MAX_COUNT))
        }
        return merged.take(max)
    }

    fun scroll(current: ItemStack, delta: Int): ItemStack {
        if (current.isEmpty) return current
        val next = current.count + delta
        return if (next <= 0) ItemStack.EMPTY else current.copyWithCount(next.coerceAtMost(EncodeRules.MAX_COUNT))
    }
}
