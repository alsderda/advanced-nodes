package alsderda.advancednodes.craft

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.registry.AnBlocks
import damien.nodeworks.registry.ModBlocks
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.CraftingRecipe
import net.minecraft.world.item.crafting.Ingredient
import net.minecraft.world.item.crafting.Recipe
import net.minecraft.world.item.crafting.RecipeHolder
import net.minecraft.world.item.crafting.RecipeMap
import net.minecraft.world.item.crafting.ShapedRecipe
import net.minecraft.world.item.crafting.ShapedRecipePattern

/**
 * The recipes of the [BufferTier]s as the data packs have them go through every tier. This leaves out those that are
 * turned off and makes the next one from the tier below. A condition in the recipe can't do it: recipes load before
 * the server config.
 */
object BufferRecipes {
    private val ids = BufferTier.entries.associateBy { it.id }

    @JvmStatic
    fun adapt(recipes: RecipeMap): RecipeMap = RecipeMap.create(recipes.values().mapNotNull(::adapt))

    private fun adapt(holder: RecipeHolder<*>): RecipeHolder<*>? {
        val id = holder.id().identifier()
        val tier = ids[id.path].takeIf { id.namespace == AdvancedNodes.MOD_ID } ?: return holder
        if (!tier.enabled) return null
        val previous = BufferTier.entries.getOrNull(tier.ordinal - 1) ?: return holder
        if (previous.enabled) return holder

        // Leave data pack replacements alone unless they use the same upgrade pattern.
        val recipe = holder.value()
        if (recipe !is ShapedRecipe || recipe.javaClass != ShapedRecipe::class.java || recipe.width != 3 || recipe.height != 3) return holder
        val slots = recipe.pattern.ingredients()
        val material = slots.first().orElse(null) ?: return holder
        if (slots[4].orElse(null) != Ingredient.of(AnBlocks.CRAFTING_BUFFERS.getValue(previous))) return holder
        if (slots.indices.any { it != 4 && slots[it].orElse(null) != material }) return holder
        val result = recipe.assemble(CraftingInput.EMPTY)
        if (BufferTier.of(result.item) != tier) return holder

        val base = tier.below?.let(AnBlocks.CRAFTING_BUFFERS::getValue) ?: ModBlocks.CRAFTING_STORAGE
        return RecipeHolder(
            holder.id(),
            ShapedRecipe(
                Recipe.CommonInfo(recipe.showNotification()), CraftingRecipe.CraftingBookInfo(recipe.category(), recipe.group()),
                ShapedRecipePattern.of(mapOf('M' to material, 'B' to Ingredient.of(base)), "MMM", "MBM", "MMM"),
                ItemStackTemplate.fromNonEmptyStack(result),
            ),
        )
    }
}
