package alsderda.advancednodes

import alsderda.advancednodes.antenna.AdvancedAntenna
import alsderda.advancednodes.client.AnClient
import alsderda.advancednodes.config.AnClientConfig
import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.handler.AdvancedHandlerTracker
import alsderda.advancednodes.interfaces.InterfaceHandlers
import alsderda.advancednodes.item.AdvancedUpgradeItem
import alsderda.advancednodes.item.OldSets
import alsderda.advancednodes.manager.StoredSetEdit
import alsderda.advancednodes.network.AnNetwork
import alsderda.advancednodes.network.OldSetsPayload
import alsderda.advancednodes.node.NodeCardEdit
import alsderda.advancednodes.node.NodeWarnings
import alsderda.advancednodes.policy.CardClaims
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnCreativeTab
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.registry.AnMenus
import alsderda.advancednodes.star.MicroStarBlock
import alsderda.advancednodes.star.MicroStars
import alsderda.advancednodes.star.StarCommand
import alsderda.advancednodes.terminal.AdvancedTerminal
import alsderda.advancednodes.terminal.GridGhosts
import alsderda.advancednodes.tool.CardPanel
import alsderda.advancednodes.tool.InstantBuilding
import alsderda.advancednodes.tool.ToolBuilding
import alsderda.advancednodes.tool.ToolMining
import alsderda.advancednodes.tool.ToolOrders
import alsderda.advancednodes.tool.ToolPickup
import alsderda.advancednodes.tool.ToolStatus
import alsderda.advancednodes.upgrade.UpgradeTarget
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.context.UseOnContext
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.EventPriority
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.ModContainer
import net.neoforged.fml.common.Mod
import net.neoforged.fml.config.ModConfig
import net.neoforged.fml.loading.FMLEnvironment
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent
import net.neoforged.neoforge.event.server.ServerStoppingEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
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
        container.registerConfig(ModConfig.Type.CLIENT, AnClientConfig.SPEC)
        container.registerConfig(ModConfig.Type.SERVER, AnServerConfig.SPEC)
        modBus.addListener(AnServerConfig::onConfigEvent)
        modBus.addListener(::onRegister)
        modBus.addListener(::onCapabilities)
        modBus.addListener(AnNetwork::register)
        modBus.addListener(OldSets::onWorldOpened)

        NeoForge.EVENT_BUS.addListener(::onServerTick)
        NeoForge.EVENT_BUS.addListener(::onServerAboutToStart)
        NeoForge.EVENT_BUS.addListener(::onServerStopping)
        NeoForge.EVENT_BUS.addListener(::onRightClickBlock)
        NeoForge.EVENT_BUS.addListener(::onContainerOpen)
        NeoForge.EVENT_BUS.addListener(::onLogin)
        NeoForge.EVENT_BUS.addListener(MicroStarBlock::onBreak)
        NeoForge.EVENT_BUS.addListener(StarCommand::register)
        NeoForge.EVENT_BUS.addListener(ToolPickup::onPickup)
        NeoForge.EVENT_BUS.addListener(ToolBuilding::onRightClickBlock)
        // First, so that other mods can still slow it down.
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ToolMining::onBreakSpeed)

        if (FMLEnvironment.getDist() == Dist.CLIENT) {
            AnClient.register(modBus)
        }
        logger.info("Advanced Nodes initialized")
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

    private fun onCapabilities(event: RegisterCapabilitiesEvent) {
        event.registerBlockEntity(Capabilities.Energy.BLOCK, AnBlockEntities.MICRO_STAR_STORAGE) { entity, side -> entity.energyAt(side) }
        event.registerBlockEntity(Capabilities.Item.BLOCK, AnBlockEntities.ADVANCED_INTERFACE_HANDLER) { entity, _ -> AdvancedHandler.of(entity)?.interfaceHandler?.items }
        event.registerBlockEntity(Capabilities.Fluid.BLOCK, AnBlockEntities.ADVANCED_INTERFACE_HANDLER) { entity, _ -> AdvancedHandler.of(entity)?.interfaceHandler?.fluids }
    }

    /** Before any chunk loads, and once the server config is there. */
    private fun onServerAboutToStart(event: ServerAboutToStartEvent) {
        OldSets.onServerStarting(event.server)
        // For the recipes of the Crafting Buffers, see BufferRecipes.
        event.server.recipeManager.finalizeRecipeLoading(event.server.worldData.enabledFeatures())
    }

    private fun onLogin(event: PlayerEvent.PlayerLoggedInEvent) {
        (event.entity as? ServerPlayer)?.connection?.send(OldSetsPayload(OldSets.inWorld))
    }

    private fun onServerStopping(event: ServerStoppingEvent) {
        AdvancedHandlerTracker.reset()
        InterfaceHandlers.reset()
        CardClaims.reset()
        NodeCardEdit.reset()
        StoredSetEdit.reset()
        InstantBuilding.reset()
        ToolBuilding.reset()
        ToolOrders.reset()
        ToolStatus.reset()
    }

    private fun onContainerOpen(event: PlayerContainerEvent.Open) {
        val player = event.entity as? ServerPlayer ?: return
        AdvancedTerminal.menuOpened(player, event.container)
    }

    private fun onServerTick(event: ServerTickEvent.Post) {
        NodeCardEdit.tick()
        StoredSetEdit.tick()
        tick++
        AdvancedHandlerTracker.tick(tick)
        InterfaceHandlers.tick(event.server)
        MicroStars.settle(event.server, discardUnused = true)
        NodeWarnings.tick(event.server, tick)
        ToolBuilding.sendSounds()
        ToolOrders.tick(event.server)
        ToolStatus.tick(event.server, tick)
        CardPanel.tick(event.server, tick)
        GridGhosts.tick(tick)
    }

    /** The Upgrade works on a block whose own right-click opens a screen, so it acts
     *  before the block does. */
    private fun onRightClickBlock(event: PlayerInteractEvent.RightClickBlock) {
        if (event.itemStack.item !is AdvancedUpgradeItem) return
        if (UpgradeTarget.of(event.level.getBlockState(AdvancedAntenna.base(event.level, event.pos)).block) == null) return
        val context = UseOnContext(event.entity, event.hand, event.hitVec)
        val result = event.itemStack.useOn(context)
        event.cancellationResult = if (result == InteractionResult.PASS) InteractionResult.SUCCESS else result
        event.isCanceled = true
    }
}
