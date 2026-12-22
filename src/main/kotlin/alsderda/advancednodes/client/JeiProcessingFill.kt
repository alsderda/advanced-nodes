package alsderda.advancednodes.client

import damien.nodeworks.integration.jei.ChanceOutputs
import mezz.jei.api.gui.ingredient.IRecipeSlotView
import mezz.jei.api.gui.ingredient.IRecipeSlotsView
import mezz.jei.api.recipe.RecipeIngredientRole
import mezz.jei.api.recipe.transfer.IRecipeTransferError
import net.minecraft.world.item.ItemStack

/** Reads a recipe JEI shows into the Advanced Terminal's Processing tab. Only loaded from
 *  the Mixins on Nodeworks' JEI handlers, so never without JEI. */
object JeiProcessingFill {
    @JvmStatic
    fun fill(recipe: Any?, slots: IRecipeSlotsView) {
        val inputs = slots.getSlotViews(RecipeIngredientRole.INPUT).map(::stackOf)
        val outputs = slots.getSlotViews(RecipeIngredientRole.OUTPUT).map(::stackOf)
        AdvancedTerminalClient.layOut(inputs, outputs, ChanceOutputs.detect(recipe, outputs))
    }

    /** Whether there is anything the Processing tab could take. */
    @JvmStatic
    fun usable(slots: IRecipeSlotsView): Boolean =
        slots.getSlotViews(RecipeIngredientRole.OUTPUT).any { !stackOf(it).isEmpty }

    private fun stackOf(view: IRecipeSlotView): ItemStack {
        val shown = view.displayedIngredient.orElse(null)?.ingredient as? ItemStack ?: return ItemStack.EMPTY
        return if (shown.isEmpty) ItemStack.EMPTY else shown.copyWithCount(shown.count.coerceAtLeast(1))
    }
}

/** Tells JEI that a screen can't take a recipe. */
object NoTransfer : IRecipeTransferError {
    override fun getType(): IRecipeTransferError.Type = IRecipeTransferError.Type.INTERNAL
}
