package alsderda.advancednodes.client

import alsderda.advancednodes.network.AdvancedHandlerStateSyncPayload
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnMenus
import alsderda.advancednodes.screen.AdvancedHandlerMenu
import damien.nodeworks.render.ProcessingHandlerRenderer
import damien.nodeworks.render.ProcessingStorageRenderer
import net.minecraft.client.Minecraft
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.client.event.EntityRenderersEvent
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent

/** Client wiring: screens, and Nodeworks' renderers on the Advanced block entities. */
object AnClient {
    fun register(modBus: IEventBus) {
        modBus.addListener(::onScreens)
        modBus.addListener(::onRenderers)
    }

    private fun onScreens(event: RegisterMenuScreensEvent) {
        event.register(AnMenus.ADVANCED_MULTI_PROCESSING_HANDLER) { menu, inventory, title -> AdvancedHandlerScreen(menu, inventory, title) }
        event.register(AnMenus.TAG_EDITOR) { menu, inventory, title -> TagEditorScreen(menu, inventory, title) }
    }

    private fun onRenderers(event: EntityRenderersEvent.RegisterRenderers) {
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_MULTI_PROCESSING_HANDLER) { ctx -> ProcessingHandlerRenderer(ctx) }
        event.registerBlockEntityRenderer(AnBlockEntities.ADVANCED_PROCESSING_STORAGE) { ctx -> ProcessingStorageRenderer(ctx) }
    }

    fun applyStateSync(payload: AdvancedHandlerStateSyncPayload) {
        val menu = Minecraft.getInstance().player?.containerMenu as? AdvancedHandlerMenu ?: return
        if (menu.devicePos != payload.data.pos) return
        menu.applyStateSync(payload.data)
    }
}
