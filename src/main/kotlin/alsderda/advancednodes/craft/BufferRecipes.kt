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
import java.util.Optional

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
        val recipe = holder.value()
        // Anything else is a modpack's own recipe.
        if (recipe !is ShapedRecipe || recipe.javaClass != ShapedRecipe::class.java) return holder
        return RecipeHolder(
            holder.id(),
            ShapedRecipe(
                Recipe.CommonInfo(recipe.showNotification()), CraftingRecipe.CraftingBookInfo(recipe.category(), recipe.group()),
                ShapedRecipePattern(recipe.width, recipe.height, recipe.pattern.ingredients().map { it.map(::adapt) }, Optional.empty()),
                ItemStackTemplate.fromNonEmptyStack(recipe.assemble(CraftingInput.EMPTY)),
            ),
        )
    }

    private fun adapt(ingredient: Ingredient): Ingredient {
        if (ingredient.isCustom) return ingredient
        val tier = ingredient.items().toList().singleOrNull()?.let { BufferTier.of(it.value()) } ?: return ingredient
        if (tier.enabled) return ingredient
        return Ingredient.of(tier.below?.let(AnBlocks.CRAFTING_BUFFERS::getValue) ?: ModBlocks.CRAFTING_STORAGE)
    }
}
