package alsderda.advancednodes.client

import alsderda.advancednodes.screen.AdvancedHandlerOpenData
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
import damien.nodeworks.compat.drawString
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.ProcessingHandlerOpenData
import damien.nodeworks.script.RecipeIngredient
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * The window of everything that handles recipes, the Crafting Cards and the Advanced Handlers: a list of the
 * network's Processing Sets to tick, a search box above it and what is picked below. With [modes] there are two
 * buttons at the top that switch the list between recipes and labels.
 */
class RecipePicker(private val screen: AnScreen<*>, private val target: Target, private val modes: Boolean) {

    /** What the recipes are picked for. */
    interface Target {
        /** Read each frame. */
        val picks: Picks
        val maxRecipes: Int
        /** False when the list is empty because there is no network to ask. */
        val hasNetwork: Boolean get() = true
        /** A picked recipe that isn't listed belongs to another network, rather than being gone. */
        val mayBeElsewhere: Boolean get() = false
        fun pickRecipe(name: String, on: Boolean)
        fun pickTag(tag: String, on: Boolean)
        fun setTagMode(on: Boolean)
    }

    /** [tag] is empty for none. */
    data class Picks(val tagMode: Boolean, val recipes: List<String>, val tag: String)

    /** A Processing Set on the network, who else handles it, and its tag. */
    class Recipe(val set: ProcessingHandlerOpenData.AvailableSet, val claimedBy: String, val tag: String) {
        val search = ((set.outputs + set.inputs).map { it.displayName } + tag).joinToString("\n").lowercase()
        val sortKey = set.outputs.firstOrNull()?.displayName.orEmpty().lowercase()
    }

    /** A line of the list. [recipe] is null for one that isn't on the network. */
    private class Row(val name: String, val recipe: Recipe?)

    private val font get() = Minecraft.getInstance().font
    private val list = ScrollPane(ROW_H)
    val panes = listOf(list)

    private var recipes: List<Recipe> = emptyList()
    private var allTags: List<AdvancedHandlerOpenData.TagEntry> = emptyList()
    private var shown: List<Row> = emptyList()
    private var tags: List<AdvancedHandlerOpenData.TagEntry> = emptyList()
    private var search = ""
    private var picks = target.picks
    /** These go first. Not what is picked now, or a row would jump away when it is clicked. */
    private val pickedAtOpen = picks.recipes.toHashSet()
    private var modeButtons: List<ChoiceButton> = emptyList()

    private val searchY = TOP + if (modes) MODES_H else 0
    private val listY = searchY + SEARCH_H
    private val statusY = listY + LIST_H + 5

    /** What the network has. */
    fun offer(recipes: List<Recipe>, tags: List<AdvancedHandlerOpenData.TagEntry>) {
        this.recipes = recipes.sortedWith(compareBy({ it.set.name !in pickedAtOpen }, { it.sortKey }, { it.set.name }))
        allTags = tags
        filter()
    }

    fun build() {
        if (modes) {
            val half = (INNER - 2) / 2
            modeButtons = listOf(false, true).mapIndexed { i, tagMode ->
                val key = if (tagMode) "recipe_picker.by_tag" else "recipe_picker.by_recipe"
                screen.add(ChoiceButton(screen.guiLeft + PAD + i * (half + 2), screen.guiTop + TOP, half, 16, tr(key), picks.tagMode == tagMode) {
                    if (picks.tagMode != tagMode) target.setTagMode(tagMode)
                }) { trLines("$key.tip") }
            }
        }
        screen.textField(PAD, searchY, INNER, tr("search"), search) {
            search = it
            filter()
        }
        list.place(screen.guiLeft + PAD, screen.guiTop + listY, INNER, ROWS)
    }

    private fun refresh() {
        val now = target.picks
        if (now == picks) return
        if (now.tagMode != picks.tagMode) list.first = 0
        picks = now
        modeButtons.forEachIndexed { i, button -> button.selected = now.tagMode == (i == 1) }
        filter()
    }

    private fun filter() {
        val words = search.lowercase().trim()
        val picked = picks.recipes.toHashSet()
        val known = recipes.mapTo(HashSet()) { it.set.name }
        // One that something else handles is left out: with hundreds of recipes those would bury the ones still to assign.
        shown = picks.recipes.filter { it !in known && words.isEmpty() }.map { Row(it, null) } +
            recipes.filter { (it.claimedBy.isEmpty() || it.set.name in picked) && words in it.search }.map { Row(it.set.name, it) }
        tags = allTags.filter { (it.tag == picks.tag || (it.claimedBy.isEmpty() && it.setCount > 0)) && words in it.tag }
        list.rows = if (picks.tagMode) tags.size else shown.size
    }

    // ---- Drawing ----

    /** Draws the list and under it what is picked, or [problem] instead. [roomAtEnd] is kept free beside that. */
    fun draw(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, problem: String? = null, roomAtEnd: Int = 0) {
        refresh()
        NineSlice.PANEL_INSET.draw(graphics, list.x - 1, list.y - 1, list.w + 2, list.h + 2)
        val hovered = list.rowAt(mouseX, mouseY)
        list.forEachShown { i, y ->
            (if (i % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).draw(graphics, list.x, y, list.w, ROW_H)
            if (picks.tagMode) drawTag(graphics, tags[i], y, i == hovered) else drawRecipe(graphics, shown[i], y, i == hovered)
        }
        if (list.rows == 0) drawNote(graphics)
        list.drawBar(graphics, mouseX, mouseY)
        val (text, color) = when {
            problem != null -> problem to AnScreen.PROBLEM
            picks.tagMode && picks.tag.isNotEmpty() -> tr("recipe_picker.tag", picks.tag) to AnScreen.LABEL_GRAY
            picks.tagMode || picks.recipes.isEmpty() -> tr("recipe_picker.handles_nothing") to AnScreen.LABEL_GRAY
            else -> tr("recipe_picker.recipes", picks.recipes.size, target.maxRecipes) to if (isFull) FULL else AnScreen.LABEL_GRAY
        }
        screen.label(graphics, font.fit(text, INNER - 2 - roomAtEnd), PAD + 1, statusY, color)
    }

    /** Draws [text] at the right end of the line under the list. */
    fun drawAtEnd(graphics: GuiGraphicsExtractor, text: String, color: Int) =
        screen.label(graphics, text, WIDTH - PAD - 1 - font.width(text), statusY, color)

    /** Whether the mouse is on the line under the list, at its last [width] pixels if given. */
    fun overStatus(mouseX: Int, mouseY: Int, width: Int = INNER): Boolean {
        val end = screen.guiLeft + WIDTH - PAD
        return mouseX in end - width until end && mouseY - screen.guiTop in statusY - 2..statusY + 10
    }

    private val isFull get() = picks.recipes.size >= target.maxRecipes

    private fun drawNote(graphics: GuiGraphicsExtractor) {
        val lines = trLines(when {
            !target.hasNetwork -> "recipe_picker.no_network_near"
            search.isNotBlank() -> "no_matches"
            if (picks.tagMode) allTags.any { it.setCount > 0 } else recipes.isNotEmpty() -> "all_handled"
            else -> if (picks.tagMode) "recipe_picker.no_tags" else "recipe_picker.no_sets"
        })
        lines.forEachIndexed { i, line ->
            graphics.drawString(font, line, list.x + (list.w - font.width(line)) / 2, list.y + (list.h - lines.size * 11) / 2 + 1 + i * 11, AnScreen.LABEL_GRAY)
        }
    }

    private fun check(graphics: GuiGraphicsExtractor, y: Int, on: Boolean) {
        NineSlice.SLOT.draw(graphics, list.x + 3, y + 4, CHECK, CHECK)
        if (on) Icons.CHECKMARK.draw(graphics, list.x + 4, y + 5, CHECK - 2)
    }

    private fun shade(graphics: GuiGraphicsExtractor, y: Int, blocked: Boolean, hovered: Boolean) {
        if (blocked) graphics.fill(list.x, y, list.x + list.w, y + ROW_H, BLOCKED)
        else if (hovered) graphics.fill(list.x, y, list.x + list.w, y + ROW_H, HOVERED)
    }

    private fun drawRecipe(graphics: GuiGraphicsExtractor, row: Row, y: Int, hovered: Boolean) {
        val picked = row.name in picks.recipes
        check(graphics, y, picked)
        val x = list.x + 3 + CHECK + 3
        val recipe = row.recipe
        if (recipe == null) {
            val key = if (target.mayBeElsewhere) "recipe_picker.elsewhere" else "recipe_picker.missing"
            graphics.drawString(font, tr(key), x, y + 6, if (target.mayBeElsewhere) AnScreen.LABEL_GRAY else AnScreen.PROBLEM)
            if (hovered) screen.tooltip(trLines("$key.tip"))
            shade(graphics, y, false, hovered)
            return
        }
        icons(graphics, recipe.set.inputs, x, y, INPUTS)
        Icons.ARROW_RIGHT.draw(graphics, x + INPUTS * 18 + 1, y + 2)
        icons(graphics, recipe.set.outputs, x + INPUTS * 18 + 18, y, OUTPUTS)
        val full = !picked && isFull
        shade(graphics, y, full || recipe.claimedBy.isNotEmpty(), hovered)
        if (!hovered) return
        screen.tooltip(recipe.set.outputs.map(::line) + tr("recipe_picker.made_from") + recipe.set.inputs.map(::line) + listOfNotNull(
            recipe.tag.takeIf { it.isNotEmpty() }?.let { tr("recipe_picker.tag", it) },
            recipe.claimedBy.takeIf { it.isNotEmpty() }?.let { tr("recipe_picker.handled_by", it) },
            if (full) tr("recipe_picker.limit", target.maxRecipes) else null,
        ))
    }

    private fun line(ingredient: RecipeIngredient) = IngredientIcons.line(ingredient).string

    private fun icons(graphics: GuiGraphicsExtractor, items: List<RecipeIngredient>, x: Int, y: Int, room: Int) {
        val fits = if (items.size > room) room - 1 else items.size
        for (i in 0 until fits) IngredientIcons.drawWithCount(graphics, font, items[i], x + i * 18, y + 2)
        if (items.size > room) graphics.drawString(font, "+${items.size - fits}", x + fits * 18 + 2, y + 6, AnScreen.LABEL_GRAY)
    }

    private fun drawTag(graphics: GuiGraphicsExtractor, tag: AdvancedHandlerOpenData.TagEntry, y: Int, hovered: Boolean) {
        check(graphics, y, tag.tag == picks.tag)
        val icons = tag.icons.take(TAG_ICONS)
        val iconsX = list.x + list.w - 2 - icons.size * 17
        icons.forEachIndexed { n, icon -> IngredientIcons.draw(graphics, icon, iconsX + n * 17, y + 2) }
        val x = list.x + 3 + CHECK + 4
        graphics.drawString(font, font.fit(tag.tag, iconsX - 4 - x), x, y + 6, AnScreen.WHITE)
        shade(graphics, y, tag.claimedBy.isNotEmpty(), hovered)
        if (!hovered) return
        // What the label runs here, without what something else handles by name.
        val made = recipes.filter { it.tag == tag.tag && it.claimedBy.isEmpty() }.sortedBy { it.sortKey }.mapNotNull { it.set.outputs.firstOrNull() }
        screen.tooltip(listOf(tag.tag, tr("recipe_picker.tag_recipes", tag.setCount)) + made.take(TIP_RECIPES).map(::line) + listOfNotNull(
            if (made.size > TIP_RECIPES) "+${made.size - TIP_RECIPES}" else null,
            tag.claimedBy.takeIf { it.isNotEmpty() }?.let { tr("recipe_picker.handled_by", it) },
        ))
    }

    // ---- Input ----

    /** Ticks or unticks the row at the mouse. False when there is none. */
    fun clicked(mouseX: Int, mouseY: Int): Boolean {
        val i = list.rowAt(mouseX, mouseY) ?: return false
        if (picks.tagMode) {
            val tag = tags[i].tag
            target.pickTag(tag, tag != picks.tag)
        } else {
            val name = shown[i].name
            val on = name !in picks.recipes
            if (on && isFull) return true
            target.pickRecipe(name, on)
        }
        click()
        return true
    }

    companion object {
        const val WIDTH = 196
        private const val PAD = 7
        private const val INNER = WIDTH - 2 * PAD
        private const val TOP = 24
        private const val MODES_H = 18
        private const val SEARCH_H = 18
        private const val ROW_H = 20
        private const val ROWS = 8
        private const val LIST_H = ROWS * ROW_H
        private const val STATUS_H = 18
        private const val CHECK = 12
        /** Item icons a row has room for before and after the arrow. */
        private const val INPUTS = 5
        private const val OUTPUTS = 2
        private const val TAG_ICONS = 3
        private const val TIP_RECIPES = 8
        const val FULL = 0xFFFFAA00.toInt()
        private const val BLOCKED = 0x90000000.toInt()
        private const val HOVERED = 0x22FFFFFF

        fun height(modes: Boolean) = TOP + (if (modes) MODES_H else 0) + SEARCH_H + LIST_H + STATUS_H
    }
}
