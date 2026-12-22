package alsderda.advancednodes.client

import alsderda.advancednodes.AdvancedNodes
import damien.nodeworks.screen.InventoryTerminalScreen
import mezz.jei.api.IModPlugin
import mezz.jei.api.JeiPlugin
import mezz.jei.api.gui.handlers.IGuiContainerHandler
import mezz.jei.api.registration.IGuiHandlerRegistration
import net.minecraft.client.renderer.Rect2i
import net.minecraft.resources.Identifier

/** Found and loaded by JEI, so only when it is installed. */
@JeiPlugin
class AnJeiPlugin : IModPlugin {
    override fun getPluginUid(): Identifier = Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, "jei")

    /** JEI only knows the window, not the Stock Manager's buttons at its right. */
    override fun registerGuiHandlers(registration: IGuiHandlerRegistration) {
        registration.addGuiContainerHandler(InventoryTerminalScreen::class.java, object : IGuiContainerHandler<InventoryTerminalScreen> {
            override fun getGuiExtraAreas(screen: InventoryTerminalScreen): List<Rect2i> =
                (screen as StockTerminalHost).advancedNodesStockPanel()?.sideAreas().orEmpty()
        })
    }
}
