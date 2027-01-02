package alsderda.advancednodes.client

import alsderda.advancednodes.mixin.JeiTagAccessor
import alsderda.advancednodes.network.AnnounceRecipePayload
import damien.nodeworks.integration.jei.ChanceOutputs
import damien.nodeworks.integration.jei.ProcessingSetTransferHandler
import damien.nodeworks.platform.CraftWarning
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.resource.ResourceTypes
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.screen.InventoryTerminalScreen
import damien.nodeworks.script.RecipeIngredient
import mezz.jei.api.gui.ingredient.IRecipeSlotView
import mezz.jei.api.gui.ingredient.IRecipeSlotsView
import mezz.jei.api.ingredients.ITypedIngredient
import mezz.jei.api.recipe.RecipeIngredientRole
import mezz.jei.api.recipe.transfer.IRecipeTransferError
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.RecipeHolder
import java.util.Optional
import java.util.stream.Stream

/** Reads JEI recipes into the Advanced Terminal and the editors of stored sets. Only loaded from
 *  the Mixins on Nodeworks' JEI handlers, so never without JEI. */
object JeiProcessingFill {
    @JvmStatic
    fun fill(menu: InventoryTerminalMenu, recipe: Any?, slots: IRecipeSlotsView) {
        val outputViews = slots.getSlotViews(RecipeIngredientRole.OUTPUT)
        val craftable = if (isLinked(slots)) null else craftableIn(menu)
        val inputs = slots.getSlotViews(RecipeIngredientRole.INPUT).map { view ->
            val input = ghostOf(preferred(view, craftable))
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

    /** JEI can cycle inputs and outputs together (e.g. smithing trims) but doesn't expose the links. */
    private fun isLinked(slots: IRecipeSlotsView) = slots.getSlotViews(RecipeIngredientRole.OUTPUT).any { it.allIngredientsList.size > 1 }

    private open class Shown(view: IRecipeSlotView, private val choice: ITypedIngredient<*>) : IRecipeSlotView by view {
        override fun getDisplayedIngredient(): Optional<ITypedIngredient<*>> = Optional.of(choice)
    }

    // Nodeworks probes the alternatives for Ctrl-click but sends the displayed ingredient for the fill.
    private class Preferred(view: IRecipeSlotView, private val choice: ITypedIngredient<*>) : Shown(view, choice) {
        override fun getItemStacks(): Stream<ItemStack> = Stream.of(choice.ingredient as ItemStack)
    }

    private fun craftableIn(menu: InventoryTerminalMenu): ((ItemStack) -> Boolean)? {
        val repo = InventoryTerminalScreen.activeScreen?.takeIf { it.menu === menu }?.repo ?: return null
        return { stack ->
            val info = repo.findCraftable(BuiltInRegistries.ITEM.getKey(stack.item).toString(), stack.componentsPatch)?.info
            info != null && info.craftWarning == CraftWarning.NONE && info.componentsPatch == stack.componentsPatch
        }
    }

    /** The first alternative of an input that is [craftable], null when JEI's own choice stays. */
    private fun choiceFor(view: IRecipeSlotView, craftable: ((ItemStack) -> Boolean)?): ITypedIngredient<*>? {
        if (craftable == null || view.allIngredientsList.size < 2 || view.displayedItemStack.isEmpty) return null
        return view.allIngredientsList.firstOrNull { (it?.ingredient as? ItemStack)?.let(craftable) == true }
    }

    private fun preferred(view: IRecipeSlotView, craftable: ((ItemStack) -> Boolean)?): IRecipeSlotView =
        choiceFor(view, craftable)?.let { Preferred(view, it) } ?: view

    private fun inputs(slots: IRecipeSlotsView, change: (IRecipeSlotView) -> IRecipeSlotView): IRecipeSlotsView {
        val views = slots.slotViews.map { if (it.role == RecipeIngredientRole.INPUT) change(it) else it }
        return IRecipeSlotsView { views }
    }

    @JvmStatic
    fun craftingSlots(menu: InventoryTerminalMenu, slots: IRecipeSlotsView): IRecipeSlotsView {
        val craftable = craftableIn(menu) ?: return slots
        return inputs(slots) { preferred(it, craftable) }
    }

    /** What an editor opened from a Recipe Manager is filled with. Its inputs keep all their
     *  alternatives, Nodeworks finds their tag by them. */
    @JvmStatic
    fun editorSlots(menu: AbstractContainerMenu, slots: IRecipeSlotsView): IRecipeSlotsView {
        val craftable = StoredSetClient.craftableIn(menu) ?: return slots
        if (isLinked(slots)) return slots
        return inputs(slots) { view -> choiceFor(view, craftable)?.let { Shown(view, it) } ?: view }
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
