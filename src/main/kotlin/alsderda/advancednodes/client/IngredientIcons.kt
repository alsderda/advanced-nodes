package alsderda.advancednodes.client

import alsderda.advancednodes.text
import damien.nodeworks.compat.drawString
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
    /** A tag input shows its tag's members in turn. */
    fun draw(graphics: GuiGraphicsExtractor, ingredient: RecipeIngredient, x: Int, y: Int) {
        val shown = RecipeGridRenderer.shown(ingredient)
        shown.resource?.let { ResourceIcons.draw(graphics, it, x, y) } ?: graphics.renderItem(shown.stack, x, y)
    }

    fun drawWithCount(graphics: GuiGraphicsExtractor, font: Font, ingredient: RecipeIngredient, x: Int, y: Int, count: (Int) -> String = Int::toString) {
        draw(graphics, ingredient, x, y)
        val resource = ingredient.resource
        if (resource != null) ResourceIcons.drawAmount(graphics, font, resource, ingredient.count.toLong(), x, y)
        else graphics.renderItemDecorations(font, RecipeGridRenderer.shownStack(ingredient), x, y, if (ingredient.count > 1) count(ingredient.count) else null)
    }

    /** As many as there is [room] for, and how many more there are. */
    fun drawRow(graphics: GuiGraphicsExtractor, font: Font, items: List<RecipeIngredient>, x: Int, y: Int, room: Int) {
        val fits = if (items.size > room) room - 1 else items.size
        for (i in 0 until fits) drawWithCount(graphics, font, items[i], x + i * 18, y)
        if (items.size > room) graphics.drawString(font, "+${items.size - fits}", x + fits * 18 + 2, y + 4, AnScreen.LABEL_GRAY)
    }

    /** `64 × Stone`, `1500 mB × Water` */
    fun line(ingredient: RecipeIngredient): Component {
        val shown = RecipeGridRenderer.shown(ingredient)
        return text("count_of_item", shown.resource?.amountText(shown.count.toLong()) ?: shown.count, shown.resource?.name ?: shown.stack.hoverName)
    }
}
