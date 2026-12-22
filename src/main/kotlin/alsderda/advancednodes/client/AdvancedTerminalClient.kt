package alsderda.advancednodes.client

import alsderda.advancednodes.network.AdvancedTerminalStatePayload
import alsderda.advancednodes.network.EncodeCraftingPayload
import alsderda.advancednodes.network.EncodeProcessingPayload
import alsderda.advancednodes.network.RequestTerminalTagsPayload
import alsderda.advancednodes.network.TerminalTagsPayload
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.tag.RecipeTags
import alsderda.advancednodes.terminal.EncodeRules
import damien.nodeworks.compat.buttonNum
import damien.nodeworks.compat.drawString
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderComponentTooltip
import damien.nodeworks.compat.renderItem
import damien.nodeworks.compat.renderItemDecorations
import damien.nodeworks.item.PortableInventoryTerminalItem
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.Icons
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.screen.NineSlice
import damien.nodeworks.screen.widget.SlicedButton
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items

/**
 * The Advanced Terminal's additions to Nodeworks' Inventory Terminal screen, driven by
 * `InventoryTerminalScreenMixin`. Right of the crafting area: a **Crafting** and a
 * **Processing** tab that switch the crafting area, and **Save**, which puts the recipe in
 * Advanced storage on the network. The Processing tab adds the recipe tag and a clear button.
 *
 * The Processing tab lays out up to nine inputs and three outputs as ghost slots: click
 * with an item to place it (its count), right-click to add one, right-click empty-handed
 * to take one away, click empty-handed to clear, scroll to change a count, middle-click an
 * output to mark it as chance-based. JEI's [+] fills them from any recipe, and items can be
 * dragged in from JEI one at a time. Nothing in the
 * ghost slots is real, the server only reads the layout when Save is pressed. Switching to
 * Processing puts what is in the real crafting grid back into the network.
 */
object AdvancedTerminalClient {

    /** Server answers per container id: is this menu an advanced one. */
    private val confirmed = HashMap<Int, Boolean>()

    /** The Processing tab's layout, kept for the session so reopening keeps the draft. */
    val inputs: Array<ItemStack> = Array(EncodeRules.INPUTS) { ItemStack.EMPTY }
    val outputs: Array<ItemStack> = Array(EncodeRules.OUTPUTS) { ItemStack.EMPTY }
    /** Outputs the machine only sometimes makes, a job never waits for those. */
    val optional = BooleanArray(EncodeRules.OUTPUTS)
    var recipeTag: String = ""
        private set
    var processing: Boolean = false
        private set

    /** Not one of the screen's widgets: it lies over the last row of the grid, which Nodeworks
     *  draws and clicks before its widgets' turn, so it is drawn last and clicked first here. */
    private var tagBox: EditBox? = null
    private val tagList by lazy { TagDropdown(Minecraft.getInstance().font, { "Tags" }, { tagBox }) }
    private var buildFor: Boolean? = null

    private const val BTN = 16
    /** The two button columns, right of the output slot. */
    private const val SIDE_X = 3 * 18 + 16 + 18 + 4
    private const val SIDE2_X = SIDE_X + BTN + 1
    private const val LABEL = 0xFFFFFFFF.toInt()

    fun applyState(payload: AdvancedTerminalStatePayload) {
        confirmed[payload.containerId] = payload.advanced
        if (confirmed.size > 16) confirmed.keys.filter { it != payload.containerId }.take(confirmed.size - 16).forEach(confirmed::remove)
        val screen = Minecraft.getInstance().screen as? damien.nodeworks.screen.InventoryTerminalScreen ?: return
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
        if (!advanced || collapsed) return emptyList()
        val x = craftX + SIDE_X
        val out = ArrayList<AbstractWidget>()
        out += ItemIconButton(x, craftY + 1, BTN, ItemStack(Items.CRAFTING_TABLE), Component.literal("Crafting tab"), selected = !processing) {
            setProcessing(menu, false)
        }
        out += ItemIconButton(x, craftY + 19, BTN, ItemStack(AnItems.ADVANCED_PROCESSING_SET), Component.literal("Processing tab"), selected = processing) {
            setProcessing(menu, true)
        }
        out += SlicedButton.create(x, craftY + 37, BTN, BTN, "", Icons.CHECKMARK) { _ -> save(menu) }
        if (processing) {
            out += ItemIconButton(craftX + SIDE2_X, craftY + 1, BTN, ItemStack(Items.NAME_TAG), Component.literal("Recipe tag"), selected = false) { toggleTagBox(menu) }
            out += SlicedButton.create(craftX + SIDE2_X, craftY + 19, BTN, BTN, "", Icons.CRAFTING_GRID_CLEAR) { _ -> clear() }
            val box = EditBox(font, craftX, craftY - 16, 3 * 18 + 16 + 18, 14, Component.literal("Recipe tag")).also {
                it.setMaxLength(RecipeTags.MAX_LENGTH)
                it.setBordered(true)
                it.setTextColor(LABEL)
                it.setHint(Component.literal("Tag, e.g. smelting").withStyle(ChatFormatting.DARK_GRAY))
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
        return out
    }

    private fun clear() {
        inputs.fill(ItemStack.EMPTY)
        outputs.fill(ItemStack.EMPTY)
        optional.fill(false)
        recipeTag = ""
        tagBox?.value = ""
    }

    /** Whether JEI's [+] should fill the Processing tab of [menu] instead of doing what
     *  Nodeworks does with it. */
    fun takesRecipes(menu: InventoryTerminalMenu): Boolean = processing && isAdvanced(menu)

    /** Lay out a recipe, the tag is kept so a series of recipes can share one. Equal
     *  stacks are merged when there are more than fit. */
    fun layOut(newInputs: List<ItemStack>, newOutputs: List<ItemStack>, chance: BooleanArray) {
        val ins = GhostSlots.fit(newInputs, EncodeRules.INPUTS)
        inputs.indices.forEach { inputs[it] = ins.getOrElse(it) { ItemStack.EMPTY } }
        outputs.indices.forEach {
            outputs[it] = newOutputs.getOrElse(it) { ItemStack.EMPTY }
            optional[it] = !outputs[it].isEmpty && chance.getOrElse(it) { false }
        }
        // A set needs one output it can count on.
        if (outputs.indices.none { !outputs[it].isEmpty && !optional[it] }) optional.fill(false)
    }

    private fun setProcessing(menu: InventoryTerminalMenu, on: Boolean) {
        if (processing == on) return
        processing = on
        if (on) {
            // The real grid is hidden on the Processing tab, so its items go back to the network.
            PlatformServices.clientNetworking.sendToServer(damien.nodeworks.network.InvTerminalCraftGridActionPayload(menu.containerId, 1))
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
            PlatformServices.clientNetworking.sendToServer(EncodeCraftingPayload(menu.containerId))
            return
        }
        closeTagBox()
        PlatformServices.clientNetworking.sendToServer(
            EncodeProcessingPayload(menu.containerId, inputs.map { it.copy() }, outputs.map { it.copy() }, optional.copyOf(), recipeTag)
        )
    }

    // ---- Drawing ------------------------------------------------------------

    private fun inputPos(craftX: Int, craftY: Int, i: Int) = intArrayOf(craftX + (i % 3) * 18, craftY + (i / 3) * 18)
    private fun outputPos(craftX: Int, craftY: Int, i: Int) = intArrayOf(craftX + 3 * 18 + 16, craftY + i * 18)

    fun drawBackground(menu: InventoryTerminalMenu, graphics: GuiGraphicsExtractor, font: Font, craftX: Int, craftY: Int, collapsed: Boolean) {
        if (collapsed || !processing || buildFor != true) return
        NineSlice.PANEL_INSET.draw(graphics, craftX - 2, craftY - 2, 3 * 18 + 16 + 18 + 4, 3 * 18 + 4)
        for (i in inputs.indices) {
            val (x, y) = inputPos(craftX, craftY, i).toList()
            NineSlice.SLOT.draw(graphics, x, y, 18, 18)
            drawGhost(graphics, font, inputs[i], x, y)
        }
        for (i in outputs.indices) {
            val (x, y) = outputPos(craftX, craftY, i).toList()
            NineSlice.SLOT.draw(graphics, x, y, 18, 18)
            drawGhost(graphics, font, outputs[i], x, y)
            if (optional[i] && !outputs[i].isEmpty) graphics.drawString(font, "?", x + 2, y + 1, 0xFFFFCC44.toInt(), true)
        }
        graphics.drawString(font, "\u2192", craftX + 3 * 18 + 4, craftY + 18 + 4, 0xFFAAAAAA.toInt())
    }

    private fun drawGhost(graphics: GuiGraphicsExtractor, font: Font, stack: ItemStack, x: Int, y: Int) {
        if (stack.isEmpty) return
        graphics.renderItem(stack, x + 1, y + 1)
        graphics.renderItemDecorations(font, stack, x + 1, y + 1, if (stack.count > 1) compact(stack.count) else null)
    }

    private fun compact(n: Int): String = if (n >= 1000) "${n / 1000}k" else n.toString()

    /** Which ghost slot the mouse is over: 0..8 inputs, 100..102 outputs, -1 none. */
    private fun slotAt(craftX: Int, craftY: Int, mx: Int, my: Int): Int {
        for (i in inputs.indices) {
            val (x, y) = inputPos(craftX, craftY, i).toList()
            if (mx in x until x + 18 && my in y until y + 18) return i
        }
        for (i in outputs.indices) {
            val (x, y) = outputPos(craftX, craftY, i).toList()
            if (mx in x until x + 18 && my in y until y + 18) return 100 + i
        }
        return -1
    }

    private fun inArea(craftX: Int, craftY: Int, mx: Int, my: Int): Boolean =
        mx in craftX - 2 until craftX + 3 * 18 + 16 + 18 + 2 && my in craftY - 2 until craftY + 3 * 18 + 2

    fun drawTooltips(graphics: GuiGraphicsExtractor, font: Font, craftX: Int, craftY: Int, collapsed: Boolean, mouseX: Int, mouseY: Int) {
        if (collapsed || buildFor != true) return
        fun over(x: Int, y: Int) = mouseX in x until x + BTN && mouseY in y until y + BTN
        val col1 = craftX + SIDE_X
        val col2 = craftX + SIDE2_X
        val lines: List<String>? = when {
            over(col1, craftY + 1) -> listOf("Crafting tab")
            over(col1, craftY + 19) ->
                if (processing) listOf("Processing tab")
                else listOf("Processing tab", "Lay out a processing recipe and its tag", "Puts the crafting grid back into the network")
            over(col1, craftY + 37) ->
                if (processing) listOf("Save as Advanced Processing Set", "Uses a blank Advanced Processing Set", "Stored in Advanced Processing Storage")
                else listOf("Save crafting recipe", "Uses a blank Instruction Set", "Stored in Advanced Instruction Storage")
            processing && over(col2, craftY + 1) -> listOf("Recipe tag: " + recipeTag.ifEmpty { "none" }, "Click to edit")
            processing && over(col2, craftY + 19) -> listOf("Clear recipe and tag")
            else -> null
        }
        if (lines != null) {
            graphics.renderComponentTooltip(font, lines.map { Component.literal(it) }.mapIndexed { i, c -> if (i == 0) c else c.withStyle(ChatFormatting.GRAY) }, mouseX, mouseY)
            return
        }
        if (!processing) return
        val slot = slotAt(craftX, craftY, mouseX, mouseY)
        if (slot < 0) return
        val stack = if (slot >= 100) outputs[slot - 100] else inputs[slot]
        val text = ArrayList<Component>()
        if (!stack.isEmpty) text += Component.literal("${stack.count} × ${stack.hoverName.string}")
        text += Component.literal(if (slot >= 100) "Output" else "Input").withStyle(ChatFormatting.GRAY)
        if (slot >= 100 && optional[slot - 100]) text += Component.literal("Chance output, crafts don't wait for it").withStyle(ChatFormatting.GOLD)
        text += Component.literal("Click with an item to set, right-click to add one").withStyle(ChatFormatting.DARK_GRAY)
        text += Component.literal("Empty hand: click clears, right-click removes one").withStyle(ChatFormatting.DARK_GRAY)
        if (slot >= 100) text += Component.literal("Middle-click marks a chance output").withStyle(ChatFormatting.DARK_GRAY)
        graphics.renderComponentTooltip(font, text, mouseX, mouseY)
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
        mx in craftX + SIDE2_X until craftX + SIDE2_X + BTN && my in craftY + 1 until craftY + 1 + BTN

    fun mouseReleased(): Boolean = tagList.release()

    /** A ghost slot an item can be dropped on, by its top left corner (18 wide). */
    class DropSlot(val x: Int, val y: Int, val drop: (ItemStack) -> Unit)

    /** The Processing tab's slots while they are on screen. A dropped item replaces what is
     *  there, the same item again adds one. */
    fun dropSlots(craftX: Int, craftY: Int, collapsed: Boolean): List<DropSlot> {
        if (collapsed || buildFor != true || !processing) return emptyList()
        return inputs.indices.map { i ->
            val (x, y) = inputPos(craftX, craftY, i).toList()
            DropSlot(x, y) { inputs[i] = GhostSlots.click(inputs[i], it, true) }
        } + outputs.indices.map { i ->
            val (x, y) = outputPos(craftX, craftY, i).toList()
            DropSlot(x, y) { outputs[i] = GhostSlots.click(outputs[i], it, true) }
        }
    }

    fun mouseScrolled(craftX: Int, craftY: Int, collapsed: Boolean, mouseX: Double, mouseY: Double, scrollY: Double): Boolean {
        if (collapsed || buildFor != true || !processing) return false
        if (tagList.scroll(mouseX.toInt(), mouseY.toInt(), scrollY)) return true
        val slot = slotAt(craftX, craftY, mouseX.toInt(), mouseY.toInt())
        if (slot < 0) return inArea(craftX, craftY, mouseX.toInt(), mouseY.toInt())
        val array = if (slot >= 100) outputs else inputs
        val index = if (slot >= 100) slot - 100 else slot
        array[index] = GhostSlots.scroll(array[index], if (scrollY > 0) 1 else -1)
        return true
    }

    fun keyPressed(event: KeyEvent): Boolean {
        val box = tagBox ?: return false
        if (!box.visible || !box.isFocused) return false
        if (tagList.key(event.key)) return true
        if (event.key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE || event.key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER) {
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
    fun advancedNodesRebuild()
    fun advancedNodesDropSlots(): List<AdvancedTerminalClient.DropSlot>
}
