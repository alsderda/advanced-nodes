package alsderda.advancednodes.client

import alsderda.advancednodes.mixin.NodeRendererAccessor
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnMenus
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
        NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { AdvancedTerminalClient.leftWorld() }
    }

    private fun onScreens(event: RegisterMenuScreensEvent) {
        event.register(AnMenus.ADVANCED_MULTI_PROCESSING_HANDLER) { menu, inventory, title -> AdvancedHandlerScreen(menu, inventory, title) }
        event.register(AnMenus.ADVANCED_BROADCAST_ANTENNA) { menu, inventory, title -> AdvancedAntennaScreen(menu, inventory, title) }
        event.register(AnMenus.CRAFTING_CARD) { menu, inventory, title -> CraftingCardScreen(menu, inventory, title) }
        event.register(AnMenus.ADVANCED_STORAGE_METER) { menu, inventory, title -> AdvancedMeterScreen(menu, inventory, title) }
        event.register(AnMenus.ADVANCED_TRANSFER_CARD) { menu, inventory, title -> AdvancedTransferCardScreen(menu, inventory, title) }
    }

    private fun onRenderers(event: EntityRenderersEvent.RegisterRenderers) {
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_MULTI_PROCESSING_HANDLER) { ctx -> ProcessingHandlerRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_PROCESSING_STORAGE) { ctx -> ProcessingStorageRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_INSTRUCTION_STORAGE) { ctx -> InstructionStorageRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_TERMINAL) { ctx -> InventoryTerminalRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_NODE) { ctx -> NodeRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_STORAGE_METER) { ctx -> AdvancedMeterRenderer(ctx) }
        colorCards()
    }

    /** The lights on a Node's faces are coloured by kind of card, Nodeworks skips kinds it doesn't know. */
    private fun colorCards() {
        val colors = NodeRendererAccessor.`advancedNodes$cardColors`()
        colors["advanced_transfer"] = Triple(0x5B, 0x6C, 0xFF)
        colors["crafting"] = Triple(0x5B, 0xD9, 0x6B)
        colors["advanced_crafting"] = Triple(0x3F, 0xC8, 0xD8)
    }
}
