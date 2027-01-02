package alsderda.advancednodes.client

import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.manager.RecipeManagerMenu
import alsderda.advancednodes.manager.SetPlace
import alsderda.advancednodes.network.OpenStoredSetPayload
import alsderda.advancednodes.network.RenameLabelPayload
import alsderda.advancednodes.tag.RecipeTags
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
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.script.RecipeIngredient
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
 * All recipes stored on a network, Instruction Sets and Processing Sets on a tab each. Processing Sets are grouped by their
 * label, which can be renamed at the head of its group. A click on a recipe opens Nodeworks' own editor.
 */
class RecipeManagerScreen(menu: RecipeManagerMenu, inventory: Inventory, title: Component) :
    AnScreen<RecipeManagerMenu>(menu, inventory, title, WIDTH, HEIGHT) {

    /** What a set says. [label] is empty for none, and for an ordinary Processing Set, which can't have one. */
    private class Recipe(val place: SetPlace, set: ItemStack, registries: HolderLookup.Provider) {
        val isProcessing = set.item is ProcessingSet
        val label = if (AdvancedProcessingSet.isAdvanced(set)) AdvancedProcessingSet.getRecipeTag(set) else ""
        val inputs: List<RecipeIngredient>
        val outputs: List<RecipeIngredient>

        init {
            if (isProcessing) {
                // The tag of an input only counts with substitutions on.
                inputs = ProcessingSet.getInputs(set, registries).map { if (ProcessingSet.isFuzzy(set)) it else it.copy(tag = null) }
                outputs = ProcessingSet.getOutputs(set, registries)
            } else {
                val kinds = ArrayList<RecipeIngredient>()
                for (stack in InstructionSet.getRecipeStacks(set)) {
                    if (stack.isEmpty) continue
                    val at = kinds.indexOfFirst { ItemStack.isSameItemSameComponents(it.stack, stack) }
                    if (at < 0) kinds += RecipeIngredient(stack, 1) else kinds[at] = kinds[at].copy(count = kinds[at].count + 1)
                }
                inputs = kinds
                outputs = listOfNotNull(InstructionSet.getOutputStack(set).takeIf { !it.isEmpty }?.let { RecipeIngredient(it, InstructionSet.getOutputCount(set)) })
            }
        }

        private val names = (outputs + inputs).map { it.displayName.lowercase() }
        val sortKey = outputs.firstOrNull()?.displayName.orEmpty().lowercase()
        val isBlank get() = inputs.isEmpty() && outputs.isEmpty()

        fun matches(words: String) = words in label || names.any { words in it }
    }

    private sealed interface Row {
        class Group(val label: String, val size: Int) : Row
        class Set(val recipe: Recipe) : Row
    }

    /** Kept while the game runs, so that coming back from an editor shows the same place again. */
    private class Memory(val pos: BlockPos) {
        var processing = false
        var search = ""
        var first = 0
        val closed = HashSet<String>()
    }

    private val memory = lastOpen?.takeIf { it.pos == menu.pos } ?: Memory(menu.pos).also { lastOpen = it }
    private val list = ScrollPane(ROW_H)
    override val panes get() = listOf(list)

    private var version = -1
    private var scrolledBack = false
    private val recipes = HashMap<SetPlace, Pair<ItemStack, Recipe>>()
    private var rows: List<Row> = emptyList()
    private var tabs: List<ChoiceButton> = emptyList()

    /** The label being renamed, null for none. */
    private var renaming: String? = null
    private var typed = ""
    private var renameBox: EditBox? = null
    private var renameButtons: List<ChoiceButton> = emptyList()

    override val titleColor: Int
        get() = (Minecraft.getInstance().level?.getBlockEntity(menu.pos) as? Connectable)?.networkId?.let(NetworkSettingsRegistry::getColor) ?: NO_NETWORK

    // ---- Layout ----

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
        list.place(leftPos + PAD, topPos + LIST_Y, INNER, ROWS)
        renameBox = null
        renameButtons = emptyList()
        if (renaming != null) buildRename()
        filter()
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
    private fun mergesInto(): String? = RecipeTags.normalize(typed).takeIf { to -> to != renaming && recipes.values.any { it.second.label == to && to.isNotEmpty() } }

    override fun containerTick() {
        super.containerTick()
        update()
    }

    private fun update() {
        if (version == menu.version) return
        version = menu.version
        val registries = Minecraft.getInstance().level?.registryAccess() ?: return
        recipes.keys.retainAll(menu.sets.keys)
        for ((place, set) in menu.sets) if (recipes[place]?.first !== set) recipes[place] = set to Recipe(place, set, registries)
        filter()
        if (!menu.complete || scrolledBack) return
        scrolledBack = true
        list.first = memory.first
    }

    private fun filter() {
        val words = memory.search.trim().lowercase()
        val (processing, instructions) = recipes.values.map { it.second }.partition { it.isProcessing }
        tabs.forEachIndexed { i, tab ->
            tab.text = if (i == 0) tr("recipe_manager.instructions", instructions.size) else tr("recipe_manager.processing", processing.size)
        }
        val order = compareBy<Recipe>({ it.isBlank }, { it.sortKey }, { it.place.pos.asLong() }, { it.place.slot })
        val shown = (if (memory.processing) processing else instructions).filter { it.matches(words) }.sortedWith(order)
        rows = if (!memory.processing) shown.map { Row.Set(it) } else shown.groupBy { it.label }
            .toSortedMap(compareBy({ it.isEmpty() }, { it })).flatMap { (label, group) ->
                // What is searched for is never in a closed group.
                listOf(Row.Group(label, group.size)) + if (label in memory.closed && words.isEmpty()) emptyList() else group.map { Row.Set(it) }
            }
        list.rows = rows.size
        // Someone else may have renamed it or taken its last set.
        if (renaming != null && menu.complete && recipes.values.none { it.second.label == renaming }) startRename(null)
    }

    override fun removed() {
        // Closed before the list was there, it is not at the place to come back to.
        if (scrolledBack) memory.first = list.first
        super.removed()
    }

    // ---- Drawing ----

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        update()
        tabs.forEachIndexed { i, tab -> tab.selected = memory.processing == (i == 1) }
        NineSlice.PANEL_INSET.draw(graphics, list.x - 1, list.y - 1, list.w + 2, list.h + 2)
        val hovered = list.rowAt(mouseX, mouseY)
        val renameWidgets = listOfNotNull(renameBox) + renameButtons
        renameWidgets.forEach { it.visible = false }
        list.forEachShown { i, y ->
            when (val row = rows[i]) {
                is Row.Group -> {
                    NineSlice.ROW_HIGHLIGHT.draw(graphics, list.x, y, list.w, ROW_H)
                    graphics.fill(list.x, y, list.x + list.w, y + ROW_H, GROUP)
                    if (row.label.isNotEmpty() && row.label == renaming) renameWidgets.forEach {
                        it.visible = true
                        it.y = y + 3
                    } else drawGroup(graphics, row, y, i == hovered, mouseX)
                }
                is Row.Set -> {
                    NineSlice.ROW.draw(graphics, list.x, y, list.w, ROW_H)
                    drawRecipe(graphics, row.recipe, y, i == hovered)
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
        label(graphics, fitted, PAD + 1, STATUS_Y, color)
        if (fitted != text && mouseX - leftPos in PAD until PAD + INNER && mouseY - topPos in STATUS_Y - 2..STATUS_Y + 9) tooltipOf(listOf(Component.literal(text)))
    }

    private val renameW get() = font.width(tr("recipe_manager.rename")) + 10

    private fun overRename(row: Row.Group, mouseX: Int) = row.label.isNotEmpty() && mouseX >= list.x + list.w - renameW - 2

    private fun drawGroup(graphics: GuiGraphicsExtractor, row: Row.Group, y: Int, hovered: Boolean, mouseX: Int) {
        val closed = row.label in memory.closed && memory.search.isBlank()
        drawArrow(graphics, list.x + 5, y + 6, closed)
        val name = row.label.ifEmpty { tr("recipe_manager.no_label") }
        val x = list.x + 17
        val end = list.x + list.w - if (row.label.isEmpty()) 4 else renameW + 6
        val count = "${row.size}"
        val fitted = fit(name, end - x - font.width(count) - 6)
        graphics.drawString(font, fitted, x, y + 6, if (row.label.isEmpty()) LABEL_GRAY else WHITE)
        graphics.drawString(font, count, x + font.width(fitted) + 6, y + 6, LABEL_GRAY)
        val overRename = hovered && overRename(row, mouseX)
        if (row.label.isNotEmpty()) {
            val buttonX = list.x + list.w - renameW - 2
            (if (overRename) NineSlice.BUTTON_HOVER else NineSlice.BUTTON).draw(graphics, buttonX, y + 3, renameW, BUTTON)
            graphics.drawString(font, tr("recipe_manager.rename"), buttonX + 5, y + 6, WHITE)
        }
        if (!hovered) return
        if (overRename) tooltip(trLines("recipe_manager.rename.tip"))
        else {
            graphics.fill(list.x, y, list.x + list.w, y + ROW_H, HOVERED)
            if (row.label.isEmpty()) tooltip(trLines("recipe_manager.no_label.tip"))
        }
    }

    /** Points at the recipes of an open group. */
    private fun drawArrow(graphics: GuiGraphicsExtractor, x: Int, y: Int, closed: Boolean) {
        for (i in 0 until 4) {
            if (closed) graphics.fill(x + 1 + i, y + i, x + 2 + i, y + 7 - i, LABEL_GRAY)
            else graphics.fill(x + i, y + 2 + i, x + 7 - i, y + 3 + i, LABEL_GRAY)
        }
    }

    private fun drawRecipe(graphics: GuiGraphicsExtractor, recipe: Recipe, y: Int, hovered: Boolean) {
        val x = list.x + 4
        val arrowX = x + INPUTS * 18 + 1
        val problem = when {
            recipe.isBlank -> tr("recipe_manager.blank")
            recipe.outputs.isEmpty() -> tr("recipe_manager.no_result")
            else -> null
        }
        if (recipe.isBlank) graphics.drawString(font, problem!!, x + 2, y + 6, LABEL_GRAY)
        else {
            IngredientIcons.drawRow(graphics, font, recipe.inputs, x, y + 2, INPUTS)
            Icons.ARROW_RIGHT.draw(graphics, arrowX, y + 2)
            if (problem != null) graphics.drawString(font, fit(problem, OUTPUTS * 18), arrowX + 19, y + 6, PROBLEM)
            else IngredientIcons.drawRow(graphics, font, recipe.outputs, arrowX + 19, y + 2, OUTPUTS)
        }
        if (!hovered) return
        graphics.fill(list.x, y, list.x + list.w, y + ROW_H, HOVERED)
        val pos = recipe.place.pos
        val from = if (recipe.inputs.isEmpty()) emptyList() else listOf(tr("recipe_picker.made_from")) + recipe.inputs.map { IngredientIcons.line(it).string }
        tooltip((problem?.let(::listOf) ?: recipe.outputs.map { IngredientIcons.line(it).string }) + (if (recipe.isBlank) emptyList() else from) + listOfNotNull(
            recipe.label.takeIf { it.isNotEmpty() }?.let { tr("recipe_picker.tag", it) },
            tr("recipe_manager.place", pos.x, pos.y, pos.z, recipe.place.slot + 1),
        ))
    }

    // ---- Input ----

    override fun panelClicked(event: MouseButtonEvent): Boolean {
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
                    if (!memory.closed.remove(row.label)) memory.closed += row.label
                    filter()
                }
            }
            is Row.Set -> {
                menu.note = null
                PlatformServices.clientNetworking.sendToServer(OpenStoredSetPayload(menu.containerId, row.recipe.place, take = hasShiftDownCompat()))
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
        private const val INNER = 218
        private const val WIDTH = INNER + 2 * PAD
        private const val TABS_Y = 24
        private const val SEARCH_Y = 42
        private const val LIST_Y = 60
        private const val ROW_H = 20
        private const val ROWS = 8
        private const val STATUS_Y = LIST_Y + ROWS * ROW_H + 5
        private const val HEIGHT = STATUS_Y + 13
        private const val BUTTON = 14
        /** Item icons a row has room for before and after the arrow. */
        private const val INPUTS = 7
        private const val OUTPUTS = 3
        private const val HOVERED = 0x22FFFFFF
        private const val GROUP = 0x40000000
        private const val SELECTED = 0xFF7CE1FF.toInt()
        private const val NO_NETWORK = 0x888888

        private var lastOpen: Memory? = null
    }
}
