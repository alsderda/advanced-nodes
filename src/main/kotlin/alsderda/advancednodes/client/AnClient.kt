package alsderda.advancednodes.client

import alsderda.advancednodes.mixin.CardPreviewAccessor
import alsderda.advancednodes.mixin.DiagnosticScreenAccessor
import alsderda.advancednodes.mixin.NodeRendererAccessor
import alsderda.advancednodes.node.AddonCard
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnMenus
import damien.nodeworks.render.CraftingStorageRenderer
import damien.nodeworks.render.InstructionStorageRenderer
import damien.nodeworks.render.InventoryTerminalRenderer
import damien.nodeworks.render.NodeRenderer
import damien.nodeworks.render.ProcessingHandlerRenderer
import damien.nodeworks.render.ProcessingStorageRenderer
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.EntityRenderersEvent
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent

/** Client wiring: screens, and Nodeworks' renderers on the Advanced block entities. */
object AnClient {
    fun register(modBus: IEventBus) {
        modBus.addListener(::onScreens)
        modBus.addListener(::onRenderers)
        modBus.addListener(AnClientNetwork::register)
        ToolClient.register(modBus)
        NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> {
            AdvancedTerminalClient.leftWorld()
            ToolClient.leftWorld()
            CardPanelClient.leftWorld()
            RecipeManagerScreen.leftWorld()
            StoredSetClient.leftWorld()
            ScreenReturnClient.leftWorld()
        }
    }

    private fun onScreens(event: RegisterMenuScreensEvent) {
        event.register(AnMenus.ADVANCED_MULTI_PROCESSING_HANDLER) { menu, inventory, title -> AdvancedHandlerScreen(menu, inventory, title) }
        event.register(AnMenus.ADVANCED_BROADCAST_ANTENNA) { menu, inventory, title -> AdvancedAntennaScreen(menu, inventory, title) }
        event.register(AnMenus.CRAFTING_CARD) { menu, inventory, title -> CraftingCardScreen(menu, inventory, title) }
        event.register(AnMenus.ADVANCED_STORAGE_METER) { menu, inventory, title -> AdvancedMeterScreen(menu, inventory, title) }
        event.register(AnMenus.MICRO_STAR_STORAGE) { menu, inventory, title -> MicroStarScreen(menu, inventory, title) }
        event.register(AnMenus.RECIPE_MANAGER) { menu, inventory, title -> RecipeManagerScreen(menu, inventory, title) }
        event.register(AnMenus.TOOL) { menu, inventory, title -> ToolScreen(menu, inventory, title) }
        event.register(AnMenus.ADVANCED_TRANSFER_CARD) { menu, inventory, title -> AdvancedTransferCardScreen(menu, inventory, title) }
    }

    private fun onRenderers(event: EntityRenderersEvent.RegisterRenderers) {
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_MULTI_PROCESSING_HANDLER) { ctx -> ProcessingHandlerRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_INTERFACE_HANDLER) { ctx -> ProcessingHandlerRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_PROCESSING_STORAGE) { ctx -> ProcessingStorageRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_INSTRUCTION_STORAGE) { ctx -> InstructionStorageRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_TERMINAL) { ctx -> InventoryTerminalRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_NODE) { ctx -> NodeRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_STORAGE_METER) { ctx -> AdvancedMeterRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.CRAFTING_BUFFER) { ctx -> CraftingStorageRenderer(ctx) }
        colorCards()
    }

    /** Nodeworks has a list of colours by kind of card in each place that shows them: the lights on a
     *  Node's faces, the preview of where a card goes, and the Diagnostic Tool. */
    private fun colorCards() {
        for ((type, color) in AddonCard.COLORS) {
            NodeRendererAccessor.`advancedNodes$cardColors`()[type] = Triple(color shr 16 and 0xFF, color shr 8 and 0xFF, color and 0xFF)
            CardPreviewAccessor.`advancedNodes$cardColors`()[type] = color
            DiagnosticScreenAccessor.`advancedNodes$cardColors`()[type] = color or (0xFF shl 24)
        }
    }
}
