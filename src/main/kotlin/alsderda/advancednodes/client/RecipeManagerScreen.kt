package alsderda.advancednodes.client

import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.manager.RecipeManagerMenu
import alsderda.advancednodes.manager.SetPlace
import alsderda.advancednodes.mixin.ContainerHeightAccessor
import alsderda.advancednodes.network.OpenStoredSetPayload
import alsderda.advancednodes.network.RenameLabelPayload
import alsderda.advancednodes.tag.RecipeTags
import alsderda.advancednodes.text
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.compat.buttonNum
import damien.nodeworks.compat.drawString
import damien.nodeworks.compat.hasShiftDownCompat
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.network.Connectable
import damien.nodeworks.network.NetworkSettingsRegistry
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.script.RecipeIngredient
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import org.lwjgl.glfw.GLFW

/**
 * All recipes stored on a network, Instruction Sets and Processing Sets on a tab each. Big modpacks have over a thousand, so
 * a recipe is only what it makes, in a grid as large as the game window has room for. Its pattern is in the tooltip, and in
 * Nodeworks' own editor, which a click opens. Processing Sets are grouped by their label, which can be renamed at the head
 * of its group.
 */
class RecipeManagerScreen(menu: RecipeManagerMenu, inventory: Inventory, title: Component) :
    AnScreen<RecipeManagerMenu>(menu, inventory, title, WIDTH, HEIGHT) {

    /** What a set says. [label] is empty for none, and for an ordinary Processing Set, which can't have one. */
    private class Recipe(val place: SetPlace, val set: ItemStack, registries: HolderLookup.Provider) {
        val isProcessing = set.item is ProcessingSet
        val label = if (AdvancedProcessingSet.isAdvanced(set)) AdvancedProcessingSet.getRecipeTag(set) else ""
        val inputs: List<RecipeIngredient>
        val outputs: List<RecipeIngredient>

        init {
            if (isProcessing) {
                inputs = ProcessingSet.getInputs(set, registries)
                outputs = ProcessingSet.getOutputs(set, registries)
            } else {
                inputs = InstructionSet.getRecipeStacks(set).filter { !it.isEmpty }.map { RecipeIngredient(it, 1) }
                outputs = listOfNotNull(InstructionSet.getOutputStack(set).takeIf { !it.isEmpty }?.let { RecipeIngredient(it, InstructionSet.getOutputCount(set)) })
            }
        }

        /** What stands for it: the first output that is always made, or an input while there is none. */
        val icon = outputs.firstOrNull { !it.optional } ?: outputs.firstOrNull() ?: inputs.firstOrNull()
        /** Not the inputs, or a search for an ingot would find half of all recipes. */
        private val names = (outputs.ifEmpty { inputs }).map { it.displayName.lowercase() }
        val sortKey = if (outputs.isEmpty()) "" else icon!!.displayName.lowercase()
        val isBlank get() = inputs.isEmpty() && outputs.isEmpty()

        fun matches(words: String) = words in label || names.any { words in it }
    }

    private sealed interface Row {
        class Group(val label: String, val size: Int) : Row
        class Recipes(val recipes: List<Recipe>) : Row
    }

    /** Kept until the player leaves the world, so that coming back from an editor shows the same place again, and at once. */
    private class Memory(val pos: BlockPos) {
        var processing = false
        var search = ""
        var first = 0
        val closed = HashSet<String>()
        val recipes = LinkedHashMap<SetPlace, Recipe>()
    }

    private val memory = lastOpen?.takeIf { it.pos == menu.pos } ?: Memory(menu.pos).also { lastOpen = it }
    private val list = ScrollPane(ROW_H)
    override val panes get() = listOf(list)

    private var version = -1
    private var scrolledBack = false
    /** What the mouse is on, drawn last. */
    private var hovered: Recipe? = null
    private val recipes get() = memory.recipes
    private var rows: List<Row> = emptyList()
    private var tabs: List<ChoiceButton> = emptyList()

    /** The label being renamed, null for none. */
    private var renaming: String? = null
    private var typed = ""
    private var renameBox: EditBox? = null
    private var renameButtons: List<ChoiceButton> = emptyList()

    override val titleColor: Int
        get() = (Minecraft.getInstance().level?.getBlockEntity(menu.pos) as? Connectable)?.networkId?.let(NetworkSettingsRegistry::getColor) ?: NO_NETWORK

    private var visibleRows = MIN_ROWS
    private val statusY get() = LIST_Y + visibleRows * ROW_H + 5

    // ---- Layout ----

    override fun init() {
        val rows = ((height - LIST_Y - BELOW_LIST - 2 * SCREEN_EDGE) / ROW_H).coerceAtLeast(MIN_ROWS)
        (this as ContainerHeightAccessor).advancedNodesHeight(LIST_Y + rows * ROW_H + BELOW_LIST)
        visibleRows = rows
        super.init()
    }

    override fun build() {
        val half = (INNER - 2) / 2
        tabs = listOf(false, true).mapIndexed { i, processing ->
            add(ChoiceButton(leftPos + PAD + i * (half + 2), topPos + TABS_Y, half, 16, "", memory.processing == processing, SELECTED) { show(processing) })
        }
        textField(PAD, SEARCH_Y, INNER, tr("search"), memory.search) {
            memory.search = it
            list.first = 0
            filter()
        }
        list.place(leftPos + PAD, topPos + LIST_Y, INNER, visibleRows)
        renameBox = null
        renameButtons = emptyList()
        if (renaming != null) buildRename()
        filter()
        // What was listed before is there until the server has sent everything.
        if (!scrolledBack) list.first = memory.first
    }

    private fun buildRename() {
        val buttonsX = PAD + list.w - 2 * (BUTTON + 2)
        renameBox = textField(PAD + 4, 0, buttonsX - PAD - 6, tr("recipe_manager.rename.hint"), typed, RecipeTags.MAX_LENGTH) { typed = it }
        renameButtons = listOf(
            add(ChoiceButton(leftPos + buttonsX, 0, BUTTON, BUTTON, "✔") { finishRename() }) { if (mergesInto() != null) trLines("recipe_manager.merge.tip") else trLines("recipe_manager.rename.ok.tip") },
            add(ChoiceButton(leftPos + buttonsX + BUTTON + 2, 0, BUTTON, BUTTON, "✘") { startRename(null) }) { trLines("recipe_manager.rename.cancel.tip") },
        )
        focused = renameBox
    }

    private fun show(processing: Boolean) {
        if (memory.processing == processing) return
        memory.processing = processing
        renaming = null
        list.first = 0
        rebuildWidgets()
    }

    private fun startRename(label: String?) {
        renaming = label
        typed = label.orEmpty()
        menu.note = null
        rebuildWidgets()
    }

    private fun finishRename() {
        val from = renaming ?: return
        val to = RecipeTags.normalize(typed)
        if (to.isNotEmpty() && to != from) {
            PlatformServices.clientNetworking.sendToServer(RenameLabelPayload(menu.containerId, from, to))
            if (memory.closed.remove(from)) memory.closed += to
        }
        startRename(null)
    }

    /** The other group with the name that is typed. */
    private fun mergesInto(): String? = RecipeTags.normalize(typed).takeIf { to -> to != renaming && recipes.values.any { it.label == to && to.isNotEmpty() } }

    override fun containerTick() {
        super.containerTick()
        update()
    }

    private fun update() {
        // A long list comes in many parts.
        if (version == menu.version || !menu.complete) return
        version = menu.version
        val registries = Minecraft.getInstance().level?.registryAccess() ?: return
        recipes.keys.retainAll(menu.sets.keys)
        for ((place, set) in menu.sets) if (recipes[place]?.let { ItemStack.matches(it.set, set) } != true) recipes[place] = Recipe(place, set, registries)
        filter()
        if (scrolledBack) return
        scrolledBack = true
        list.first = memory.first
    }

    private fun filter() {
        val words = memory.search.trim().lowercase()
        val (processing, instructions) = recipes.values.partition { it.isProcessing }
        tabs.forEachIndexed { i, tab ->
            tab.text = if (i == 0) tr("recipe_manager.instructions", instructions.size) else tr("recipe_manager.processing", processing.size)
        }
        val order = compareBy<Recipe>({ it.isBlank }, { it.sortKey }, { it.place.pos.asLong() }, { it.place.slot })
        val shown = (if (memory.processing) processing else instructions).filter { it.matches(words) }.sortedWith(order)
        fun grid(of: List<Recipe>) = of.chunked(COLUMNS).map { Row.Recipes(it) }
        rows = if (!memory.processing) grid(shown) else shown.groupBy { it.label }
            .toSortedMap(compareBy({ it.isEmpty() }, { it })).flatMap { (label, group) ->
                // What is searched for is never in a closed group.
                listOf(Row.Group(label, group.size)) + if (label in memory.closed && words.isEmpty()) emptyList() else grid(group)
            }
        list.rows = rows.size
        // Someone else may have renamed it or taken its last set.
        if (renaming != null && menu.complete && recipes.values.none { it.label == renaming }) startRename(null)
    }

    override fun removed() {
        // Closed before the list was there, it is not at the place to come back to.
        if (scrolledBack) memory.first = list.first
        super.removed()
    }

    // ---- Drawing ----

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        update()
        hovered = null
        tabs.forEachIndexed { i, tab -> tab.selected = memory.processing == (i == 1) }
        NineSlice.PANEL_INSET.draw(graphics, list.x - 1, list.y - 1, list.w + 2, list.h + 2)
        val hoveredRow = list.rowAt(mouseX, mouseY)
        val renameWidgets = listOfNotNull(renameBox) + renameButtons
        renameWidgets.forEach { it.visible = false }
        list.forEachShown { i, y ->
            when (val row = rows[i]) {
                is Row.Group -> {
                    NineSlice.ROW_HIGHLIGHT.draw(graphics, list.x, y, list.w, ROW_H)
                    graphics.fill(list.x, y, list.x + list.w, y + ROW_H, GROUP)
                    if (row.label.isNotEmpty() && row.label == renaming) renameWidgets.forEach {
                        it.visible = true
                        it.y = y + 2
                    } else drawGroup(graphics, row, y, i == hoveredRow, mouseX)
                }
                is Row.Recipes -> row.recipes.forEachIndexed { column, recipe ->
                    val over = i == hoveredRow && columnAt(mouseX) == column
                    if (over) hovered = recipe
                    drawRecipe(graphics, recipe, list.x + column * CELL, y, over)
                }
            }
        }
        if (rows.isEmpty() && menu.complete) drawEmpty(graphics)
        list.drawBar(graphics, mouseX, mouseY)
        drawStatus(graphics, mouseX, mouseY)
    }

    private fun drawEmpty(graphics: GuiGraphicsExtractor) {
        val lines = trLines(if (memory.search.isNotBlank()) "no_matches" else if (memory.processing) "recipe_manager.no_processing" else "recipe_manager.no_instructions")
        lines.forEachIndexed { i, line ->
            graphics.drawString(font, line, list.x + (list.w - font.width(line)) / 2, list.y + (list.h - lines.size * 11) / 2 + 1 + i * 11, LABEL_GRAY)
        }
    }

    private fun drawStatus(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val merges = if (renaming != null) mergesInto() else null
        val note = menu.note?.string
        val (text, color) = when {
            merges != null -> tr("recipe_manager.merge", merges) to RecipePicker.FULL
            note != null -> note to WHITE
            else -> tr(if (hasShiftDownCompat()) "recipe_manager.hint.take" else "recipe_manager.hint.edit") to LABEL_GRAY
        }
        val fitted = fit(text, INNER - 2)
        label(graphics, fitted, PAD + 1, statusY, color)
        if (fitted != text && mouseX - leftPos in PAD until PAD + INNER && mouseY - topPos in statusY - 2..statusY + 9) tooltipOf(listOf(Component.literal(text)))
    }

    private val renameW get() = font.width(tr("recipe_manager.rename")) + 10

    private fun columnAt(mouseX: Int) = (mouseX - list.x) / CELL

    private fun overRename(row: Row.Group, mouseX: Int) = row.label.isNotEmpty() && mouseX >= list.x + list.w - renameW - 2

    private fun drawGroup(graphics: GuiGraphicsExtractor, row: Row.Group, y: Int, hovered: Boolean, mouseX: Int) {
        val closed = row.label in memory.closed && memory.search.isBlank()
        drawArrow(graphics, list.x + 5, y + 5, closed)
        val name = row.label.ifEmpty { tr("recipe_manager.no_label") }
        val x = list.x + 17
        val end = list.x + list.w - if (row.label.isEmpty()) 4 else renameW + 6
        val count = "${row.size}"
        val fitted = fit(name, end - x - font.width(count) - 6)
        graphics.drawString(font, fitted, x, y + 5, if (row.label.isEmpty()) LABEL_GRAY else WHITE)
        graphics.drawString(font, count, x + font.width(fitted) + 6, y + 5, LABEL_GRAY)
        val overRename = hovered && overRename(row, mouseX)
        if (row.label.isNotEmpty()) {
            val buttonX = list.x + list.w - renameW - 2
            (if (overRename) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, buttonX, y + 2, renameW, BUTTON)
            graphics.drawString(font, tr("recipe_manager.rename"), buttonX + 5, y + 5, WHITE)
        }
        if (!hovered) return
        if (overRename) tooltip(trLines("recipe_manager.rename.tip"))
        else {
            graphics.fill(list.x, y, list.x + list.w, y + ROW_H, HOVERED)
            // Only at the arrow, it would cover the groups below.
            if (mouseX < list.x + 17) tooltip((if (row.label.isEmpty()) trLines("recipe_manager.no_label.tip") else listOf(row.label)) + trLines("recipe_manager.group.tip"))
        }
    }

    /** Points at the recipes of an open group. */
    private fun drawArrow(graphics: GuiGraphicsExtractor, x: Int, y: Int, closed: Boolean) {
        for (i in 0 until 4) {
            if (closed) graphics.fill(x + 1 + i, y + i, x + 2 + i, y + 7 - i, LABEL_GRAY)
            else graphics.fill(x + i, y + 2 + i, x + 7 - i, y + 3 + i, LABEL_GRAY)
        }
    }

    private fun drawRecipe(graphics: GuiGraphicsExtractor, recipe: Recipe, x: Int, y: Int, over: Boolean) {
        NineSlice.SLOT.draw(graphics, x, y, CELL, CELL)
        recipe.icon?.let { if (recipe.outputs.isEmpty()) IngredientIcons.draw(graphics, it, x + 1, y + 1) else IngredientIcons.drawWithCount(graphics, font, it, x + 1, y + 1) }
        if (recipe.outputs.isEmpty()) {
            graphics.fill(x + 1, y + 1, x + CELL - 1, y + CELL - 1, BROKEN)
            graphics.drawString(font, "?", x + 7, y + 5, if (recipe.isBlank) LABEL_GRAY else PROBLEM)
        }
        if (over) graphics.fill(x + 1, y + 1, x + CELL - 1, y + CELL - 1, OVER_CELL)
    }

    /** The pattern, as the set itself shows it. */
    override fun drawOver(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val recipe = hovered ?: return
        val pos = recipe.place.pos
        val names = when {
            recipe.isBlank -> listOf(text("recipe_manager.blank"))
            recipe.outputs.isEmpty() -> listOf(text("recipe_manager.no_result").withColor(PROBLEM))
            else -> recipe.outputs.map { IngredientIcons.line(it) }
        }
        val place = text("recipe_manager.place", pos.x, pos.y, pos.z, recipe.place.slot + 1)
        val label = recipe.label.takeIf { it.isNotEmpty() }?.let { text("recipe_picker.tag", it) }
        val lines = names.take(1) + (names.drop(1) + listOfNotNull(label, place)).map { it.copy().withStyle(ChatFormatting.GRAY) }
        graphics.setTooltipForNextFrame(font, lines, recipe.set.tooltipImage, mouseX, mouseY)
    }

    // ---- Input ----

    override fun panelClicked(event: MouseButtonEvent): Boolean {
        // The cached grid can still show the previous contents while the next snapshot arrives.
        if (!menu.complete || version != menu.version) return true
        val mx = event.mouseX.toInt()
        val row = list.rowAt(mx, event.mouseY.toInt())?.let(rows::get) ?: return false
        if (event.buttonNum != 0) return false
        when (row) {
            is Row.Group -> when {
                // Its text field and buttons.
                row.label == renaming -> return false
                overRename(row, mx) -> startRename(row.label)
                memory.search.isNotBlank() -> return true
                else -> {
                    val close = row.label !in memory.closed
                    val labels = if (hasShiftDownCompat()) recipes.values.filter { it.isProcessing }.map { it.label }.toSet() else setOf(row.label)
                    if (close) memory.closed += labels else memory.closed -= labels
                    filter()
                    // The group stays in view when those above it close.
                    rows.indexOfFirst { it is Row.Group && it.label == row.label }.let { if (it !in list.first until list.first + list.visible) list.first = it }
                }
            }
            is Row.Recipes -> {
                val recipe = row.recipes.getOrNull(columnAt(mx)) ?: return true
                menu.note = null
                PlatformServices.clientNetworking.sendToServer(OpenStoredSetPayload(menu.containerId, recipe.place, version, take = hasShiftDownCompat()))
            }
        }
        click()
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (renameBox != null && focused === renameBox) when (event.key) {
            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                finishRename()
                return true
            }
            GLFW.GLFW_KEY_ESCAPE -> {
                startRename(null)
                return true
            }
        }
        return super.keyPressed(event)
    }

    companion object {
        private const val PAD = 7
        private const val COLUMNS = 13
        private const val CELL = 18
        private const val INNER = COLUMNS * CELL + ScrollPane.GAP + ScrollPane.BAR_W
        private const val WIDTH = INNER + 2 * PAD
        private const val TABS_Y = 24
        private const val SEARCH_Y = 42
        private const val LIST_Y = 60
        private const val ROW_H = CELL
        /** On the smallest window the game scales its screens for. The list grows with it. */
        private const val MIN_ROWS = 8
        private const val BELOW_LIST = 18
        /** Left free above and below the window. */
        private const val SCREEN_EDGE = 6
        private const val HEIGHT = LIST_Y + MIN_ROWS * ROW_H + BELOW_LIST
        private const val BUTTON = 14
        private const val HOVERED = 0x22FFFFFF
        private const val GROUP = 0x40000000
        private const val SELECTED = 0xFF7CE1FF.toInt()
        private const val NO_NETWORK = 0x888888

        private const val OVER_CELL = 0x60FFFFFF
        private const val BROKEN = 0xA0202020.toInt()

        private var lastOpen: Memory? = null

        /** Another world can have another Recipe Manager at the same position. */
        fun leftWorld() {
            lastOpen = null
        }
    }
}
