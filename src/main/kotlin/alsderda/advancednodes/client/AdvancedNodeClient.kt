package alsderda.advancednodes.client

import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.network.NodeWarningsPayload
import alsderda.advancednodes.network.OpenNodeCardPayload
import alsderda.advancednodes.node.AdvancedNodeBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.NodeCard
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.NodeSideScreenHandler
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.minecraft.world.inventory.Slot

/** The Advanced Node's additions to Nodeworks' node screen, driven by `NodeSideScreenMixin`. */
object AdvancedNodeClient {

    /** The node slot under the mouse, when it holds a card of an Advanced Node. */
    private fun cardSlot(menu: NodeSideScreenHandler, hovered: Slot?): Int? {
        val index = hovered?.index ?: return null
        if (index !in 0 until NodeBlockEntity.TOTAL_SLOTS || hovered.item.item !is NodeCard) return null
        if (Minecraft.getInstance().level?.getBlockEntity(menu.getNodePos()) !is AdvancedNodeBlockEntity) return null
        return index
    }

    fun clicked(menu: NodeSideScreenHandler, hovered: Slot?, button: Int): Boolean {
        if (button != 1 || !menu.carried.isEmpty) return false
        val slot = cardSlot(menu, hovered) ?: return false
        PlatformServices.clientNetworking.sendToServer(OpenNodeCardPayload(menu.containerId, slot))
        return true
    }

    /** What the server last said about the cards of an open node. */
    var warnings: NodeWarningsPayload? = null

    private fun warning(menu: NodeSideScreenHandler, slot: Int): Problem? = warnings?.takeIf { it.containerId == menu.containerId }?.problems?.get(slot)

    /** Marks the cards that don't work, over the slots of a menu at [left], [top]. */
    fun drawWarnings(graphics: GuiGraphicsExtractor, menu: NodeSideScreenHandler, left: Int, top: Int) {
        for (i in menu.activeSide.ordinal * NodeBlockEntity.SLOTS_PER_SIDE until (menu.activeSide.ordinal + 1) * NodeBlockEntity.SLOTS_PER_SIDE) {
            val slot = menu.slots[i]
            if (slot.hasItem() && warning(menu, i) != null) drawMark(graphics, left + slot.x + 10, top + slot.y - 1)
        }
    }

    /** A white exclamation mark on red. Nodeworks' warning icon is red too and can't be read at this size on a card. */
    private fun drawMark(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
        graphics.fill(x, y, x + 7, y + 10, 0xFF2A0000.toInt())
        graphics.fill(x + 1, y + 1, x + 6, y + 9, 0xFFD42A2A.toInt())
        graphics.fill(x + 3, y + 2, x + 4, y + 6, StockPanel.WHITE)
        graphics.fill(x + 3, y + 7, x + 4, y + 8, StockPanel.WHITE)
    }

    fun tooltip(menu: NodeSideScreenHandler, hovered: Slot?, lines: List<Component>): List<Component> {
        val slot = cardSlot(menu, hovered) ?: return lines
        val problem = warning(menu, slot)
        fun wrapped(text: Component?, color: ChatFormatting) = text?.let { Problem.wrap(it.string) }.orEmpty().map { Component.literal(it).withStyle(color) }
        return lines + wrapped(problem?.title, ChatFormatting.RED) + wrapped(problem?.details, ChatFormatting.GRAY) + Component.translatable("tooltip.advanced_nodes.node_card").withStyle(ChatFormatting.DARK_AQUA)
    }
}
