package alsderda.advancednodes.client

import alsderda.advancednodes.config.AnClientConfig
import alsderda.advancednodes.network.AdvancedTerminalStatePayload
import alsderda.advancednodes.network.EncodeCraftingPayload
import alsderda.advancednodes.network.EncodeProcessingPayload
import alsderda.advancednodes.network.RequestTerminalTagsPayload
import alsderda.advancednodes.network.SetFailedCraftReportsPayload
import alsderda.advancednodes.network.TerminalTagsPayload
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.tag.RecipeTags
import alsderda.advancednodes.terminal.EncodeRules
import alsderda.advancednodes.terminal.RecipeSettings
import alsderda.advancednodes.text
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
import damien.nodeworks.compat.buttonNum
import damien.nodeworks.compat.drawString
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.hasControlDownCompat
import damien.nodeworks.compat.hasShiftDownCompat
import damien.nodeworks.compat.renderComponentTooltip
import damien.nodeworks.compat.renderItem
import damien.nodeworks.compat.renderItemDecorations
import damien.nodeworks.item.PortableInventoryTerminalItem
import damien.nodeworks.network.InvTerminalCraftGridActionPayload
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.resource.Resource
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.screen.InventoryTerminalScreen
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.SlicedButton
import damien.nodeworks.script.RecipeIngredient
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.renderer.Rect2i
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import org.lwjgl.glfw.GLFW

/**
 * The Advanced Terminal's additions to Nodeworks' Inventory Terminal screen, driven by
 * `InventoryTerminalScreenMixin`. Right of the crafting area: a **Crafting** and a
 * **Processing** tab that switch the crafting area, and **Save**, which puts the recipe in
 * Advanced storage on the network. Next to them what the recipe takes: **Substitutions** and
 * **Metadata**. Left of the window, on the wireless one only, whether it reports failed crafts.
 * The Processing tab adds the recipe tag, and its own meaning to Nodeworks' clear button.
 *
 * The Processing tab lays out up to 27 inputs and nine outputs as ghost slots, three rows of
 * them on screen at a time and scrolled together as in the Processing Set editor: click
 * with an item to place it (its count), right-click to add one, or the fluid of a filled bucket,
 * right-click empty-handed to take one away, click empty-handed to clear, scroll to change a count, middle-click an
 * output to mark it as chance-based. JEI's [+] fills them from a machine recipe, and items can be
 * dragged in from JEI one at a time. Nothing in the
 * ghost slots is real, the server only reads the layout when Save is pressed. Switching to
 * Processing puts what is in the real crafting grid back into the network.
 */
object AdvancedTerminalClient {

    /** Server answers per container id: is this menu an advanced one. */
    private val confirmed = HashMap<Int, Boolean>()
    /** Whether the open wireless terminal reports failed crafts. */
    private var reports = false
    private var reportButton: AbstractWidget? = null

    /** The Processing tab's layout, kept for the session so reopening keeps the draft. */
    val inputs: Array<RecipeIngredient> = Array(EncodeRules.INPUTS) { GhostSlots.EMPTY }
    val outputs: Array<RecipeIngredient> = Array(EncodeRules.OUTPUTS) { GhostSlots.EMPTY }
    /** Outputs the machine only sometimes makes, a job never waits for those. */
    val optional = BooleanArray(EncodeRules.OUTPUTS)
    /** The first row on screen. */
    private var topRow = 0
        set(value) {
            field = value.coerceIn(0, EncodeRules.ROWS - VISIBLE_ROWS)
        }
    private var draggingBar = false
    var recipeTag: String = ""
        private set
    var processing: Boolean = false
        private set
    /** Of the open tab. */
    private var settings: RecipeSettings
        get() = if (processing) AnClientConfig.processingSettings else AnClientConfig.craftingSettings
        set(value) = if (processing) AnClientConfig.processingSettings = value else AnClientConfig.craftingSettings = value

    /** Not one of the screen's widgets: it lies over the last row of the grid, which Nodeworks
     *  draws and clicks before its widgets' turn, so it is drawn last and clicked first here. */
    private var tagBox: EditBox? = null
    private val tagList by lazy { TagDropdown(Minecraft.getInstance().font, { tr("tag_list.labels") }, { tagBox }) }
    private var buildFor: Boolean? = null
    /** An item from JEI is at the mouse, nothing is drawn over it. */
    var jeiDrag = false
    private var buttons: List<AbstractWidget> = emptyList()

    private const val BTN = 16
    /** The two button columns, right of the output slot. */
    private const val SIDE_X = 3 * 18 + 16 + 18 + 4
    private const val SIDE2_X = SIDE_X + BTN + 1
    /** Nodeworks' own buttons, left of the grid. The first one clears it. */
    private const val LEFT_X = -18
    private const val VISIBLE_ROWS = 3
    private const val VISIBLE_INPUTS = VISIBLE_ROWS * EncodeRules.COLUMNS
    /** Left of the real grid's output slot, to leave room for the bar. */
    private const val OUTPUT_X = 3 * 18 + 9
    /** The bar right of the outputs, with room for a chevron at each end. */
    private const val BAR_X = OUTPUT_X + 18 + 1
    private const val BAR_Y = 4
    private const val BAR_W = 6
    private const val BAR_H = 3 * 18 - 8
    private const val CHEVRON = 0xFFDDDDDD.toInt()
    private const val LABEL = 0xFFFFFFFF.toInt()

    /** The player left the world. Items with data may point into its registries, sending them to
     *  another world would end the connection. */
    fun leftWorld() {
        confirmed.clear()
        CraftingGhosts.reset()
        for (slots in listOf(inputs, outputs)) for (i in slots.indices) if (!slots[i].stack.componentsPatch.isEmpty) slots[i] = GhostSlots.EMPTY
        for (i in optional.indices) if (outputs[i].isEmpty) optional[i] = false
    }

    fun applyState(payload: AdvancedTerminalStatePayload) {
        CraftingGhosts.reset()
        confirmed[payload.containerId] = payload.advanced
        reports = payload.reportsFailedCrafts
        if (confirmed.size > 16) confirmed.keys.filter { it != payload.containerId }.take(confirmed.size - 16).forEach(confirmed::remove)
        val screen = Minecraft.getInstance().screen as? InventoryTerminalScreen ?: return
        if (screen.menu.containerId != payload.containerId) return
        if (buildFor != payload.advanced) (screen as AdvancedTerminalScreenHost).advancedNodesRebuild()
    }

    /** The server's word when it has arrived, the client's best guess until then. */
    fun isAdvanced(menu: InventoryTerminalMenu): Boolean {
        confirmed[menu.containerId]?.let { return it }
        val mc = Minecraft.getInstance()
        val pos = menu.terminalPos
        if (!menu.hasCrystalSlot && pos != null) {
            return mc.level?.let { AnBlocks.isAdvancedTerminal(it.getBlockState(pos).block) } ?: false
        }
        val player = mc.player ?: return false
        val held = listOf(player.mainHandItem, player.offhandItem).firstOrNull { it.item is PortableInventoryTerminalItem }
            ?: (0 until player.inventory.containerSize).map { player.inventory.getItem(it) }
                .firstOrNull { it.item is PortableInventoryTerminalItem }
        return held != null && AnItems.isAdvancedWirelessTerminal(held.item)
    }

    // ---- Widgets ------------------------------------------------------------

    /** The widgets for this screen build, empty when it is an ordinary terminal or the
     *  crafting area is collapsed. */
    fun widgets(menu: InventoryTerminalMenu, font: Font, craftX: Int, craftY: Int, collapsed: Boolean): List<AbstractWidget> {
        val advanced = isAdvanced(menu)
        buildFor = advanced
        tagBox = null
        jeiDrag = false
        buttons = emptyList()
        if (!advanced || collapsed) return emptyList()
        val x = craftX + SIDE_X
        val out = ArrayList<AbstractWidget>()
        out += ItemIconButton(x, craftY + 1, BTN, ItemStack(Items.CRAFTING_TABLE), text("terminal.crafting_tab"), selected = !processing) {
            setProcessing(menu, false)
        }
        out += ItemIconButton(x, craftY + 19, BTN, ItemStack(AnItems.ADVANCED_PROCESSING_SET), text("terminal.processing_tab"), selected = processing) {
            setProcessing(menu, true)
        }
        out += SlicedButton.create(x, craftY + 37, BTN, BTN, "", Icons.CHECKMARK) { _ -> save(menu) }
        out += SettingButton(craftX + SIDE2_X, craftY + 1, BTN, text("terminal.substitutions"), { if (settings.substitutions) Icons.SUBSTITUTIONS_ON else Icons.SUBSTITUTIONS_OFF }) {
            settings = settings.copy(substitutions = !settings.substitutions)
        }
        out += SettingButton(craftX + SIDE2_X, craftY + 19, BTN, text("terminal.metadata"), { if (settings.metadataAny) Icons.FILTER_ANY_NBT else Icons.FILTER_NBT }) {
            settings = settings.copy(metadataAny = !settings.metadataAny)
        }
        if (processing) {
            out += ItemIconButton(craftX + SIDE2_X, craftY + 37, BTN, ItemStack(Items.NAME_TAG), text("terminal.recipe_tag"), selected = false) { toggleTagBox(menu) }
            out += SlicedButton.create(craftX + LEFT_X, craftY + 1, BTN, BTN, "", Icons.CRAFTING_GRID_CLEAR) { _ -> clear() }
            val box = EditBox(font, craftX, craftY - 16, 3 * 18 + 16 + 18, 14, text("terminal.recipe_tag")).also {
                it.setMaxLength(RecipeTags.MAX_LENGTH)
                it.setBordered(true)
                it.setTextColor(LABEL)
                it.setHint(text("terminal.tag_hint").withStyle(ChatFormatting.DARK_GRAY))
                it.value = recipeTag
                it.setResponder { text ->
                    recipeTag = RecipeTags.normalize(text)
                    tagList.typed()
                }
                it.visible = false
            }
            tagBox = box
            tagList.typed()
        }
        buttons = out
        return out
    }

    /** Whether Nodeworks' button at [x], [y] makes way for the Processing tab's own clear button. */
    fun replaces(craftX: Int, craftY: Int, x: Int, y: Int): Boolean = hidesGrid() && x == craftX + LEFT_X && y == craftY + 1

    /** Whether the mouse is over the Processing tab's clear button, which Nodeworks would call its own. */
    fun overClear(craftX: Int, craftY: Int, collapsed: Boolean, mx: Int, my: Int): Boolean =
        !collapsed && hidesGrid() && mx in craftX + LEFT_X until craftX + LEFT_X + BTN && my in craftY + 1 until craftY + 1 + BTN

    /** Whether the buttons can be clicked, not while the craft dialogue lies over them. */
    fun buttonsActive(on: Boolean) = (buttons + listOfNotNull(reportButton)).forEach { it.active = on }

    /** The wireless terminal's switch for failed crafts in the chat, below Nodeworks' last side
     *  button at [lastX] and [lastY]. There with the crafting area collapsed too. */
    fun reportButton(menu: InventoryTerminalMenu, lastX: Int, lastY: Int): AbstractWidget? {
        reportButton = if (!menu.hasCrystalSlot || !isAdvanced(menu)) null else
            SideToggle(lastX, lastY + SideToggle.SIZE + SideToggle.GAP, SideIcon.FAILED_CRAFTS::draw, text("terminal.reports"), { if (reports) SideMark.ON else SideMark.OFF }) {
                reports = !reports
                PlatformServices.clientNetworking.sendToServer(SetFailedCraftReportsPayload(menu.containerId, reports))
            }
        return reportButton
    }

    fun reportArea(): Rect2i? = reportButton?.let { Rect2i(it.x, it.y, it.width, it.height) }

    fun drawReportTooltip(graphics: GuiGraphicsExtractor, font: Font, mouseX: Int, mouseY: Int) {
        if (reportArea()?.contains(mouseX, mouseY) != true) return
        drawTip(graphics, font, trLines(if (reports) "terminal.reports.on.tip" else "terminal.reports.off.tip"), mouseX, mouseY)
    }

    private fun drawTip(graphics: GuiGraphicsExtractor, font: Font, lines: List<String>, mouseX: Int, mouseY: Int) =
        graphics.renderComponentTooltip(font, lines.map { Component.literal(it) }.mapIndexed { i, c -> if (i == 0) c else c.withStyle(ChatFormatting.GRAY) }, mouseX, mouseY)

    private fun clear() {
        inputs.fill(GhostSlots.EMPTY)
        outputs.fill(GhostSlots.EMPTY)
        optional.fill(false)
        topRow = 0
        recipeTag = ""
        tagBox?.value = ""
    }

    /** Lay out a recipe, the tag is kept so a series of recipes can share one. Equal
     *  ingredients are merged when there are more than fit. */
    fun layOut(newInputs: List<RecipeIngredient>, newOutputs: List<RecipeIngredient>, chance: BooleanArray) {
        // A recipe that would need scrolling is merged first.
        val ins = GhostSlots.fit(newInputs, VISIBLE_INPUTS, EncodeRules.INPUTS)
        topRow = 0
        inputs.indices.forEach { inputs[it] = ins.getOrElse(it) { GhostSlots.EMPTY } }
        outputs.indices.forEach {
            outputs[it] = newOutputs.getOrElse(it) { GhostSlots.EMPTY }
            optional[it] = !outputs[it].isEmpty && chance.getOrElse(it) { false }
        }
        // A set needs one output it can count on.
        if (outputs.indices.none { !outputs[it].isEmpty && !optional[it] }) optional.fill(false)
    }

    fun transferTo(menu: InventoryTerminalMenu, processing: Boolean) {
        // JEI restores the screen after the transfer, before crafting ghosts may arrive.
        val screen = InventoryTerminalScreen.activeScreen?.takeIf { it.menu === menu }
        (screen as? AdvancedTerminalScreenHost)?.advancedNodesFocusGrid()
        setProcessing(menu, processing)
    }

    private fun setProcessing(menu: InventoryTerminalMenu, on: Boolean) {
        if (processing == on) return
        processing = on
        if (on) {
            // The real grid is hidden on the Processing tab, so its items go back to the network.
            PlatformServices.clientNetworking.sendToServer(InvTerminalCraftGridActionPayload(menu.containerId, 1))
        }
        (Minecraft.getInstance().screen as? AdvancedTerminalScreenHost)?.advancedNodesRebuild()
    }

    private fun EditBox.covers(mx: Int, my: Int) = visible && mx in x until x + width && my in y until y + height

    /** Whether the open tag field or its list lies over whatever else is there. */
    fun overTagField(mx: Int, my: Int): Boolean = tagBox?.covers(mx, my) == true || tagList.covers(mx, my)

    fun drawTagField(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        val box = tagBox?.takeIf { it.visible } ?: return
        graphics.nextStratum()
        box.extractRenderState(graphics, mouseX, mouseY, partialTick)
        tagList.draw(graphics, mouseX, mouseY)
    }

    fun showTags(payload: TerminalTagsPayload) {
        if (Minecraft.getInstance().player?.containerMenu?.containerId == payload.containerId) tagList.known = payload.tags
    }

    private fun toggleTagBox(menu: InventoryTerminalMenu) {
        val box = tagBox ?: return
        if (box.visible) return closeTagBox()
        box.visible = true
        box.isFocused = true
        tagList.reopen()
        PlatformServices.clientNetworking.sendToServer(RequestTerminalTagsPayload(menu.containerId))
    }

    private fun closeTagBox() {
        tagBox?.let { it.visible = false; it.isFocused = false }
    }

    private fun save(menu: InventoryTerminalMenu) {
        if (!processing) {
            PlatformServices.clientNetworking.sendToServer(EncodeCraftingPayload(menu.containerId, settings))
            return
        }
        closeTagBox()
        PlatformServices.clientNetworking.sendToServer(
            EncodeProcessingPayload(menu.containerId, inputs.toList(), outputs.toList(), optional.copyOf(), recipeTag, settings)
        )
    }

    // ---- Drawing ------------------------------------------------------------

    private fun inputPos(craftX: Int, craftY: Int, i: Int) = intArrayOf(craftX + (i % 3) * 18, craftY + (i / 3) * 18)
    private fun outputPos(craftX: Int, craftY: Int, i: Int) = intArrayOf(craftX + OUTPUT_X, craftY + i * 18)

    fun drawBackground(menu: InventoryTerminalMenu, graphics: GuiGraphicsExtractor, font: Font, craftX: Int, craftY: Int, collapsed: Boolean) {
        if (collapsed || buildFor != true) return
        if (!processing) return CraftingGhosts.draw(menu, graphics, font, craftX, craftY)
        NineSlice.PANEL_INSET.draw(graphics, craftX - 2, craftY - 2, 3 * 18 + 16 + 18 + 4, 3 * 18 + 4)
        for (cell in 0 until VISIBLE_INPUTS) {
            val (x, y) = inputPos(craftX, craftY, cell).toList()
            NineSlice.SLOT.draw(graphics, x, y, 18, 18)
            drawGhost(graphics, font, asUsed(inputs[inputAt(cell)]), x, y)
        }
        for (cell in 0 until VISIBLE_ROWS) {
            val (x, y) = outputPos(craftX, craftY, cell).toList()
            val i = topRow + cell
            NineSlice.SLOT.draw(graphics, x, y, 18, 18)
            drawGhost(graphics, font, outputs[i], x, y)
            if (optional[i] && !outputs[i].isEmpty) graphics.drawString(font, "?", x + 2, y + 1, 0xFFFFCC44.toInt(), true)
        }
        drawBar(graphics, craftX + BAR_X, craftY + BAR_Y)
        graphics.drawString(font, "\u2192", craftX + 3 * 18 + 1, craftY + 18 + 4, 0xFFAAAAAA.toInt())
    }

    /** A chevron at an end says that something lies beyond the rows on screen. */
    private fun drawBar(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
        NineSlice.SCROLLBAR_TRACK.draw(graphics, x, y, BAR_W, BAR_H)
        val thumb = BAR_H * VISIBLE_ROWS / EncodeRules.ROWS
        NineSlice.SCROLLBAR_THUMB.draw(graphics, x, y + (BAR_H - thumb) * topRow / (EncodeRules.ROWS - VISIBLE_ROWS), BAR_W, thumb)
        fun filled(rows: IntRange) = rows.any { row ->
            !outputs[row].isEmpty || (0 until EncodeRules.COLUMNS).any { !inputs[row * EncodeRules.COLUMNS + it].isEmpty }
        }
        val middle = x + BAR_W / 2
        for (i in 0 until 3) {
            if (filled(0 until topRow)) graphics.fill(middle - i, y - 4 + i, middle + i + 1, y - 3 + i, CHEVRON)
            if (filled(topRow + VISIBLE_ROWS until EncodeRules.ROWS)) graphics.fill(middle - i, y + BAR_H + 3 - i, middle + i + 1, y + BAR_H + 4 - i, CHEVRON)
        }
    }

    private fun inputAt(cell: Int) = topRow * EncodeRules.COLUMNS + cell

    private fun overBar(craftX: Int, craftY: Int, mx: Int, my: Int) =
        mx in craftX + BAR_X until craftX + BAR_X + BAR_W && my in craftY + BAR_Y until craftY + BAR_Y + BAR_H

    private fun scrollTo(craftY: Int, my: Int) {
        val at = ((my - craftY - BAR_Y).toFloat() / BAR_H).coerceIn(0f, 0.999f)
        topRow = (at * (EncodeRules.ROWS - VISIBLE_ROWS + 1)).toInt()
    }

    private fun drawGhost(graphics: GuiGraphicsExtractor, font: Font, ghost: RecipeIngredient, x: Int, y: Int) {
        if (!ghost.isEmpty) IngredientIcons.drawWithCount(graphics, font, ghost, x + 1, y + 1, ::compact)
    }

    /** Without substitutions a recipe only takes the item it shows, not the others of its tag. */
    private fun asUsed(input: RecipeIngredient) = if (settings.substitutions) input else input.copy(tag = null)

    private fun compact(n: Int): String = if (n >= 1000) "${n / 1000}k" else n.toString()

    /** Which ghost slot the mouse is over, scrolling counted in: inputs from 0, outputs from 100, -1 none. */
    private fun slotAt(craftX: Int, craftY: Int, mx: Int, my: Int): Int {
        for (cell in 0 until VISIBLE_INPUTS) {
            val (x, y) = inputPos(craftX, craftY, cell).toList()
            if (mx in x until x + 18 && my in y until y + 18) return inputAt(cell)
        }
        for (cell in 0 until VISIBLE_ROWS) {
            val (x, y) = outputPos(craftX, craftY, cell).toList()
            if (mx in x until x + 18 && my in y until y + 18) return 100 + topRow + cell
        }
        return -1
    }

    private fun inArea(craftX: Int, craftY: Int, mx: Int, my: Int): Boolean =
        mx in craftX - 2 until craftX + 3 * 18 + 16 + 18 + 2 && my in craftY - 2 until craftY + 3 * 18 + 2

    /** Whether the Processing tab's slots are there, over those of the real crafting grid. */
    fun coversGrid(craftX: Int, craftY: Int, collapsed: Boolean, mx: Int, my: Int): Boolean =
        !collapsed && processing && buildFor == true && inArea(craftX, craftY, mx, my)

    /** Whether the real crafting grid is hidden under the Processing tab. */
    fun hidesGrid(): Boolean = processing && buildFor == true

    fun drawHover(graphics: GuiGraphicsExtractor, craftX: Int, craftY: Int, collapsed: Boolean, mx: Int, my: Int) {
        if (jeiDrag || !coversGrid(craftX, craftY, collapsed, mx, my) || overTagField(mx, my)) return
        val slot = slotAt(craftX, craftY, mx, my)
        if (slot < 0) return
        val (x, y) = (if (slot >= 100) outputPos(craftX, craftY, slot - 100 - topRow) else inputPos(craftX, craftY, slot - inputAt(0))).toList()
        graphics.fill(x + 1, y + 1, x + 17, y + 17, 0x80FFFFFF.toInt())
    }

    fun drawCarried(graphics: GuiGraphicsExtractor, font: Font, carried: ItemStack, mouseX: Int, mouseY: Int) {
        if (carried.isEmpty) return
        graphics.nextStratum()
        graphics.renderItem(carried, mouseX - 8, mouseY - 8)
        graphics.renderItemDecorations(font, carried, mouseX - 8, mouseY - 8)
    }

    fun drawTooltips(menu: InventoryTerminalMenu, graphics: GuiGraphicsExtractor, font: Font, craftX: Int, craftY: Int, collapsed: Boolean, mouseX: Int, mouseY: Int) {
        if (jeiDrag || collapsed || buildFor != true || overTagField(mouseX, mouseY)) return
        fun over(x: Int, y: Int) = mouseX in x until x + BTN && mouseY in y until y + BTN
        val col1 = craftX + SIDE_X
        val col2 = craftX + SIDE2_X
        val lines: List<String>? = when {
            over(col1, craftY + 1) -> trLines("terminal.crafting_tab")
            over(col1, craftY + 19) ->
                if (processing) trLines("terminal.processing_tab")
                else trLines("terminal.processing_tab.tip")
            over(col1, craftY + 37) ->
                if (processing) trLines("terminal.save_processing.tip")
                else trLines("terminal.save_crafting.tip")
            over(col2, craftY + 1) -> if (settings.substitutions) trLines("terminal.substitutions.on.tip") else trLines("terminal.substitutions.off.tip")
            over(col2, craftY + 19) -> if (settings.metadataAny) trLines("terminal.metadata.any.tip") else trLines("terminal.metadata.exact.tip")
            processing && over(col2, craftY + 37) -> if (recipeTag.isEmpty()) trLines("terminal.no_recipe_tag.tip") else trLines("terminal.recipe_tag.tip", recipeTag)
            processing && over(craftX + LEFT_X, craftY + 1) -> trLines("terminal.clear")
            else -> null
        }
        if (lines != null) {
            drawTip(graphics, font, lines, mouseX, mouseY)
            return
        }
        if (!processing) {
            CraftingGhosts.tooltip(menu, craftX, craftY, mouseX, mouseY)?.let { graphics.renderComponentTooltip(font, it, mouseX, mouseY) }
            return
        }
        val slot = slotAt(craftX, craftY, mouseX, mouseY)
        if (slot < 0) return
        val ghost = if (slot >= 100) outputs[slot - 100] else asUsed(inputs[slot])
        val tip = ArrayList<Component>()
        if (!ghost.isEmpty) tip += IngredientIcons.line(ghost)
        tip += text(if (slot >= 100) "terminal.output" else "terminal.input").withStyle(ChatFormatting.GRAY)
        ghost.tagKey?.let { tip += text("terminal.any_of_tag", it).withStyle(ChatFormatting.GOLD) }
        if (slot >= 100 && optional[slot - 100]) tip += text("terminal.chance_output").withStyle(ChatFormatting.GOLD)
        tip += text("terminal.slot.fill").withStyle(ChatFormatting.DARK_GRAY)
        tip += text("terminal.slot.fluid").withStyle(ChatFormatting.DARK_GRAY)
        tip += text(if (ghost.resource != null) "terminal.slot.empty_fluid" else "terminal.slot.empty").withStyle(ChatFormatting.DARK_GRAY)
        if (ghost.resource != null) tip += text("terminal.slot.scroll_fluid").withStyle(ChatFormatting.DARK_GRAY)
        if (slot >= 100) tip += text("terminal.slot.chance").withStyle(ChatFormatting.DARK_GRAY)
        graphics.renderComponentTooltip(font, tip, mouseX, mouseY)
    }

    // ---- Input --------------------------------------------------------------

    /** True when the click was the Processing tab's. */
    fun mouseClicked(menu: InventoryTerminalMenu, craftX: Int, craftY: Int, collapsed: Boolean, event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (collapsed || buildFor != true) return false
        val mx = event.mouseX.toInt()
        val my = event.mouseY.toInt()
        tagBox?.takeIf { it.visible }?.let { box ->
            if (tagList.click(mx, my)) return true
            if (box.covers(mx, my)) {
                box.isFocused = true
                tagList.reopen()
                box.mouseClicked(event, doubleClick)
                return true
            }
            // The button closes it itself.
            if (!overTagButton(craftX, craftY, mx, my)) closeTagBox()
        }
        if (!processing || !inArea(craftX, craftY, mx, my)) return false
        if (overBar(craftX, craftY, mx, my)) {
            draggingBar = true
            scrollTo(craftY, my)
            return true
        }
        val slot = slotAt(craftX, craftY, mx, my)
        if (slot < 0) return true
        val array = if (slot >= 100) outputs else inputs
        val index = if (slot >= 100) slot - 100 else slot
        if (event.buttonNum == 2) {
            if (slot >= 100 && !outputs[index].isEmpty) optional[index] = !optional[index]
            return true
        }
        array[index] = GhostSlots.click(array[index], menu.carried, event.buttonNum == 1)
        if (slot >= 100 && outputs[index].isEmpty) optional[index] = false
        return true
    }

    private fun overTagButton(craftX: Int, craftY: Int, mx: Int, my: Int) =
        mx in craftX + SIDE2_X until craftX + SIDE2_X + BTN && my in craftY + 37 until craftY + 37 + BTN

    fun mouseDragged(craftY: Int, event: MouseButtonEvent): Boolean {
        if (draggingBar) scrollTo(craftY, event.mouseY.toInt())
        return draggingBar
    }

    fun mouseReleased(): Boolean {
        val dragged = draggingBar
        draggingBar = false
        return tagList.release() || dragged
    }

    /** Either [stack], or [resource] with an empty stack. */
    data class HoveredGhost(val stack: ItemStack, val resource: Resource?, val x: Int, val y: Int)

    fun hoveredGhost(menu: InventoryTerminalMenu, craftX: Int, craftY: Int, mx: Int, my: Int): HoveredGhost? {
        if (buildFor != true || tagBox?.let { it.visible && it.isFocused } == true || overTagField(mx, my)) return null
        if (!processing) return CraftingGhosts.hoveredGhost(menu, craftX, craftY, mx, my)
        val slot = slotAt(craftX, craftY, mx, my)
        if (slot < 0) return null
        val ghost = if (slot >= 100) outputs[slot - 100] else inputs[slot]
        if (ghost.isEmpty) return null
        val (x, y) = if (slot >= 100) outputPos(craftX, craftY, slot - 100 - topRow) else inputPos(craftX, craftY, slot - inputAt(0))
        return HoveredGhost(ghost.stack, ghost.resource, x, y)
    }

    /** A ghost slot an item or fluid can be dropped on, by its top left corner (18 wide). */
    class DropSlot(val x: Int, val y: Int, val drop: (RecipeIngredient) -> Unit)

    /** The Processing tab's slots while they are on screen. What is dropped replaces what is
     *  there, the same again adds to it. */
    fun dropSlots(craftX: Int, craftY: Int, collapsed: Boolean): List<DropSlot> {
        if (collapsed || buildFor != true || !processing) return emptyList()
        // Where a drop goes is read when it lands, the rows may have been scrolled by then.
        return (0 until VISIBLE_INPUTS).map { cell ->
            val (x, y) = inputPos(craftX, craftY, cell).toList()
            DropSlot(x, y) { inputs[inputAt(cell)] = GhostSlots.drop(inputs[inputAt(cell)], it) }
        } + (0 until VISIBLE_ROWS).map { cell ->
            val (x, y) = outputPos(craftX, craftY, cell).toList()
            DropSlot(x, y) { outputs[topRow + cell] = GhostSlots.drop(outputs[topRow + cell], it) }
        }
    }

    fun mouseScrolled(craftX: Int, craftY: Int, collapsed: Boolean, mouseX: Double, mouseY: Double, scrollY: Double): Boolean {
        if (collapsed || buildFor != true || !processing) return false
        if (tagList.scroll(mouseX.toInt(), mouseY.toInt(), scrollY)) return true
        val slot = slotAt(craftX, craftY, mouseX.toInt(), mouseY.toInt())
        if (slot < 0 && !inArea(craftX, craftY, mouseX.toInt(), mouseY.toInt())) return false
        val array = if (slot >= 100) outputs else inputs
        val index = if (slot >= 100) slot - 100 else slot
        // Over an item it changes the count, anywhere else it scrolls the rows.
        if (slot < 0 || array[index].isEmpty) {
            topRow += if (scrollY > 0) -1 else 1
            return true
        }
        val step = when {
            array[index].resource != null && hasControlDownCompat() && hasShiftDownCompat() -> 10_000
            array[index].resource == null || hasControlDownCompat() -> 1
            hasShiftDownCompat() -> 10
            else -> 100
        }
        array[index] = GhostSlots.scroll(array[index], scrollY > 0, step)
        if (slot >= 100 && outputs[index].isEmpty) optional[index] = false
        return true
    }

    fun keyPressed(event: KeyEvent): Boolean {
        val box = tagBox ?: return false
        if (!box.visible || !box.isFocused) return false
        if (tagList.key(event.key)) return true
        if (event.key == GLFW.GLFW_KEY_ESCAPE || event.key == GLFW.GLFW_KEY_ENTER || event.key == GLFW.GLFW_KEY_KP_ENTER) {
            closeTagBox()
            return true
        }
        box.keyPressed(event)
        return true
    }

    fun charTyped(event: CharacterEvent): Boolean {
        val box = tagBox ?: return false
        if (!box.visible || !box.isFocused) return false
        box.charTyped(event)
        return true
    }
}

/** Implemented by the Inventory Terminal screen through Advanced Nodes' Mixin. */
interface AdvancedTerminalScreenHost {
    fun advancedNodesHoveredGhost(mx: Int, my: Int): AdvancedTerminalClient.HoveredGhost?
    fun advancedNodesFocusGrid()
    fun advancedNodesRebuild()
    fun advancedNodesDropSlots(): List<AdvancedTerminalClient.DropSlot>
}
