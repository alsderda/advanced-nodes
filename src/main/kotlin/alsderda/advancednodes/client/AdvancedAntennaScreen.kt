package alsderda.advancednodes.client

import alsderda.advancednodes.antenna.AdvancedAntennaMenu
import alsderda.advancednodes.antenna.AntennaLinks
import damien.nodeworks.compat.blit
import damien.nodeworks.compat.drawString
import damien.nodeworks.screen.NineSlice
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.player.Inventory

/** Nodeworks' Broadcast Antenna screen with a panel for linking other mods' items beside the antenna. */
class AdvancedAntennaScreen(menu: AdvancedAntennaMenu, inventory: Inventory, title: Component) :
    AbstractContainerScreen<AdvancedAntennaMenu>(menu, inventory, title, WIDTH, INVENTORY_Y + INVENTORY_H) {

    companion object {
        private const val WIDTH = 176
        private const val PICTURE_H = 120
        private const val INVENTORY_Y = PICTURE_H + 2
        private const val INVENTORY_H = 96
        private const val PANEL_X = 109
        private const val PANEL_Y = 62
        private const val PANEL_W = 66
        private const val PANEL_H = 56
        private const val LABEL = 0xFFAAAAAA.toInt()
        private const val GOOD = 0xFF6FCF6F.toInt()
        private const val BAD = 0xFFE07070.toInt()
        private val PICTURE = Identifier.fromNamespaceAndPath("nodeworks", "textures/gui/broadcast_antenna_bg.png")
    }

    init {
        inventoryLabelY = -9999
        titleLabelY = -9999
    }

    private fun status(): Pair<String, Int>? = when {
        !AntennaLinks.available -> "Needs AE2" to BAD
        !menu.hasNetwork -> "No network" to BAD
        menu.linked -> "Linked" to GOOD
        else -> null
    }

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.extractBackground(graphics, mouseX, mouseY, partialTick)
        graphics.blit(PICTURE, leftPos, topPos, 0f, 0f, WIDTH, PICTURE_H, WIDTH, PICTURE_H)

        NineSlice.WINDOW_FRAME.draw(graphics, leftPos + PANEL_X, topPos + PANEL_Y, PANEL_W, PANEL_H)
        centered(graphics, "AE2 Link", PANEL_Y + 6, LABEL)
        NineSlice.SLOT.draw(graphics, leftPos + AdvancedAntennaMenu.LINK_X - 1, topPos + AdvancedAntennaMenu.LINK_Y - 1, 18, 18)
        status()?.let { (text, color) -> centered(graphics, text, PANEL_Y + PANEL_H - 14, color) }

        NineSlice.WINDOW_FRAME.draw(graphics, leftPos, topPos + INVENTORY_Y, WIDTH, INVENTORY_H)
        graphics.drawString(font, "Inventory", leftPos + 8, topPos + INVENTORY_Y + 4, LABEL)
        NineSlice.drawPlayerInventory(graphics, leftPos + 8, topPos + INVENTORY_Y + 14, 4)
    }

    private fun centered(graphics: GuiGraphicsExtractor, text: String, y: Int, color: Int) =
        graphics.drawString(font, text, leftPos + PANEL_X + (PANEL_W - font.width(text)) / 2, topPos + y, color)

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick)
        if (hoveredSlot?.index == AdvancedAntennaMenu.LINK && !menu.linked && menu.carried.isEmpty) {
            graphics.setComponentTooltipForNextFrame(font, listOf("Link an item to this network", "For items that link to an AE2 Wireless Access Point").mapIndexed { i, line ->
                Component.literal(line).withStyle(if (i == 0) net.minecraft.ChatFormatting.WHITE else net.minecraft.ChatFormatting.GRAY)
            }, mouseX, mouseY)
        }
    }
}
