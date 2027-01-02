package alsderda.advancednodes.client

import alsderda.advancednodes.card.AdvancedTransferCardMenu
import alsderda.advancednodes.item.OldSets
import alsderda.advancednodes.manager.RecipeManagerMenu
import alsderda.advancednodes.network.AdvancedHandlerStateSyncPayload
import alsderda.advancednodes.network.AdvancedTerminalStatePayload
import alsderda.advancednodes.network.CardPanelPayload
import alsderda.advancednodes.network.DetectedRulesPayload
import alsderda.advancednodes.network.EditorCraftablesPayload
import alsderda.advancednodes.network.GridGhostsPayload
import alsderda.advancednodes.network.NodeWarningsPayload
import alsderda.advancednodes.network.OldSetsPayload
import alsderda.advancednodes.network.RecipeManagerNotePayload
import alsderda.advancednodes.network.RecipeManagerSetsPayload
import alsderda.advancednodes.network.RecipeTagsPayload
import alsderda.advancednodes.network.ReturnsPayload
import alsderda.advancednodes.network.StarListPayload
import alsderda.advancednodes.network.StarSuggestionsPayload
import alsderda.advancednodes.network.StarViewPayload
import alsderda.advancednodes.network.StockViewPayload
import alsderda.advancednodes.network.TerminalTagsPayload
import alsderda.advancednodes.network.InstantMissedPayload
import alsderda.advancednodes.network.ToolStatusPayload
import alsderda.advancednodes.screen.AdvancedHandlerMenu
import alsderda.advancednodes.star.MicroStarMenu
import damien.nodeworks.screen.ProcessingSetScreen
import net.minecraft.client.Minecraft
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent

/** What the client does with the server's packets, see [alsderda.advancednodes.network.AnNetwork]. */
object AnClientNetwork {
    fun register(event: RegisterClientPayloadHandlersEvent) {
        event.register(AdvancedHandlerStateSyncPayload.TYPE) { payload, _ -> syncHandler(payload) }
        event.register(OldSetsPayload.TYPE) { payload, _ -> OldSets.inWorld = payload.older }
        event.register(RecipeTagsPayload.TYPE) { payload, _ -> showTags(payload) }
        event.register(AdvancedTerminalStatePayload.TYPE) { payload, _ -> AdvancedTerminalClient.applyState(payload) }
        event.register(TerminalTagsPayload.TYPE) { payload, _ -> AdvancedTerminalClient.showTags(payload) }
        event.register(GridGhostsPayload.TYPE) { payload, _ -> CraftingGhosts.receive(payload) }
        event.register(NodeWarningsPayload.TYPE) { payload, _ -> AdvancedNodeClient.warnings = payload }
        event.register(StockViewPayload.TYPE) { payload, _ -> StockPanel.receive(payload) }
        event.register(ToolStatusPayload.TYPE) { payload, _ -> ToolClient.status = payload }
        event.register(InstantMissedPayload.TYPE) { payload, _ -> InstantPlacing.missed(payload.first) }
        event.register(CardPanelPayload.TYPE) { payload, _ -> CardPanelClient.receive(payload) }
        event.register(StarViewPayload.TYPE) { payload, _ ->
            (Minecraft.getInstance().player?.containerMenu as? MicroStarMenu)?.takeIf { it.containerId == payload.containerId }?.let { menu ->
                menu.view = payload.view
                payload.settings?.let { menu.settings = it }
            }
        }
        event.register(StarListPayload.TYPE) { payload, _ ->
            (Minecraft.getInstance().player?.containerMenu as? MicroStarMenu)?.takeIf { it.containerId == payload.containerId }?.show(payload.size, payload.changed)
        }
        event.register(StarSuggestionsPayload.TYPE) { payload, _ ->
            (Minecraft.getInstance().player?.containerMenu as? MicroStarMenu)?.takeIf { it.containerId == payload.containerId }?.receive(payload.part, payload.isFirst, payload.isLast)
        }
        event.register(RecipeManagerSetsPayload.TYPE) { payload, _ ->
            (Minecraft.getInstance().player?.containerMenu as? RecipeManagerMenu)?.takeIf { it.containerId == payload.containerId }?.receive(payload)
        }
        event.register(RecipeManagerNotePayload.TYPE) { payload, _ ->
            (Minecraft.getInstance().player?.containerMenu as? RecipeManagerMenu)?.takeIf { it.containerId == payload.containerId }?.note = payload.note
        }
        event.register(ReturnsPayload.TYPE) { payload, _ -> ScreenReturnClient.receive(payload) }
        event.register(EditorCraftablesPayload.TYPE) { payload, _ -> StoredSetClient.receive(payload) }
        event.register(DetectedRulesPayload.TYPE) { payload, _ ->
            // Not to the screen: JEI may show a recipe over it and bring it back later.
            (Minecraft.getInstance().player?.containerMenu as? AdvancedTransferCardMenu)?.takeIf { it.containerId == payload.containerId }?.answer = payload
        }
    }

    private fun showTags(payload: RecipeTagsPayload) {
        val screen = Minecraft.getInstance().screen as? ProcessingSetScreen ?: return
        if (screen.menu.containerId == payload.containerId) InlineTagHost::class.java.cast(screen).showRecipeTags(payload)
    }

    private fun syncHandler(payload: AdvancedHandlerStateSyncPayload) {
        val menu = Minecraft.getInstance().player?.containerMenu as? AdvancedHandlerMenu ?: return
        if (menu.devicePos == payload.data.pos) menu.applyStateSync(payload.data)
    }
}
