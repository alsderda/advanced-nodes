package alsderda.advancednodes.client

import alsderda.advancednodes.network.GridGhostsPayload
import alsderda.advancednodes.text
import damien.nodeworks.compat.renderItem
import damien.nodeworks.compat.renderItemDecorations
import damien.nodeworks.screen.InventoryTerminalMenu
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack

/** Shows the ghosts in the Advanced Terminal's crafting grid, see
 *  [alsderda.advancednodes.terminal.GridGhosts]. */
object CraftingGhosts {
    private var state: GridGhostsPayload? = null

    /** Only behind what the network doesn't have, as the recipe book shows it. */
    private const val BEHIND = 0x30FF0000
    private const val OVER = 0x70808080
    private const val RESULT = 9

    fun receive(payload: GridGhostsPayload) {
        state = payload
    }

    /** Another terminal, or none. The ids of menus are used again after a while. */
    fun reset() {
        state = null
    }

    /** The ghost in [slot] of the grid, or what the grid will make for [RESULT]. */
    private fun ghost(menu: InventoryTerminalMenu, slot: Int): ItemStack {
        val state = state?.takeIf { it.containerId == menu.containerId } ?: return ItemStack.EMPTY
        val real = if (slot == RESULT) menu.resultContainer.getItem(0) else menu.craftingContainer.getItem(slot)
        return if (!real.isEmpty) ItemStack.EMPTY else if (slot == RESULT) state.result else state.ghosts.getOrElse(slot) { ItemStack.EMPTY }
    }

    /** Whether the network lacks the item of [slot], or anything at all for [RESULT]. */
    private fun missing(slot: Int): Boolean = (state?.missing ?: 0).let { if (slot == RESULT) it != 0 else it and (1 shl slot) != 0 }

    private fun x(craftX: Int, slot: Int) = craftX + if (slot == RESULT) 3 * 18 + 16 else slot % 3 * 18
    private fun y(craftY: Int, slot: Int) = craftY + if (slot == RESULT) 18 else slot / 3 * 18

    fun draw(menu: InventoryTerminalMenu, graphics: GuiGraphicsExtractor, font: Font, craftX: Int, craftY: Int) {
        for (slot in 0..RESULT) {
            val ghost = ghost(menu, slot)
            if (ghost.isEmpty) continue
            val x = x(craftX, slot) + 1
            val y = y(craftY, slot) + 1
            if (slot != RESULT && missing(slot)) graphics.fill(x, y, x + 16, y + 16, BEHIND)
            graphics.renderItem(ghost, x, y)
            // What can be crafted now looks like any other result.
            if (slot != RESULT || missing(slot)) graphics.fill(x, y, x + 16, y + 16, OVER)
            graphics.renderItemDecorations(font, ghost, x, y)
        }
    }

    fun hoveredGhost(menu: InventoryTerminalMenu, craftX: Int, craftY: Int, mouseX: Int, mouseY: Int): AdvancedTerminalClient.HoveredGhost? {
        val slot = slotAt(craftX, craftY, mouseX, mouseY) ?: return null
        val stack = ghost(menu, slot)
        return if (stack.isEmpty) null else AdvancedTerminalClient.HoveredGhost(stack, null, x(craftX, slot), y(craftY, slot))
    }

    private fun slotAt(craftX: Int, craftY: Int, mouseX: Int, mouseY: Int) =
        (0..RESULT).firstOrNull { mouseX in x(craftX, it) until x(craftX, it) + 18 && mouseY in y(craftY, it) until y(craftY, it) + 18 }

    /** The tooltip of the ghost at the mouse, null when there is none. */
    fun tooltip(menu: InventoryTerminalMenu, craftX: Int, craftY: Int, mouseX: Int, mouseY: Int): List<Component>? {
        val slot = slotAt(craftX, craftY, mouseX, mouseY) ?: return null
        val ghost = ghost(menu, slot)
        if (ghost.isEmpty) return null
        val lines = Screen.getTooltipFromItem(Minecraft.getInstance(), ghost).toMutableList()
        if (slot == RESULT) return lines + (if (missing(slot)) text("terminal.ghost.result_missing") else text("terminal.ghost.result")).withStyle(ChatFormatting.GRAY)
        lines += if (missing(slot)) text("terminal.ghost.missing").withStyle(ChatFormatting.RED) else text("terminal.ghost.stored").withStyle(ChatFormatting.GRAY)
        lines += text("terminal.ghost.remove").withStyle(ChatFormatting.DARK_GRAY)
        return lines
    }
}
