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
import net.minecraft.client.gui.components.EditBox

/**
 * The window of everything that handles recipes, the Crafting Cards and the Advanced Handlers: a list of the
 * network's Processing Sets to tick, a search box above it and what is picked below. With [modes] there are two
 * buttons at the top that switch the list between recipes and labels. Once a label is picked it is named above the
 * search box, and the list has the recipes it stands for.
 */
class RecipePicker(private val screen: AnScreen<*>, private val target: Target, private val modes: Boolean) {

    /** What the recipes are picked for. */
    interface Target {
        /** Read each frame. */
        val picks: Picks
        val maxRecipes: Int
        /** The most recipes a label stands for, 0 for all. */
        val maxByLabel: Int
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
    private var previews = emptyMap<String, LabelPreview>()
    private var shown: List<Row> = emptyList()
    private var tags: List<AdvancedHandlerOpenData.TagEntry> = emptyList()
    private var search = ""
    private var picks = target.picks
    /** These go first. Not what is picked now, or a row would jump away when it is clicked. */
    private val pickedAtOpen = picks.recipes.toHashSet()
    private var modeButtons: List<ChoiceButton> = emptyList()

    private lateinit var searchBox: EditBox

    /** The label whose recipes the list has, null while it has all recipes or the labels to pick from. */
    private val label get() = picks.tag.takeIf { picks.tagMode && it.isNotEmpty() }
    private val showsTags get() = picks.tagMode && label == null

    private val labelY = TOP + if (modes) MODES_H else 0
    /** The line with the label takes its room from the list, so the window keeps its size. */
    private val labelH get() = if (label == null) 0 else LABEL_H
    private val statusY = labelY + SEARCH_H + LIST_H + 5

    /** What the network has. */
    fun offer(recipes: List<Recipe>, tags: List<AdvancedHandlerOpenData.TagEntry>) {
        this.recipes = recipes.sortedWith(compareBy({ it.set.name !in pickedAtOpen }, { it.sortKey }, { it.set.name }))
        allTags = tags
        previews = if (modes) labelPreviews(recipes, tags, target.maxByLabel) else emptyMap()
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
        searchBox = screen.textField(PAD, labelY, INNER, tr("search"), search) {
            search = it
            filter()
        }
        place()
    }

    private fun place() {
        searchBox.y = screen.guiTop + labelY + labelH
        val height = LIST_H - labelH
        list.place(screen.guiLeft + PAD, searchBox.y + SEARCH_H, INNER, height / ROW_H, height)
    }

    private fun refresh() {
        val now = target.picks
        if (now == picks) return
        val switched = now.tagMode != picks.tagMode || now.tag != picks.tag
        picks = now
        if (switched) {
            list.first = 0
            searchBox.value = ""
            place()
        }
        modeButtons.forEachIndexed { i, button -> button.selected = now.tagMode == (i == 1) }
        filter()
    }

    private fun filter() {
        val words = search.lowercase().trim()
        val picked = picks.recipes.toHashSet()
        val known = recipes.mapTo(HashSet()) { it.set.name }
        // One that something else handles is left out: with hundreds of recipes those would bury the ones still to assign.
        shown = label?.let { tag -> preview(tag).recipes.filter { words in it.search }.map { Row(it.set.name, it) } }
            ?: (picks.recipes.filter { it !in known && words.isEmpty() }.map { Row(it, null) } +
                recipes.filter { (it.claimedBy.isEmpty() || it.set.name in picked) && words in it.search }.map { Row(it.set.name, it) })
        tags = allTags.filter { it.claimedBy.isEmpty() && it.setCount > 0 && words in it.tag }
        list.rows = if (showsTags) tags.size else shown.size
    }

    private fun preview(tag: String) = previews[tag] ?: LabelPreview(emptyList(), false)

    private fun count(tag: String): String {
        val preview = preview(tag)
        return if (preview.partial) tr("recipe_picker.partial", preview.recipes.size)
        else tr("recipe_picker.tag_recipes", preview.recipes.size)
    }

    // ---- Drawing ----

    /** Draws the list and under it what is picked, or [problem] instead. [roomAtEnd] is kept free beside that. */
    fun draw(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, problem: String? = null, roomAtEnd: Int = 0) {
        refresh()
        label?.let { drawLabel(graphics, it, mouseX, mouseY) }
        NineSlice.PANEL_INSET.draw(graphics, list.x - 1, list.y - 1, list.w + 2, list.h + 2)
        val hovered = list.rowAt(mouseX, mouseY)
        list.forEachShown { i, y ->
            (if (i % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).draw(graphics, list.x, y, list.w, ROW_H)
            if (showsTags) drawTag(graphics, tags[i], y, i == hovered) else drawRecipe(graphics, shown[i], y, i == hovered)
        }
        if (list.rows == 0) drawNote(graphics)
        list.drawBar(graphics, mouseX, mouseY)
        val (text, color) = when {
            problem != null -> problem to AnScreen.PROBLEM
            label != null -> count(picks.tag) to AnScreen.LABEL_GRAY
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

    private fun overLabel(mouseX: Int, mouseY: Int) = label != null &&
        mouseX - screen.guiLeft in PAD until PAD + INNER && mouseY - screen.guiTop in labelY until labelY + LABEL_BUTTON_H

    /** Names the picked label, a click drops it. */
    private fun drawLabel(graphics: GuiGraphicsExtractor, tag: String, mouseX: Int, mouseY: Int) {
        val x = screen.guiLeft + PAD
        val y = screen.guiTop + labelY
        val hovered = overLabel(mouseX, mouseY)
        (if (hovered) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, x, y, INNER, LABEL_BUTTON_H)
        Icons.X.draw(graphics, x + INNER - 12, y + 4, 8)
        graphics.drawString(font, font.fit(tr("recipe_picker.tag", tag), INNER - 20), x + 5, y + 4, AnScreen.WHITE)
        if (hovered) screen.tooltip(trLines("recipe_picker.drop_tag.tip", tag))
    }

    private val isFull get() = picks.recipes.size >= target.maxRecipes

    private fun drawNote(graphics: GuiGraphicsExtractor) {
        val lines = trLines(when {
            !target.hasNetwork -> "recipe_picker.no_network_near"
            label != null && preview(picks.tag).partial -> "recipe_picker.incomplete"
            search.isNotBlank() -> "no_matches"
            label != null -> if (recipes.any { it.tag == picks.tag }) "all_handled" else "recipe_picker.no_tagged_sets"
            if (picks.tagMode) allTags.any { it.setCount > 0 } else recipes.isNotEmpty() -> "all_handled"
            else -> if (picks.tagMode) "recipe_picker.no_tags" else "recipe_picker.no_sets"
        })
        lines.forEachIndexed { i, line ->
            graphics.drawString(font, line, list.x + (list.w - font.width(line)) / 2, list.y + (list.h - lines.size * 11) / 2 + 1 + i * 11, AnScreen.LABEL_GRAY)
        }
    }

    /** Greyed out while the label decides, so it doesn't look like something to click. */
    private fun check(graphics: GuiGraphicsExtractor, y: Int, on: Boolean) {
        NineSlice.SLOT.draw(graphics, list.x + 3, y + 4, CHECK, CHECK)
        if (on) Icons.CHECKMARK.draw(graphics, list.x + 4, y + 5, CHECK - 2)
        if (label != null) graphics.fill(list.x + 3, y + 4, list.x + 3 + CHECK, y + 4 + CHECK, LOCKED)
    }

    private fun shade(graphics: GuiGraphicsExtractor, y: Int, blocked: Boolean, hovered: Boolean) {
        if (blocked) graphics.fill(list.x, y, list.x + list.w, y + ROW_H, BLOCKED)
        else if (hovered) graphics.fill(list.x, y, list.x + list.w, y + ROW_H, HOVERED)
    }

    private fun drawRecipe(graphics: GuiGraphicsExtractor, row: Row, y: Int, hovered: Boolean) {
        val picked = label != null || row.name in picks.recipes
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
        shade(graphics, y, full || recipe.claimedBy.isNotEmpty(), hovered && label == null)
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
        val preview = preview(tag.tag)
        val icons = preview.icons
        val iconsX = list.x + list.w - 2 - icons.size * 17
        icons.forEachIndexed { n, icon -> IngredientIcons.draw(graphics, icon, iconsX + n * 17, y + 2) }
        val x = list.x + 5
        graphics.drawString(font, font.fit(tag.tag, iconsX - 4 - x), x, y + 6, AnScreen.WHITE)
        shade(graphics, y, false, hovered)
        if (!hovered) return
        val made = preview.outputs
        screen.tooltip(listOf(tag.tag, count(tag.tag)) + made.take(TIP_RECIPES).map(::line) + listOfNotNull(
            if (made.size > TIP_RECIPES) "+${made.size - TIP_RECIPES}" else null,
        ))
    }

    // ---- Input ----

    /** Picks or drops what is at the mouse. False when there is nothing. */
    fun clicked(mouseX: Int, mouseY: Int): Boolean {
        if (overLabel(mouseX, mouseY)) {
            target.pickTag(picks.tag, false)
            click()
            return true
        }
        val i = list.rowAt(mouseX, mouseY) ?: return false
        // The label decides which recipes belong.
        if (label != null) return true
        if (showsTags) target.pickTag(tags[i].tag, true)
        else {
            val name = shown[i].name
            val on = name !in picks.recipes
            if (on && isFull) return true
            target.pickRecipe(name, on)
        }
        click()
        return true
    }

    companion object {
        internal class LabelPreview(val recipes: List<Recipe>, val partial: Boolean) {
            val outputs = recipes.mapNotNull { recipe -> recipe.set.outputs.firstOrNull { !it.optional } ?: recipe.set.outputs.firstOrNull() }
            val icons = outputs.distinctBy { it.itemId }.take(TAG_ICONS)
        }

        // The menu can carry fewer recipes than the network has. Apply the server's limit by
        // recipe name before sorting for display, and never present a truncated list as complete.
        internal fun labelPreviews(recipes: List<Recipe>, tags: List<AdvancedHandlerOpenData.TagEntry>, limit: Int): Map<String, LabelPreview> {
            val groups = recipes.filter { it.tag.isNotEmpty() }.groupBy { it.tag }
            val counts = tags.associate { it.tag to it.setCount }
            return (groups.keys + counts.keys).associateWith { tag ->
                val group = groups[tag].orEmpty()
                val free = group.filter { it.claimedBy.isEmpty() }
                val kept = if (limit > 0) free.sortedBy { it.set.name }.take(limit) else free
                LabelPreview(kept.sortedWith(compareBy({ it.sortKey }, { it.set.name })), group.size < (counts[tag] ?: 0))
            }
        }

        const val WIDTH = 196
        private const val PAD = 7
        private const val INNER = WIDTH - 2 * PAD
        private const val TOP = 24
        private const val MODES_H = 18
        private const val LABEL_H = 20
        private const val LABEL_BUTTON_H = 16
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
        private const val LOCKED = 0xA0202020.toInt()
        private const val HOVERED = 0x22FFFFFF

        fun height(modes: Boolean) = TOP + (if (modes) MODES_H else 0) + SEARCH_H + LIST_H + STATUS_H
    }
}
