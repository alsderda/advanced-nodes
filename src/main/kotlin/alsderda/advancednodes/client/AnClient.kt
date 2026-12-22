package alsderda.advancednodes.client

import alsderda.advancednodes.network.AdvancedHandlerStateSyncPayload
import alsderda.advancednodes.network.RecipeTagsPayload
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnMenus
import alsderda.advancednodes.screen.AdvancedHandlerMenu
import damien.nodeworks.render.ProcessingHandlerRenderer
import damien.nodeworks.render.ProcessingStorageRenderer
import net.minecraft.client.Minecraft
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
        NeoForge.EVENT_BUS.addListener<ClientPlayerNetworkEvent.LoggingOut> { AdvancedTerminalClient.leftWorld() }
    }

    private fun onScreens(event: RegisterMenuScreensEvent) {
        event.register(AnMenus.ADVANCED_MULTI_PROCESSING_HANDLER) { menu, inventory, title -> AdvancedHandlerScreen(menu, inventory, title) }
        event.register(AnMenus.ADVANCED_BROADCAST_ANTENNA) { menu, inventory, title -> AdvancedAntennaScreen(menu, inventory, title) }
        event.register(AnMenus.CRAFTING_CARD) { menu, inventory, title -> CraftingCardScreen(menu, inventory, title) }
        event.register(AnMenus.ADVANCED_TRANSFER_CARD) { menu, inventory, title -> AdvancedTransferCardScreen(menu, inventory, title) }
    }

    fun showTags(payload: RecipeTagsPayload) {
        val screen = Minecraft.getInstance().screen as? damien.nodeworks.screen.ProcessingSetScreen ?: return
        if (screen.menu.containerId == payload.containerId) InlineTagHost::class.java.cast(screen).showRecipeTags(payload)
    }

    private fun onRenderers(event: EntityRenderersEvent.RegisterRenderers) {
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_MULTI_PROCESSING_HANDLER) { ctx -> ProcessingHandlerRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_PROCESSING_STORAGE) { ctx -> ProcessingStorageRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_INSTRUCTION_STORAGE) { ctx -> damien.nodeworks.render.InstructionStorageRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_TERMINAL) { ctx -> damien.nodeworks.render.InventoryTerminalRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_NODE) { ctx -> damien.nodeworks.render.NodeRenderer(ctx) }
        colorCards()
    }

    /** The lights on a Node's faces are coloured by kind of card, Nodeworks skips kinds it doesn't know. */
    private fun colorCards() {
        val colors = alsderda.advancednodes.mixin.NodeRendererAccessor.`advancedNodes$cardColors`()
        colors["advanced_transfer"] = Triple(0x5B, 0x6C, 0xFF)
        colors["crafting"] = Triple(0x5B, 0xD9, 0x6B)
        colors["advanced_crafting"] = Triple(0x3F, 0xC8, 0xD8)
    }

    fun applyStateSync(payload: AdvancedHandlerStateSyncPayload) {
        val menu = Minecraft.getInstance().player?.containerMenu as? AdvancedHandlerMenu ?: return
        if (menu.devicePos != payload.data.pos) return
        menu.applyStateSync(payload.data)
    }
}
