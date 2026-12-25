package alsderda.advancednodes.client

import alsderda.advancednodes.antenna.AdvancedAntennaMenu
import alsderda.advancednodes.antenna.AntennaLinks
import alsderda.advancednodes.text
import damien.nodeworks.compat.blit
import damien.nodeworks.compat.drawString
import damien.nodeworks.screen.NineSlice
import net.minecraft.ChatFormatting
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.player.Inventory

/** Nodeworks' Broadcast Antenna screen, with a hint of what its upper slot takes. */
class AdvancedAntennaScreen(menu: AdvancedAntennaMenu, inventory: Inventory, title: Component) :
    AbstractContainerScreen<AdvancedAntennaMenu>(menu, inventory, title, WIDTH, INVENTORY_Y + INVENTORY_H) {

    companion object {
        private const val WIDTH = 176
        private const val PICTURE_H = 120
        private const val INVENTORY_Y = PICTURE_H + 2
        private const val INVENTORY_H = 96
        private const val LABEL = 0xFFAAAAAA.toInt()
        private val PICTURE = Identifier.fromNamespaceAndPath("nodeworks", "textures/gui/broadcast_antenna_bg.png")
    }

    init {
        inventoryLabelY = -9999
        titleLabelY = -9999
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.extractBackground(graphics, mouseX, mouseY, partialTick)
        graphics.blit(PICTURE, leftPos, topPos, 0f, 0f, WIDTH, PICTURE_H, WIDTH, PICTURE_H)

        NineSlice.WINDOW_FRAME.draw(graphics, leftPos, topPos + INVENTORY_Y, WIDTH, INVENTORY_H)
        graphics.drawString(font, playerInventoryTitle, leftPos + 8, topPos + INVENTORY_Y + 4, LABEL)
        NineSlice.drawPlayerInventory(graphics, leftPos + 8, topPos + INVENTORY_Y + 14, 4)
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick)
        val slot = hoveredSlot ?: return
        if (slot.index != AdvancedAntennaMenu.CRYSTAL || slot.hasItem() || !menu.carried.isEmpty) return
        val lines = ArrayList<Component>()
        lines += text("antenna.slot")
        lines += text("antenna.slot.tool").withStyle(ChatFormatting.GRAY)
        if (AntennaLinks.available) lines += text("antenna.slot.ae2").withStyle(ChatFormatting.GRAY)
        if (!menu.hasNetwork) lines += text("antenna.no_network").withStyle(ChatFormatting.RED)
        graphics.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY)
    }
}
