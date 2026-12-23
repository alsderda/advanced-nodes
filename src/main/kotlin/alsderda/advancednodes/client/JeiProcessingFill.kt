package alsderda.advancednodes.client

import damien.nodeworks.integration.jei.ChanceOutputs
import damien.nodeworks.resource.ResourceTypes
import damien.nodeworks.script.RecipeIngredient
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
        val inputs = slots.getSlotViews(RecipeIngredientRole.INPUT).map(::ghostOf)
        val outputs = slots.getSlotViews(RecipeIngredientRole.OUTPUT).map(::ghostOf)
        AdvancedTerminalClient.layOut(inputs, outputs, ChanceOutputs.detect(recipe, outputs.map { it.stack }))
    }

    /** Whether there is anything the Processing tab could take. */
    @JvmStatic
    fun usable(slots: IRecipeSlotsView): Boolean =
        slots.getSlotViews(RecipeIngredientRole.OUTPUT).any { !ghostOf(it).isEmpty }

    private fun ghostOf(view: IRecipeSlotView): RecipeIngredient =
        view.displayedIngredient.orElse(null)?.ingredient?.let(::ghostOf) ?: GhostSlots.EMPTY

    /** What JEI's [ingredient] is in a recipe, null for a kind recipes can't use. */
    fun ghostOf(ingredient: Any): RecipeIngredient? {
        if (ingredient is ItemStack) return GhostSlots.of(ingredient)
        val (resource, amount) = ResourceTypes.ofIngredient(ingredient) ?: return null
        return GhostSlots.of(resource, amount)
    }
}

/** Tells JEI that a screen can't take a recipe. */
object NoTransfer : IRecipeTransferError {
    override fun getType(): IRecipeTransferError.Type = IRecipeTransferError.Type.INTERNAL
}
