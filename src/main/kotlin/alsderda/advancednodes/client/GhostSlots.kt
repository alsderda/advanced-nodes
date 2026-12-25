package alsderda.advancednodes.client

import alsderda.advancednodes.terminal.EncodeRules
import damien.nodeworks.resource.Resource
import damien.nodeworks.resource.ResourceTypes
import damien.nodeworks.script.RecipeIngredient
import net.minecraft.world.item.ItemStack

/** How a ghost slot (a slot that shows an item or fluid without holding one) reacts to clicks.
 *  Its count is an amount in mB for a fluid. */
object GhostSlots {
    val EMPTY = RecipeIngredient(ItemStack.EMPTY, 0)

    fun of(stack: ItemStack, count: Int = stack.count): RecipeIngredient =
        if (stack.isEmpty || count <= 0) EMPTY else RecipeIngredient(stack.copyWithCount(1), count.coerceAtMost(EncodeRules.MAX_COUNT))

    fun of(resource: Resource, amount: Long): RecipeIngredient =
        if (amount <= 0L) EMPTY else RecipeIngredient.of(resource, amount.coerceAtMost(EncodeRules.MAX_COUNT.toLong()).toInt())

    private fun RecipeIngredient.with(count: Int): RecipeIngredient =
        if (count <= 0) EMPTY else copy(count = count.coerceAtMost(EncodeRules.MAX_COUNT))

    private fun same(a: RecipeIngredient, b: RecipeIngredient) =
        !a.isEmpty && a.resource == b.resource && ItemStack.isSameItemSameComponents(a.stack, b.stack)

    /** A right-click with a filled bucket enters what is in it. */
    fun click(current: RecipeIngredient, carried: ItemStack, right: Boolean): RecipeIngredient {
        if (carried.isEmpty) return if (right) current.with(current.count - bucketOrOne(current)) else EMPTY
        if (!right) return of(carried)
        val (resource, amount) = ResourceTypes.heldBy(carried) ?: return drop(current, of(carried, 1))
        return drop(current, of(resource, amount))
    }

    /** [dropped] replaces what is there, or adds to it when it is the same. */
    fun drop(current: RecipeIngredient, dropped: RecipeIngredient): RecipeIngredient =
        if (same(current, dropped)) current.with(current.count + dropped.count) else dropped

    private fun bucketOrOne(ingredient: RecipeIngredient): Int = ingredient.resource?.type?.amountPerPoint?.toInt() ?: 1

    /** [entries] as they are when they fit [slots] slots, equal ones merged and gaps closed
     *  when they don't. Anything past [max] is left out. */
    fun fit(entries: List<RecipeIngredient>, slots: Int, max: Int = slots): List<RecipeIngredient> {
        if (entries.size <= slots) return entries
        val merged = ArrayList<RecipeIngredient>()
        for (entry in entries) {
            if (entry.isEmpty) continue
            val i = merged.indexOfFirst { same(it, entry) && it.tag == entry.tag }
            if (i < 0) merged += entry else merged[i] = drop(merged[i], entry)
        }
        return merged.take(max)
    }

    /** To the next whole [step] up or down. */
    fun scroll(current: RecipeIngredient, up: Boolean, step: Int = 1): RecipeIngredient =
        if (current.isEmpty) current
        else current.with(if (up) (current.count / step + 1) * step else (current.count - 1) / step * step)
}
