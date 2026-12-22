package alsderda.advancednodes

import alsderda.advancednodes.antenna.AdvancedAntenna
import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.config.AnConfig
import alsderda.advancednodes.handler.AdvancedHandlerServerLogic
import alsderda.advancednodes.handler.AdvancedHandlerTracker
import alsderda.advancednodes.handler.ParallelMode
import alsderda.advancednodes.item.AdvancedUpgradeItem
import alsderda.advancednodes.migration.LegacyMigration
import alsderda.advancednodes.migration.MigrationRules
import alsderda.advancednodes.network.AdvancedHandlerStateSyncPayload
import alsderda.advancednodes.network.RecipeTagsPayload
import alsderda.advancednodes.network.SetDistributedPayload
import alsderda.advancednodes.network.SetParallelModePayload
import alsderda.advancednodes.network.SetRecipeTagPayload
import alsderda.advancednodes.network.SetTagModePayload
import alsderda.advancednodes.network.ToggleTagPayload
import alsderda.advancednodes.policy.CardClaims
import alsderda.advancednodes.policy.CpuOrder
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnCreativeTab
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.registry.AnMenus
import alsderda.advancednodes.item.AdvancedProcessingSet
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionResult
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.ModContainer
import net.neoforged.fml.common.Mod
import net.neoforged.fml.config.ModConfig
import net.neoforged.fml.event.config.ModConfigEvent
import net.neoforged.fml.loading.FMLEnvironment
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
import net.neoforged.neoforge.event.server.ServerStartedEvent
import net.neoforged.neoforge.event.server.ServerStoppingEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent
import net.neoforged.neoforge.registries.RegisterEvent
import org.slf4j.LoggerFactory

@Mod(AdvancedNodes.MOD_ID)
class AdvancedNodes(modBus: IEventBus, container: ModContainer) {

    companion object {
        const val MOD_ID = "advanced_nodes"
        private val logger = LoggerFactory.getLogger(MOD_ID)
        private var tick = 0L
    }

    init {
        ForkCheck.problem()?.let { throw IllegalStateException(it) }

        container.registerConfig(ModConfig.Type.SERVER, AnConfig.SPEC)
        container.registerConfig(ModConfig.Type.CLIENT, alsderda.advancednodes.config.AnClientConfig.SPEC)
        modBus.addListener(::onConfig)
        modBus.addListener(::onRegister)
        modBus.addListener(::registerPayloads)

        NeoForge.EVENT_BUS.addListener(::onServerTick)
        NeoForge.EVENT_BUS.addListener(::onLogin)
        NeoForge.EVENT_BUS.addListener(::onServerStarted)
        NeoForge.EVENT_BUS.addListener(::onServerStopping)
        NeoForge.EVENT_BUS.addListener(::onRightClickBlock)
        NeoForge.EVENT_BUS.addListener(::onContainerOpen)

        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            alsderda.advancednodes.client.AnClient.register(modBus)
        }
        logger.info("Advanced Nodes initialized, Nodeworks fork checked")
    }

    private fun onRegister(event: RegisterEvent) {
        // Cross-registry registration inside the BLOCK window, as Nodeworks does.
        event.register(Registries.BLOCK) {
            AnBlocks.register()
            AnItems.register()
            AnBlockEntities.register()
            AnCreativeTab.register()
        }
        event.register(Registries.MENU) { AnMenus.register() }
    }

    private fun onConfig(event: ModConfigEvent) {
        if (event.config.spec !== AnConfig.SPEC) return
        if (event is ModConfigEvent.Unloading) {
            CpuOrder.apply(false)
            return
        }
        CpuOrder.apply(AnConfig.SMALLEST_CPU_FIRST.get())
    }

    private fun onServerStarted(event: ServerStartedEvent) {
        CpuOrder.apply(AnConfig.SMALLEST_CPU_FIRST.get())
        if (System.getProperty("advanced_nodes.smoke") == "true") {
            val ok = alsderda.advancednodes.smoke.SmokeScenarios.run(event.server)
            logger.info("Advanced Nodes smoke check: server started, scenarios {}, stopping", if (ok) "passed" else "FAILED")
            event.server.halt(false)
        }
    }

    private fun onServerStopping(event: ServerStoppingEvent) {
        LegacyMigration.clear()
        AdvancedHandlerTracker.reset()
        CardClaims.reset()
        alsderda.advancednodes.node.NodeCardEdit.reset()
        CpuOrder.apply(false)
    }

    private fun onLogin(event: net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent) {
        val player = event.entity as? ServerPlayer ?: return
        LegacyMigration.convertSets(player.inventory)
        LegacyMigration.convertSets(player.enderChestInventory)
    }

    private fun onContainerOpen(event: net.neoforged.neoforge.event.entity.player.PlayerContainerEvent.Open) {
        val player = event.entity as? ServerPlayer ?: return
        alsderda.advancednodes.terminal.AdvancedTerminal.menuOpened(player, event.container)
    }

    private fun onServerTick(event: ServerTickEvent.Post) {
        LegacyMigration.tick()
        alsderda.advancednodes.node.NodeCardEdit.tick()
        tick++
        AdvancedHandlerTracker.tick(tick)
    }

    /** The Upgrade works on a block whose own right-click opens a screen, so it acts
     *  before the block does. */
    private fun onRightClickBlock(event: PlayerInteractEvent.RightClickBlock) {
        if (event.itemStack.item !is AdvancedUpgradeItem) return
        val id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(event.level.getBlockState(AdvancedAntenna.base(event.level, event.pos)).block).toString()
        if (MigrationRules.targetFor(id) == null) return
        val context = net.minecraft.world.item.context.UseOnContext(event.entity, event.hand, event.hitVec)
        val result = event.itemStack.useOn(context)
        event.cancellationResult = if (result == InteractionResult.PASS) InteractionResult.SUCCESS else result
        event.isCanceled = true
    }

    private fun registerPayloads(event: RegisterPayloadHandlersEvent) {
        val registrar = event.registrar("3")

        registrar.playToServer(ToggleTagPayload.TYPE, ToggleTagPayload.CODEC) { payload, context ->
            context.enqueueWork {
                val (level, entity) = handlerFor(context.player(), payload.pos) ?: return@enqueueWork
                AdvancedHandlerServerLogic.toggleTag(level, entity, payload.recipeTag, payload.selected)
                AdvancedHandlerServerLogic.pushStateSyncIfOpen(level, context.player() as ServerPlayer, entity)
            }
        }
        registrar.playToServer(SetTagModePayload.TYPE, SetTagModePayload.CODEC) { payload, context ->
            context.enqueueWork {
                val (level, entity) = handlerFor(context.player(), payload.pos) ?: return@enqueueWork
                AdvancedHandlerServerLogic.setTagMode(level, entity, payload.tagMode)
                AdvancedHandlerServerLogic.pushStateSyncIfOpen(level, context.player() as ServerPlayer, entity)
            }
        }
        registrar.playToServer(SetDistributedPayload.TYPE, SetDistributedPayload.CODEC) { payload, context ->
            context.enqueueWork {
                val (_, entity) = handlerFor(context.player(), payload.pos) ?: return@enqueueWork
                entity.setDistributed(payload.enabled)
            }
        }
        registrar.playToServer(SetParallelModePayload.TYPE, SetParallelModePayload.CODEC) { payload, context ->
            context.enqueueWork {
                val (_, entity) = handlerFor(context.player(), payload.pos) ?: return@enqueueWork
                entity.setParallelMode(ParallelMode.byId(payload.modeId) ?: return@enqueueWork)
            }
        }
        registrar.playToServer(SetRecipeTagPayload.TYPE, SetRecipeTagPayload.CODEC) { payload, context ->
            context.enqueueWork {
                AdvancedProcessingSet.applyTag(context.player(), payload.containerId, payload.recipeTag)
            }
        }
        registrar.playToServer(alsderda.advancednodes.network.RequestTerminalTagsPayload.TYPE, alsderda.advancednodes.network.RequestTerminalTagsPayload.CODEC) { payload, context ->
            context.enqueueWork {
                val player = context.player() as? ServerPlayer ?: return@enqueueWork
                val tags = alsderda.advancednodes.terminal.AdvancedTerminal.knownTags(player, payload.containerId) ?: return@enqueueWork
                context.reply(alsderda.advancednodes.network.TerminalTagsPayload(payload.containerId, tags))
            }
        }
        registrar.playToClient(alsderda.advancednodes.network.TerminalTagsPayload.TYPE, alsderda.advancednodes.network.TerminalTagsPayload.CODEC) { payload, context ->
            context.enqueueWork { alsderda.advancednodes.client.AdvancedTerminalClient.showTags(payload) }
        }
        registrar.playToServer(alsderda.advancednodes.network.EncodeCraftingPayload.TYPE, alsderda.advancednodes.network.EncodeCraftingPayload.CODEC) { payload, context ->
            context.enqueueWork {
                val player = context.player() as? ServerPlayer ?: return@enqueueWork
                alsderda.advancednodes.terminal.AdvancedTerminal.encodeCrafting(player, payload.containerId)
            }
        }
        registrar.playToServer(alsderda.advancednodes.network.EncodeProcessingPayload.TYPE, alsderda.advancednodes.network.EncodeProcessingPayload.CODEC) { payload, context ->
            context.enqueueWork {
                val player = context.player() as? ServerPlayer ?: return@enqueueWork
                alsderda.advancednodes.terminal.AdvancedTerminal.encodeProcessing(player, payload.containerId, payload.inputs, payload.outputs, payload.optional, payload.recipeTag)
            }
        }
        registrar.playToServer(alsderda.advancednodes.network.OpenNodeCardPayload.TYPE, alsderda.advancednodes.network.OpenNodeCardPayload.CODEC) { payload, context ->
            context.enqueueWork {
                val player = context.player() as? ServerPlayer ?: return@enqueueWork
                alsderda.advancednodes.node.NodeCardEdit.open(player, payload.containerId, payload.slot)
            }
        }
        registrar.playToServer(alsderda.advancednodes.network.StockActionPayload.TYPE, alsderda.advancednodes.network.StockActionPayload.CODEC) { payload, context ->
            context.enqueueWork {
                alsderda.advancednodes.stock.StockViewer.act(context.player(), payload)
            }
        }
        registrar.playToClient(alsderda.advancednodes.network.StockViewPayload.TYPE, alsderda.advancednodes.network.StockViewPayload.CODEC) { payload, context ->
            context.enqueueWork { alsderda.advancednodes.client.StockPanel.receive(payload) }
        }
        registrar.playToServer(alsderda.advancednodes.network.SetCraftingCardPayload.TYPE, alsderda.advancednodes.network.SetCraftingCardPayload.CODEC) { payload, context ->
            context.enqueueWork {
                val menu = context.player().containerMenu as? alsderda.advancednodes.card.CraftingCardMenu ?: return@enqueueWork
                if (menu.containerId == payload.containerId) menu.apply(context.player(), payload.settings)
            }
        }
        registrar.playToServer(alsderda.advancednodes.network.SetTransferCardPayload.TYPE, alsderda.advancednodes.network.SetTransferCardPayload.CODEC) { payload, context ->
            context.enqueueWork {
                val menu = context.player().containerMenu as? alsderda.advancednodes.card.AdvancedTransferCardMenu ?: return@enqueueWork
                if (menu.containerId == payload.containerId) menu.apply(context.player(), payload.settings, payload.channel)
            }
        }
        registrar.playToClient(alsderda.advancednodes.network.AdvancedTerminalStatePayload.TYPE, alsderda.advancednodes.network.AdvancedTerminalStatePayload.CODEC) { payload, context ->
            context.enqueueWork { alsderda.advancednodes.client.AdvancedTerminalClient.applyState(payload) }
        }
        registrar.playToClient(RecipeTagsPayload.TYPE, RecipeTagsPayload.CODEC) { payload, context ->
            context.enqueueWork { alsderda.advancednodes.client.AnClient.showTags(payload) }
        }
        registrar.playToClient(AdvancedHandlerStateSyncPayload.TYPE, AdvancedHandlerStateSyncPayload.CODEC) { payload, context ->
            context.enqueueWork { alsderda.advancednodes.client.AnClient.applyStateSync(payload) }
        }
    }

    private fun handlerFor(player: net.minecraft.world.entity.player.Player, pos: BlockPos): Pair<ServerLevel, AdvancedHandler>? {
        val level = player.level() as? ServerLevel ?: return null
        if (!player.blockPosition().closerThan(pos, 8.0)) return null
        val entity = AdvancedHandler.of(level.getBlockEntity(pos)) ?: return null
        return level to entity
    }
}
