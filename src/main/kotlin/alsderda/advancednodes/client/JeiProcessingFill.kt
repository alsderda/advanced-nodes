package alsderda.advancednodes.client

import alsderda.advancednodes.mixin.JeiTagAccessor
import alsderda.advancednodes.network.AnnounceRecipePayload
import damien.nodeworks.integration.jei.ChanceOutputs
import damien.nodeworks.integration.jei.ProcessingSetTransferHandler
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.resource.ResourceTypes
import damien.nodeworks.script.RecipeIngredient
import mezz.jei.api.gui.ingredient.IRecipeSlotView
import mezz.jei.api.gui.ingredient.IRecipeSlotsView
import mezz.jei.api.recipe.RecipeIngredientRole
import mezz.jei.api.recipe.transfer.IRecipeTransferError
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.RecipeHolder

/** Reads a recipe JEI shows into the Advanced Terminal's Processing tab. Only loaded from
 *  the Mixins on Nodeworks' JEI handlers, so never without JEI. */
object JeiProcessingFill {
    @JvmStatic
    fun fill(recipe: Any?, slots: IRecipeSlotsView) {
        val inputs = slots.getSlotViews(RecipeIngredientRole.INPUT).map { view -> ghostOf(view).let { it.copy(tag = tagOf(view, it)) } }
        val outputs = slots.getSlotViews(RecipeIngredientRole.OUTPUT).map(::ghostOf)
        AdvancedTerminalClient.layOut(inputs, outputs, ChanceOutputs.detect(recipe, outputs.map { it.stack }))
    }

    private val nodeworks = JeiTagAccessor::class.java.cast(ProcessingSetTransferHandler())

    /** The tag of an input JEI shows several items for, found as for Nodeworks' own Processing Set editor. */
    private fun tagOf(view: IRecipeSlotView, input: RecipeIngredient): String? {
        val resource = input.resource ?: return nodeworks.advancedNodesTag(view, input.stack)
        return nodeworks.advancedNodesTag(view, resource)
    }

    /** Tells the server what JEI shows for a crafting recipe that is about to go into the crafting grid. */
    @JvmStatic
    fun announce(menu: InventoryTerminalMenu, recipe: RecipeHolder<*>, slots: IRecipeSlotsView) {
        if (!AdvancedTerminalClient.isAdvanced(menu)) return
        val views = slots.getSlotViews(RecipeIngredientRole.INPUT)
        val shown = List(9) { (views.getOrNull(it)?.displayedIngredient?.orElse(null)?.ingredient as? ItemStack)?.copyWithCount(1) ?: ItemStack.EMPTY }
        PlatformServices.clientNetworking.sendToServer(AnnounceRecipePayload(menu.containerId, recipe.id().identifier(), shown))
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
