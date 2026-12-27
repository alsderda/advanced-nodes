package alsderda.advancednodes.client

import alsderda.advancednodes.mixin.JeiTagAccessor
import alsderda.advancednodes.network.AnnounceRecipePayload
import damien.nodeworks.integration.jei.ChanceOutputs
import damien.nodeworks.integration.jei.ProcessingSetTransferHandler
import damien.nodeworks.platform.CraftWarning
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.resource.ResourceTypes
import damien.nodeworks.screen.InventoryRepo
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.screen.InventoryTerminalScreen
import damien.nodeworks.script.RecipeIngredient
import mezz.jei.api.gui.ingredient.IRecipeSlotView
import mezz.jei.api.gui.ingredient.IRecipeSlotsView
import mezz.jei.api.ingredients.ITypedIngredient
import mezz.jei.api.recipe.RecipeIngredientRole
import mezz.jei.api.recipe.transfer.IRecipeTransferError
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.RecipeHolder
import java.util.Optional
import java.util.stream.Stream

/** Reads JEI recipes into the Advanced Terminal. Only loaded from
 *  the Mixins on Nodeworks' JEI handlers, so never without JEI. */
object JeiProcessingFill {
    @JvmStatic
    fun fill(menu: InventoryTerminalMenu, recipe: Any?, slots: IRecipeSlotsView) {
        val outputViews = slots.getSlotViews(RecipeIngredientRole.OUTPUT)
        // JEI can cycle inputs and outputs together (e.g. smithing trims) but doesn't expose the links.
        val repo = if (outputViews.any { it.allIngredientsList.size > 1 }) null
            else InventoryTerminalScreen.activeScreen?.takeIf { it.menu === menu }?.repo
        val inputs = slots.getSlotViews(RecipeIngredientRole.INPUT).map { view ->
            val input = ghostOf(preferred(view, repo))
            input.copy(tag = tagOf(view, input))
        }
        val outputs = outputViews.map(::ghostOf)
        AdvancedTerminalClient.layOut(inputs, outputs, ChanceOutputs.detect(recipe, outputs.map { it.stack }))
    }

    private val nodeworks = JeiTagAccessor::class.java.cast(ProcessingSetTransferHandler())

    /** The tag of an input JEI shows several items for, found as for Nodeworks' own Processing Set editor. */
    private fun tagOf(view: IRecipeSlotView, input: RecipeIngredient): String? {
        val resource = input.resource ?: return nodeworks.advancedNodesTag(view, input.stack)
        return nodeworks.advancedNodesTag(view, resource)
    }

    // Nodeworks probes the alternatives for Ctrl-click but sends the displayed ingredient for the fill.
    private class Preferred(view: IRecipeSlotView, private val choice: ITypedIngredient<*>) : IRecipeSlotView by view {
        override fun getDisplayedIngredient(): Optional<ITypedIngredient<*>> = Optional.of(choice)
        override fun getItemStacks(): Stream<ItemStack> = Stream.of(choice.ingredient as ItemStack)
    }

    private fun preferred(view: IRecipeSlotView, repo: InventoryRepo?): IRecipeSlotView {
        if (repo == null || view.allIngredientsList.size < 2 || view.displayedItemStack.isEmpty) return view
        val choice = view.allIngredientsList.firstOrNull {
            val stack = it?.ingredient as? ItemStack ?: return@firstOrNull false
            val id = BuiltInRegistries.ITEM.getKey(stack.item).toString()
            val info = repo.findCraftable(id, stack.componentsPatch)?.info ?: return@firstOrNull false
            info.craftWarning == CraftWarning.NONE && info.componentsPatch == stack.componentsPatch
        } ?: return view
        return Preferred(view, choice)
    }

    @JvmStatic
    fun craftingSlots(menu: InventoryTerminalMenu, slots: IRecipeSlotsView): IRecipeSlotsView {
        val repo = InventoryTerminalScreen.activeScreen?.takeIf { it.menu === menu }?.repo ?: return slots
        val views = slots.slotViews.map { if (it.role == RecipeIngredientRole.INPUT) preferred(it, repo) else it }
        return IRecipeSlotsView { views }
    }

    /** Tells the server what JEI shows for a crafting recipe that is about to go into the crafting grid. */
    @JvmStatic
    fun announce(menu: InventoryTerminalMenu, recipe: RecipeHolder<*>, slots: IRecipeSlotsView) {
        val views = slots.getSlotViews(RecipeIngredientRole.INPUT)
        val shown = List(9) { (views.getOrNull(it)?.displayedIngredient?.orElse(null)?.ingredient as? ItemStack)?.copyWithCount(1) ?: ItemStack.EMPTY }
        val preferred = shown.indices.sumOf { if (views.getOrNull(it) is Preferred) 1 shl it else 0 }
        PlatformServices.clientNetworking.sendToServer(AnnounceRecipePayload(menu.containerId, recipe.id().identifier(), shown, preferred))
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
