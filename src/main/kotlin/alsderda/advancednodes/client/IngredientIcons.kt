package alsderda.advancednodes.client

import alsderda.advancednodes.text
import damien.nodeworks.compat.renderItem
import damien.nodeworks.compat.renderItemDecorations
import damien.nodeworks.resource.ResourceIcons
import damien.nodeworks.screen.widget.RecipeGridRenderer
import damien.nodeworks.script.RecipeIngredient
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component

/** Inputs and outputs of recipes in the add-on's own screens, items and fluids alike. */
object IngredientIcons {
    fun draw(graphics: GuiGraphicsExtractor, ingredient: RecipeIngredient, x: Int, y: Int) {
        val resource = ingredient.resource
        if (resource != null) ResourceIcons.draw(graphics, resource, x, y)
        else graphics.renderItem(RecipeGridRenderer.shownStack(ingredient), x, y)
    }

    fun drawWithCount(graphics: GuiGraphicsExtractor, font: Font, ingredient: RecipeIngredient, x: Int, y: Int, count: (Int) -> String = Int::toString) {
        draw(graphics, ingredient, x, y)
        val resource = ingredient.resource
        if (resource != null) ResourceIcons.drawAmount(graphics, font, resource, ingredient.count.toLong(), x, y)
        else graphics.renderItemDecorations(font, RecipeGridRenderer.shownStack(ingredient), x, y, if (ingredient.count > 1) count(ingredient.count) else null)
    }

    /** `64 × Stone`, `1500 mB × Water` */
    fun line(ingredient: RecipeIngredient): Component = text(
        "count_of_item",
        ingredient.resource?.amountText(ingredient.count.toLong()) ?: ingredient.count,
        ingredient.resource?.name ?: RecipeGridRenderer.shownStack(ingredient).hoverName,
    )
}
