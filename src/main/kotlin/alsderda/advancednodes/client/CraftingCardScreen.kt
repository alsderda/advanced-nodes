package alsderda.advancednodes.client

import alsderda.advancednodes.card.CraftingCardMenu
import alsderda.advancednodes.card.CraftingCardOpenData
import alsderda.advancednodes.card.CraftingCardSettings
import alsderda.advancednodes.network.SetCraftingCardPayload
import alsderda.advancednodes.text
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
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
    CardScreen<CraftingCardMenu>(menu, inventory, title, WIDTH, if (menu.data.advanced) LIST_Y + ADVANCED_H + LIST_H + STATUS_H else LIST_Y + LIST_H + STATUS_H, menu.data.name) {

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
            Row(r.set.name, r, ((r.set.outputs + r.set.inputs).map { it.displayName } + r.tag).joinToString("\n").lowercase())
        }.sortedBy { it.recipe!!.set.outputs.firstOrNull()?.displayName.orEmpty().lowercase() }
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
                add(ChoiceButton(leftPos + PAD + i * (half + 2), topPos + TOP, half, 16, tr(if (tagMode) "crafting_card.by_tag" else "crafting_card.by_recipe"), settings.tagMode == tagMode) {
                    change(settings.copy(tagMode = tagMode))
                    list.first = 0
                    rebuildWidgets()
                }) {
                    trLines(if (tagMode) "crafting_card.by_tag.tip" else "crafting_card.by_recipe.tip")
                }
            }
            face(PAD + 48, settings.insertFace, "crafting_card.insert") { change(settings.copy(insertFace = it)) }
            face(PAD + INNER / 2 + 54, settings.extractFace, "crafting_card.extract") { change(settings.copy(extractFace = it)) }
            // The same control as on Nodeworks' Multi-Processing Handler.
            add(ToggleButton(leftPos + PAD + 48, topPos + PARALLEL_Y, tr("parallel"), settings.parallel) { change(settings.copy(parallel = it)) }) {
                trLines(if (settings.parallel) "crafting_card.parallel.on.tip" else "crafting_card.parallel.off.tip")
            }
        }
        textField(PAD, listY - 18, INNER, tr("search"), search) {
            search = it
            filter()
        }
        list.place(leftPos + PAD, topPos + listY, INNER, ROWS)
        filter()
    }

    private fun face(x: Int, chosen: RelDir?, key: String, pick: (RelDir?) -> Unit) {
        var now = chosen
        add(FacePickerWidget(leftPos + x, topPos + TOP + 20, chosen) { now = it; pick(it) }) {
            trLines("$key.tip", now?.displayName ?: text("crafting_card.touched_side"))
        }
    }

    private fun filter() {
        val words = search.lowercase().trim()
        val offered = menu.data.offered(settings.recipes).mapTo(HashSet()) { it.set.name }
        // One no longer on the network goes too once it is unticked.
        shown = recipes.filter { (it.name in offered || (it.recipe == null && it.name in settings.recipes)) && (words.isEmpty() || words in it.search) }
        tags = menu.data.tags.filter { (it.claimedBy.isEmpty() || it.tag == settings.tag) && words in it.tag }
        list.rows = if (settings.tagMode) tags.size else shown.size
    }

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (advanced) {
            label(graphics, tr("parallel"), PAD + 1, PARALLEL_Y + 5)
            label(graphics, tr("crafting_card.insert"), PAD + 1, TOP + 25)
            label(graphics, tr("crafting_card.extract"), PAD + INNER / 2 + 1, TOP + 25)
        }
        NineSlice.PANEL_INSET.draw(graphics, list.x - 1, list.y - 1, list.w + 2, list.h + 2)
        val hovered = list.rowAt(mouseX, mouseY)
        list.forEachShown { i, y ->
            (if (i % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).draw(graphics, list.x, y, list.w, ROW_H)
            if (settings.tagMode) drawTag(graphics, i, y, i == hovered) else drawRecipe(graphics, i, y, i == hovered, mouseX)
        }
        if (list.rows == 0) {
            val lines = when {
                !menu.data.network -> trLines("crafting_card.no_network_near")
                search.isNotBlank() -> trLines("no_matches")
                if (settings.tagMode) menu.data.tags.isNotEmpty() else recipes.isNotEmpty() -> trLines("all_handled")
                else -> trLines(if (settings.tagMode) "crafting_card.no_tags" else "crafting_card.no_sets")
            }
            lines.forEachIndexed { i, line ->
                graphics.drawString(font, line, list.x + (list.w - font.width(line)) / 2, list.y + (list.h - lines.size * 11) / 2 + 1 + i * 11, LABEL_GRAY)
            }
        }
        list.drawBar(graphics, mouseX, mouseY)
        val problem = menu.data.problem
        val nothing = if (settings.tagMode) settings.tag.isEmpty() else settings.recipes.isEmpty()
        val (text, color) = when {
            problem != null -> problem.title.string to PROBLEM
            nothing -> tr("crafting_card.handles_nothing") to LABEL_GRAY
            settings.tagMode -> tr("crafting_card.tag", settings.tag) to LABEL_GRAY
            else -> tr("crafting_card.recipes", settings.recipes.size, CraftingCardSettings.maxRecipes(advanced)) to LABEL_GRAY
        }
        val y = listY + LIST_H + 5
        label(graphics, fit(text, INNER - 2), PAD + 1, y, color)
        if (problem != null && mouseY in topPos + y - 2..topPos + y + 10) tooltip(problem.lines())
    }

    private fun check(graphics: GuiGraphicsExtractor, y: Int, on: Boolean) {
        NineSlice.SLOT.draw(graphics, list.x + 3, y + 4, CHECK, CHECK)
        if (on) Icons.CHECKMARK.draw(graphics, list.x + 4, y + 5, CHECK - 2)
    }

    private fun shade(graphics: GuiGraphicsExtractor, y: Int, blocked: Boolean, hovered: Boolean) {
        if (blocked) graphics.fill(list.x, y, list.x + list.w, y + ROW_H, 0x90000000.toInt())
        else if (hovered) graphics.fill(list.x, y, list.x + list.w, y + ROW_H, 0x22FFFFFF)
    }

    private fun drawRecipe(graphics: GuiGraphicsExtractor, i: Int, y: Int, hovered: Boolean, mouseX: Int) {
        val row = shown[i]
        check(graphics, y, row.name in settings.recipes)
        val x = list.x + 3 + CHECK + 3
        if (row.recipe == null) {
            graphics.drawString(font, tr(if (menu.data.inHand) "crafting_card.elsewhere" else "crafting_card.missing"), x, y + 6, if (menu.data.inHand) LABEL_GRAY else PROBLEM)
            if (hovered) tooltip(trLines(if (menu.data.inHand) "crafting_card.elsewhere.tip" else "crafting_card.missing.tip"))
            shade(graphics, y, false, hovered)
            return
        }
        val set = row.recipe.set
        icons(graphics, set.inputs, x, y, INPUTS)
        Icons.ARROW_RIGHT.draw(graphics, x + INPUTS * 18 + 1, y + 2)
        icons(graphics, set.outputs, x + INPUTS * 18 + 18, y, OUTPUTS)
        shade(graphics, y, row.recipe.claimedBy.isNotEmpty(), hovered)
        if (!hovered) return
        fun line(it: RecipeIngredient) = IngredientIcons.line(it).string
        tooltip(set.outputs.map(::line) + tr("crafting_card.made_from") + set.inputs.map(::line) + listOfNotNull(
            row.recipe.tag.takeIf { it.isNotEmpty() }?.let { tr("crafting_card.tag", it) },
            row.recipe.claimedBy.takeIf { it.isNotEmpty() }?.let { tr("crafting_card.handled_by", it) },
        ))
    }

    private fun icons(graphics: GuiGraphicsExtractor, items: List<RecipeIngredient>, x: Int, y: Int, room: Int) {
        val fits = if (items.size > room) room - 1 else items.size
        for (i in 0 until fits) {
            IngredientIcons.drawWithCount(graphics, font, items[i], x + i * 18, y + 2)
        }
        if (items.size > room) graphics.drawString(font, "+${items.size - fits}", x + fits * 18 + 2, y + 6, LABEL_GRAY)
    }

    private fun drawTag(graphics: GuiGraphicsExtractor, i: Int, y: Int, hovered: Boolean) {
        val tag = tags[i]
        check(graphics, y, tag.tag == settings.tag)
        val icons = tag.icons.take(3)
        val iconsX = list.x + list.w - 2 - icons.size * 17
        icons.forEachIndexed { n, icon -> IngredientIcons.draw(graphics, icon, iconsX + n * 17, y + 2) }
        val x = list.x + 3 + CHECK + 4
        graphics.drawString(font, fit(tag.tag, iconsX - 4 - x), x, y + 6, WHITE)
        shade(graphics, y, tag.claimedBy.isNotEmpty(), hovered)
        if (hovered) tooltip(listOfNotNull(tag.tag, tr("crafting_card.tag_recipes", tag.setCount), tag.claimedBy.takeIf { it.isNotEmpty() }?.let { tr("crafting_card.handled_by", it) }))
    }

    override fun panelClicked(event: MouseButtonEvent): Boolean {
        val i = list.rowAt(event.mouseX.toInt(), event.mouseY.toInt()) ?: return false
        if (settings.tagMode) {
            val tag = tags[i]
            change(settings.copy(tag = if (tag.tag == settings.tag) "" else tag.tag))
        } else {
            val row = shown[i]
            if (row.name in settings.recipes) change(settings.copy(recipes = settings.recipes - row.name))
            else if (settings.recipes.size < CraftingCardSettings.maxRecipes(advanced)) change(settings.copy(recipes = settings.recipes + row.name))
            else return true
        }
        filter()
        click()
        return true
    }
}
