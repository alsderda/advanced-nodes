package alsderda.advancednodes.client

import alsderda.advancednodes.network.OpenNodeCardPayload
import alsderda.advancednodes.node.AdvancedNodeBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.NodeCard
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.NodeSideScreenHandler
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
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

    fun tooltip(menu: NodeSideScreenHandler, hovered: Slot?, lines: List<Component>): List<Component> {
        cardSlot(menu, hovered) ?: return lines
        return lines + Component.translatable("tooltip.advanced_nodes.node_card").withStyle(ChatFormatting.DARK_AQUA)
    }
}
