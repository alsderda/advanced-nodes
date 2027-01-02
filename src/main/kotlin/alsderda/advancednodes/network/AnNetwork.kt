package alsderda.advancednodes.network

import alsderda.advancednodes.card.AddonCardMenu
import alsderda.advancednodes.card.AdvancedTransferCardMenu
import alsderda.advancednodes.card.CraftingCardMenu
import alsderda.advancednodes.card.DetectRules
import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.handler.AdvancedHandlerServerLogic
import alsderda.advancednodes.handler.ParallelMode
import alsderda.advancednodes.handler.RefillMode
import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.manager.RecipeManagerMenu
import alsderda.advancednodes.meter.AdvancedMeterMenu
import alsderda.advancednodes.node.NodeCardEdit
import alsderda.advancednodes.policy.smallestCpuFirst
import alsderda.advancednodes.policy.worksInBatches
import alsderda.advancednodes.screen.AdvancedHandlerMenu
import alsderda.advancednodes.star.MicroStarMenu
import alsderda.advancednodes.stock.StockViewer
import alsderda.advancednodes.terminal.AdvancedTerminal
import alsderda.advancednodes.tool.CardPanel
import alsderda.advancednodes.tool.InstantBuilding
import alsderda.advancednodes.tool.ToolBuilding
import alsderda.advancednodes.tool.ToolMenu
import damien.nodeworks.block.entity.NetworkControllerBlockEntity
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity
import damien.nodeworks.screen.MultiProcessingHandlerMenu
import damien.nodeworks.screen.NetworkControllerMenu
import damien.nodeworks.screen.ProcessingHandlerMenu
import net.minecraft.core.BlockPos
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent
import net.neoforged.neoforge.network.registration.PayloadRegistrar

/** Advanced Nodes' packets, and what the server does with those of a client. The client's side
 *  is in [alsderda.advancednodes.client.AnClientNetwork]. */
object AnNetwork {
    /** Goes up when a packet changes, so a server and client that wouldn't understand each other don't connect. */
    private const val VERSION = "26"

    fun register(event: RegisterPayloadHandlersEvent) {
        val registrar = event.registrar(VERSION)
        toClient(registrar)
        handler(registrar)
        terminal(registrar)
        screens(registrar)
        tools(registrar)
    }

    private fun toClient(registrar: PayloadRegistrar) {
        registrar.playToClient(AdvancedHandlerStateSyncPayload.TYPE, AdvancedHandlerStateSyncPayload.CODEC)
        registrar.playToClient(OldSetsPayload.TYPE, OldSetsPayload.CODEC)
        registrar.playToClient(RecipeTagsPayload.TYPE, RecipeTagsPayload.CODEC)
        registrar.playToClient(AdvancedTerminalStatePayload.TYPE, AdvancedTerminalStatePayload.CODEC)
        registrar.playToClient(TerminalTagsPayload.TYPE, TerminalTagsPayload.CODEC)
        registrar.playToClient(GridGhostsPayload.TYPE, GridGhostsPayload.CODEC)
        registrar.playToClient(StockViewPayload.TYPE, StockViewPayload.CODEC)
        registrar.playToClient(NodeWarningsPayload.TYPE, NodeWarningsPayload.CODEC)
        registrar.playToClient(ToolStatusPayload.TYPE, ToolStatusPayload.CODEC)
        registrar.playToClient(InstantMissedPayload.TYPE, InstantMissedPayload.CODEC)
        registrar.playToClient(CardPanelPayload.TYPE, CardPanelPayload.CODEC)
        registrar.playToClient(DetectedRulesPayload.TYPE, DetectedRulesPayload.CODEC)
        registrar.playToClient(StarViewPayload.TYPE, StarViewPayload.CODEC)
        registrar.playToClient(StarListPayload.TYPE, StarListPayload.CODEC)
        registrar.playToClient(StarSuggestionsPayload.TYPE, StarSuggestionsPayload.CODEC)
        registrar.playToClient(RecipeManagerSetsPayload.TYPE, RecipeManagerSetsPayload.CODEC)
        registrar.playToClient(RecipeManagerNotePayload.TYPE, RecipeManagerNotePayload.CODEC)
        registrar.playToClient(EditorCraftablesPayload.TYPE, EditorCraftablesPayload.CODEC)
        registrar.playToClient(ReturnsPayload.TYPE, ReturnsPayload.CODEC)
    }

    /** The Advanced Multi-Processing Handler's settings. */
    private fun handler(registrar: PayloadRegistrar) {
        registrar.toServer(ToggleTagPayload.TYPE, ToggleTagPayload.CODEC) { payload, player ->
            changeHandler(player, payload.pos) { level, handler -> AdvancedHandlerServerLogic.toggleTag(level, handler, payload.recipeTag, payload.selected) }
        }
        registrar.toServer(SetTagModePayload.TYPE, SetTagModePayload.CODEC) { payload, player ->
            changeHandler(player, payload.pos) { level, handler -> AdvancedHandlerServerLogic.setTagMode(level, handler, payload.tagMode) }
        }
        registrar.toServer(SetDistributedPayload.TYPE, SetDistributedPayload.CODEC) { payload, player ->
            openHandler(player, payload.pos)?.setDistributed(payload.enabled)
        }
        registrar.toServer(SetSharedTimeoutPayload.TYPE, SetSharedTimeoutPayload.CODEC) { payload, player ->
            openHandler(player, payload.pos)?.setSharedTimeout(payload.enabled)
        }
        registrar.toServer(SetParallelModePayload.TYPE, SetParallelModePayload.CODEC) { payload, player ->
            ParallelMode.byId(payload.modeId)?.let { openHandler(player, payload.pos)?.setParallelMode(it) }
        }
        registrar.toServer(SetRefillModePayload.TYPE, SetRefillModePayload.CODEC) { payload, player ->
            RefillMode.byId(payload.modeId)?.let { openHandler(player, payload.pos)?.setRefill(it) }
        }
    }

    private fun terminal(registrar: PayloadRegistrar) {
        registrar.toServer(SetFailedCraftReportsPayload.TYPE, SetFailedCraftReportsPayload.CODEC) { payload, player ->
            AdvancedTerminal.reportFailedCrafts(player, payload.containerId, payload.on)
        }
        registrar.toServer(RequestTerminalTagsPayload.TYPE, RequestTerminalTagsPayload.CODEC) { payload, player ->
            AdvancedTerminal.knownTags(player, payload.containerId)?.let { player.connection.send(TerminalTagsPayload(payload.containerId, it)) }
        }
        registrar.toServer(AnnounceRecipePayload.TYPE, AnnounceRecipePayload.CODEC) { payload, player ->
            AdvancedTerminal.announceRecipe(player, payload.containerId, payload.recipe, payload.stacks, payload.preferred)
        }
        registrar.toServer(EncodeCraftingPayload.TYPE, EncodeCraftingPayload.CODEC) { payload, player ->
            AdvancedTerminal.encodeCrafting(player, payload.containerId, payload.settings)
        }
        registrar.toServer(EncodeProcessingPayload.TYPE, EncodeProcessingPayload.CODEC) { payload, player ->
            AdvancedTerminal.encodeProcessing(player, payload.containerId, payload.inputs, payload.outputs, payload.optional, payload.recipeTag, payload.settings)
        }
    }

    private fun screens(registrar: PayloadRegistrar) {
        registrar.toServer(SetRecipeTagPayload.TYPE, SetRecipeTagPayload.CODEC) { payload, player ->
            AdvancedProcessingSet.applyTag(player, payload.containerId, payload.recipeTag)
        }
        registrar.toServer(OpenNodeCardPayload.TYPE, OpenNodeCardPayload.CODEC) { payload, player ->
            NodeCardEdit.open(player, payload.containerId, payload.slot)
        }
        registrar.toServer(StockActionPayload.TYPE, StockActionPayload.CODEC) { payload, player -> StockViewer.act(player, payload) }
        registrar.toServer(SetCraftingCardPayload.TYPE, SetCraftingCardPayload.CODEC) { payload, player ->
            (player.containerMenu as? CraftingCardMenu)?.takeIf { it.containerId == payload.containerId }?.apply(player, payload.settings)
        }
        registrar.toServer(SetStorageMeterPayload.TYPE, SetStorageMeterPayload.CODEC) { payload, player ->
            (player.containerMenu as? AdvancedMeterMenu)?.takeIf { it.containerId == payload.containerId }?.apply(player, payload.settings)
        }
        registrar.toServer(SetStarPayload.TYPE, SetStarPayload.CODEC) { payload, player ->
            (player.containerMenu as? MicroStarMenu)?.takeIf { it.containerId == payload.containerId }?.apply(player, payload.shown, payload.settings)
        }
        registrar.toServer(AskStarPayload.TYPE, AskStarPayload.CODEC) { payload, player ->
            (player.containerMenu as? MicroStarMenu)?.takeIf { it.containerId == payload.containerId }?.suggest(player)
        }
        registrar.toServer(ListInStarPayload.TYPE, ListInStarPayload.CODEC) { payload, player ->
            (player.containerMenu as? MicroStarMenu)?.takeIf { it.containerId == payload.containerId }?.list(player, payload.index, payload.entry, payload.listed)
        }
        registrar.toServer(OpenStoredSetPayload.TYPE, OpenStoredSetPayload.CODEC) { payload, player ->
            (player.containerMenu as? RecipeManagerMenu)?.takeIf { it.containerId == payload.containerId }?.let { if (payload.take) it.take(player, payload.place, payload.version) else it.edit(player, payload.place, payload.version) }
        }
        registrar.toServer(RenameLabelPayload.TYPE, RenameLabelPayload.CODEC) { payload, player ->
            (player.containerMenu as? RecipeManagerMenu)?.takeIf { it.containerId == payload.containerId }?.rename(player, payload.from, payload.to)
        }
        registrar.toServer(NameCardPayload.TYPE, NameCardPayload.CODEC) { payload, player ->
            (player.containerMenu as? AddonCardMenu)?.takeIf { it.containerId == payload.containerId }?.rename(player, payload.name)
        }
        registrar.toServer(SetTransferCardPayload.TYPE, SetTransferCardPayload.CODEC) { payload, player ->
            (player.containerMenu as? AdvancedTransferCardMenu)?.takeIf { it.containerId == payload.containerId }?.apply(player, payload.settings, payload.channel)
        }
        registrar.toServer(DetectRulesPayload.TYPE, DetectRulesPayload.CODEC) { payload, player ->
            (player.containerMenu as? AdvancedTransferCardMenu)?.takeIf { it.containerId == payload.containerId }?.let { menu ->
                player.connection.send(DetectedRulesPayload(payload.containerId, if (DetectRules.mayLook(player)) menu.detect(player) else null))
            }
        }
        registrar.toServer(SetCpuOrderPayload.TYPE, SetCpuOrderPayload.CODEC) { payload, player -> setCpuOrder(player, payload) }
        registrar.toServer(SetWorkInBatchesPayload.TYPE, SetWorkInBatchesPayload.CODEC) { payload, player -> setWorkInBatches(player, payload) }
    }

    private fun tools(registrar: PayloadRegistrar) {
        registrar.toServer(OpenToolPayload.TYPE, OpenToolPayload.CODEC) { _, player -> ToolMenu.open(player) }
        registrar.toServer(SelectBlockPayload.TYPE, SelectBlockPayload.CODEC) { payload, player -> ToolBuilding.select(player, payload.block) }
        registrar.toServer(PickBlockPayload.TYPE, PickBlockPayload.CODEC) { payload, player -> ToolBuilding.pick(player, payload.pos) }
        registrar.toServer(InstantPlacePayload.TYPE, InstantPlacePayload.CODEC) { payload, player -> InstantBuilding.place(player, payload.first, payload.cells) }
        registrar.toServer(SetToolPayload.TYPE, SetToolPayload.CODEC) { payload, player ->
            (player.containerMenu as? ToolMenu)?.takeIf { it.containerId == payload.containerId }?.apply(player, payload.settings)
        }
        registrar.toServer(TakeCardPayload.TYPE, TakeCardPayload.CODEC) { payload, player -> CardPanel.take(player, payload.containerId, payload.card) }
        registrar.toServer(StoreCardPayload.TYPE, StoreCardPayload.CODEC) { payload, player -> CardPanel.store(player, payload.containerId, payload.one) }
    }

    /** Only for a [player] who has the Controller's screen open. */
    fun setCpuOrder(player: ServerPlayer, payload: SetCpuOrderPayload) {
        val menu = player.containerMenu as? NetworkControllerMenu ?: return
        if (menu.containerId != payload.containerId || player.isSpectator || !menu.stillValid(player)) return
        (player.level().getBlockEntity(menu.controllerPos) as? NetworkControllerBlockEntity)?.smallestCpuFirst = payload.smallestFirst
    }

    /** Only for a [player] who has the Handler's screen open. */
    fun setWorkInBatches(player: ServerPlayer, payload: SetWorkInBatchesPayload) {
        val menu = player.containerMenu
        val pos = (menu as? ProcessingHandlerMenu)?.devicePos ?: (menu as? MultiProcessingHandlerMenu)?.devicePos
            ?: (menu as? AdvancedHandlerMenu)?.devicePos ?: return
        if (menu.containerId != payload.containerId || player.isSpectator || !menu.stillValid(player)) return
        (player.level().getBlockEntity(pos) as? ProcessingHandlerBlockEntity)?.worksInBatches = payload.on
    }

    private fun <T : CustomPacketPayload> PayloadRegistrar.toServer(type: CustomPacketPayload.Type<T>, codec: StreamCodec<in RegistryFriendlyByteBuf, T>, act: (T, ServerPlayer) -> Unit) {
        playToServer(type, codec) { payload, context -> act(payload, context.player() as ServerPlayer) }
    }

    /** The Handler at [pos], only for a [player] who has its screen open. */
    fun openHandler(player: ServerPlayer, pos: BlockPos): AdvancedHandler? {
        val menu = player.containerMenu as? AdvancedHandlerMenu ?: return null
        if (menu.devicePos != pos || player.isSpectator || !menu.stillValid(player)) return null
        return menu.handlerFor(player)
    }

    private fun changeHandler(player: ServerPlayer, pos: BlockPos, change: (ServerLevel, AdvancedHandler) -> Unit) {
        val handler = openHandler(player, pos) ?: return
        val level = player.level()
        change(level, handler)
        AdvancedHandlerServerLogic.pushStateSyncIfOpen(level, player, handler)
    }
}
