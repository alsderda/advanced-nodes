package alsderda.advancednodes.client

import alsderda.advancednodes.card.CraftingCardMenu
import alsderda.advancednodes.card.CraftingCardOpenData
import alsderda.advancednodes.card.CraftingCardSettings
import alsderda.advancednodes.network.SetCraftingCardPayload
import damien.nodeworks.compat.drawString
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderItem
import damien.nodeworks.compat.renderItemDecorations
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.FacePickerWidget
import damien.nodeworks.screen.widget.RecipeGridRenderer
import damien.nodeworks.screen.widget.RelDir
import damien.nodeworks.script.RecipeIngredient
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory

/**
 * Settings of a Crafting Card: a list of the network's Processing Sets to tick. The Advanced
 * card can switch the list to recipe tags, and has a side of the block to pick for each direction and the Parallel toggle.
 */
class CraftingCardScreen(menu: CraftingCardMenu, inventory: Inventory, title: Component) :
    AnScreen<CraftingCardMenu>(menu, inventory, title, WIDTH, if (menu.data.advanced) LIST_Y + ADVANCED_H + LIST_H + STATUS_H else LIST_Y + LIST_H + STATUS_H) {

    companion object {
        private const val WIDTH = 196
        private const val PAD = 7
        private const val INNER = WIDTH - 2 * PAD
        private const val TOP = 24
        /** Space the Advanced card's three rows take above the search box. */
        private const val ADVANCED_H = 58
        private const val PARALLEL_Y = TOP + 39
        private const val LIST_Y = TOP + 18
        private const val ROW_H = 20
        private const val ROWS = 6
        private const val LIST_H = ROWS * ROW_H
        private const val STATUS_H = 18
        private const val CHECK = 12
        /** Item icons a row has room for before and after the arrow. */
        private const val INPUTS = 5
        private const val OUTPUTS = 2
    }

    private class Row(val name: String, val recipe: CraftingCardOpenData.Recipe?, val search: String)

    private val advanced = menu.data.advanced
    private var settings = menu.data.settings
    private var search = ""
    private val list = ScrollPane(ROW_H)
    override val panes = listOf(list)

    private val recipes: List<Row> = run {
        val known = menu.data.recipes.map { r ->
            Row(r.set.name, r, ((r.set.outputs + r.set.inputs).map { it.stack.hoverName.string } + r.tag).joinToString("\n").lowercase())
        }.sortedBy { it.recipe!!.set.outputs.firstOrNull()?.stack?.hoverName?.string.orEmpty().lowercase() }
        val missing = settings.recipes.filter { name -> known.none { it.name == name } }.map { Row(it, null, "") }
        missing + known
    }
    private var shown: List<Row> = recipes
    private var tags = menu.data.tags

    private val listY get() = LIST_Y + if (advanced) ADVANCED_H else 0

    private fun change(next: CraftingCardSettings) {
        if (next == settings) return
        settings = next
        PlatformServices.clientNetworking.sendToServer(SetCraftingCardPayload(menu.containerId, settings))
    }

    override fun build() {
        if (advanced) {
            val half = (INNER - 2) / 2
            for ((i, tagMode) in listOf(false, true).withIndex()) {
                add(ChoiceButton(leftPos + PAD + i * (half + 2), topPos + TOP, half, 16, if (tagMode) "By tag" else "By recipe", settings.tagMode == tagMode) {
                    change(settings.copy(tagMode = tagMode))
                    list.first = 0
                    rebuildWidgets()
                }) {
                    if (tagMode) listOf("By tag", "Handles every recipe with one tag") else listOf("By recipe", "Handles the recipes ticked below")
                }
            }
            face(PAD + 48, settings.insertFace, "Inputs go in") { change(settings.copy(insertFace = it)) }
            face(PAD + INNER / 2 + 54, settings.extractFace, "Outputs come out") { change(settings.copy(extractFace = it)) }
            // The same control as on Nodeworks' Multi-Processing Handler.
            add(ToggleButton(leftPos + PAD + 48, topPos + PARALLEL_Y, "Parallel", settings.parallel) { change(settings.copy(parallel = it)) }) {
                listOf("Parallel: ${if (settings.parallel) "on" else "off"}", if (settings.parallel) "Several recipes may run in the machine at once" else "One recipe at a time, other crafts wait or run elsewhere")
            }
        }
        textField(PAD, listY - 18, INNER, "Search", search) {
            search = it
            filter()
        }
        list.place(leftPos + PAD, topPos + listY, INNER, ROWS)
        filter()
    }

    private fun face(x: Int, chosen: RelDir?, what: String, pick: (RelDir?) -> Unit) {
        var now = chosen
        add(FacePickerWidget(leftPos + x, topPos + TOP + 20, chosen) { now = it; pick(it) }) {
            listOf("$what: ${now?.displayName ?: "the side the card touches"}", "Click to change")
        }
    }

    private fun filter() {
        val words = search.lowercase().trim()
        shown = recipes.filter { words.isEmpty() || words in it.search }
        tags = menu.data.tags.filter { words in it.tag }
        list.rows = if (settings.tagMode) tags.size else shown.size
    }

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (advanced) {
            label(graphics, "Parallel", PAD + 1, PARALLEL_Y + 5)
            label(graphics, "Insert", PAD + 1, TOP + 25)
            label(graphics, "Extract", PAD + INNER / 2 + 1, TOP + 25)
        }
        NineSlice.PANEL_INSET.draw(graphics, list.x - 1, list.y - 1, list.w + 2, list.h + 2)
        val hovered = list.rowAt(mouseX, mouseY)
        list.forEachShown { i, y ->
            (if (i % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).draw(graphics, list.x, y, list.w, ROW_H)
            if (settings.tagMode) drawTag(graphics, i, y, i == hovered) else drawRecipe(graphics, i, y, i == hovered, mouseX)
        }
        if (list.rows == 0) {
            val text = when {
                search.isNotBlank() -> "No matches"
                settings.tagMode -> "No tagged Processing Sets"
                else -> "No Processing Sets on the network"
            }
            graphics.drawString(font, text, list.x + (list.w - font.width(text)) / 2, list.y + list.h / 2 - 4, LABEL_GRAY)
        }
        list.drawBar(graphics, mouseX, mouseY)
        val problem = menu.data.problem
        val nothing = if (settings.tagMode) settings.tag.isEmpty() else settings.recipes.isEmpty()
        val (text, color) = when {
            problem.isNotEmpty() -> problem to PROBLEM
            nothing -> "Handles nothing yet" to LABEL_GRAY
            settings.tagMode -> "Tag: ${settings.tag}" to LABEL_GRAY
            else -> "Recipes: ${settings.recipes.size} of ${CraftingCardSettings.MAX_RECIPES}" to LABEL_GRAY
        }
        val y = listY + LIST_H + 5
        label(graphics, fit(text, INNER - 2), PAD + 1, y, color)
        if (problem.isNotEmpty() && mouseY in topPos + y - 2..topPos + y + 10) tooltip(problem.chunked(60))
    }

    private fun check(graphics: GuiGraphicsExtractor, y: Int, on: Boolean) {
        NineSlice.SLOT.draw(graphics, list.x + 3, y + 4, CHECK, CHECK)
        if (on) Icons.CHECKMARK.draw(graphics, list.x + 4, y + 5, CHECK - 2)
    }

    private fun shade(graphics: GuiGraphicsExtractor, y: Int, blocked: Boolean, hovered: Boolean) {
        if (blocked) graphics.fill(list.x, y, list.x + list.w, y + ROW_H, 0x90000000.toInt())
        else if (hovered) graphics.fill(list.x, y, list.x + list.w, y + ROW_H, 0x22FFFFFF)
    }

    /** Taken by something else, and not ticked here. A ticked one can always be unticked. */
    private fun blocked(row: Row) = row.recipe != null && row.recipe.claimedBy.isNotEmpty() && row.name !in settings.recipes

    private fun drawRecipe(graphics: GuiGraphicsExtractor, i: Int, y: Int, hovered: Boolean, mouseX: Int) {
        val row = shown[i]
        check(graphics, y, row.name in settings.recipes)
        val x = list.x + 3 + CHECK + 3
        if (row.recipe == null) {
            graphics.drawString(font, "No longer on the network", x, y + 6, PROBLEM)
            if (hovered) tooltip(listOf("Missing recipe", "Its Processing Set was taken out. Click to forget it."))
            shade(graphics, y, false, hovered)
            return
        }
        val set = row.recipe.set
        icons(graphics, set.inputs, x, y, INPUTS)
        Icons.ARROW_RIGHT.draw(graphics, x + INPUTS * 18 + 1, y + 2)
        icons(graphics, set.outputs, x + INPUTS * 18 + 18, y, OUTPUTS)
        shade(graphics, y, blocked(row), hovered)
        if (!hovered) return
        fun line(it: RecipeIngredient) = "${it.count} × ${RecipeGridRenderer.shownStack(it).hoverName.string}"
        tooltip(set.outputs.map(::line) + "from" + set.inputs.map(::line) + listOfNotNull(
            row.recipe.tag.takeIf { it.isNotEmpty() }?.let { "Tag: $it" },
            row.recipe.claimedBy.takeIf { it.isNotEmpty() }?.let { "Already handled by $it" },
        ))
    }

    private fun icons(graphics: GuiGraphicsExtractor, items: List<RecipeIngredient>, x: Int, y: Int, room: Int) {
        val fits = if (items.size > room) room - 1 else items.size
        for (i in 0 until fits) {
            val stack = RecipeGridRenderer.shownStack(items[i]).copyWithCount(items[i].count.coerceAtLeast(1))
            graphics.renderItem(stack, x + i * 18, y + 2)
            graphics.renderItemDecorations(font, stack, x + i * 18, y + 2)
        }
        if (items.size > room) graphics.drawString(font, "+${items.size - fits}", x + fits * 18 + 2, y + 6, LABEL_GRAY)
    }

    private fun drawTag(graphics: GuiGraphicsExtractor, i: Int, y: Int, hovered: Boolean) {
        val tag = tags[i]
        check(graphics, y, tag.tag == settings.tag)
        val icons = tag.icons.take(3)
        val iconsX = list.x + list.w - 2 - icons.size * 17
        icons.forEachIndexed { n, stack -> graphics.renderItem(stack, iconsX + n * 17, y + 2) }
        val x = list.x + 3 + CHECK + 4
        graphics.drawString(font, fit(tag.tag, iconsX - 4 - x), x, y + 6, WHITE)
        shade(graphics, y, tag.claimedBy.isNotEmpty() && tag.tag != settings.tag, hovered)
        if (hovered) tooltip(listOfNotNull(tag.tag, "Recipes: ${tag.setCount}", tag.claimedBy.takeIf { it.isNotEmpty() }?.let { "Already handled by $it" }))
    }

    override fun panelClicked(event: MouseButtonEvent): Boolean {
        val i = list.rowAt(event.mouseX.toInt(), event.mouseY.toInt()) ?: return false
        if (settings.tagMode) {
            val tag = tags[i]
            if (tag.tag == settings.tag) change(settings.copy(tag = ""))
            else if (tag.claimedBy.isEmpty()) change(settings.copy(tag = tag.tag))
            else return true
        } else {
            val row = shown[i]
            if (row.name in settings.recipes) change(settings.copy(recipes = settings.recipes - row.name))
            else if (!blocked(row) && settings.recipes.size < CraftingCardSettings.MAX_RECIPES) change(settings.copy(recipes = settings.recipes + row.name))
            else return true
        }
        click()
        return true
    }
}
