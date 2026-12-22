package alsderda.advancednodes

import alsderda.advancednodes.antenna.AdvancedAntenna
import alsderda.advancednodes.client.AnClient
import alsderda.advancednodes.config.AnClientConfig
import alsderda.advancednodes.config.AnConfig
import alsderda.advancednodes.handler.AdvancedHandlerTracker
import alsderda.advancednodes.item.AdvancedUpgradeItem
import alsderda.advancednodes.item.OldSets
import alsderda.advancednodes.network.AnNetwork
import alsderda.advancednodes.network.OldSetsPayload
import alsderda.advancednodes.node.NodeCardEdit
import alsderda.advancednodes.policy.CardClaims
import alsderda.advancednodes.policy.CpuOrder
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnCreativeTab
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.registry.AnMenus
import alsderda.advancednodes.terminal.AdvancedTerminal
import alsderda.advancednodes.upgrade.UpgradeTarget
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.context.UseOnContext
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.ModContainer
import net.neoforged.fml.common.Mod
import net.neoforged.fml.config.ModConfig
import net.neoforged.fml.event.config.ModConfigEvent
import net.neoforged.fml.loading.FMLEnvironment
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent
import net.neoforged.neoforge.event.server.ServerStartedEvent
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
        container.registerConfig(ModConfig.Type.SERVER, AnConfig.SPEC)
        container.registerConfig(ModConfig.Type.CLIENT, AnClientConfig.SPEC)
        modBus.addListener(::onConfig)
        modBus.addListener(::onRegister)
        modBus.addListener(AnNetwork::register)
        modBus.addListener(OldSets::onWorldOpened)

        NeoForge.EVENT_BUS.addListener(::onServerTick)
        NeoForge.EVENT_BUS.addListener(::onServerAboutToStart)
        NeoForge.EVENT_BUS.addListener(::onServerStarted)
        NeoForge.EVENT_BUS.addListener(::onServerStopping)
        NeoForge.EVENT_BUS.addListener(::onRightClickBlock)
        NeoForge.EVENT_BUS.addListener(::onContainerOpen)
        NeoForge.EVENT_BUS.addListener(::onLogin)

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

    private fun onConfig(event: ModConfigEvent) {
        if (event.config.spec !== AnConfig.SPEC) return
        if (event is ModConfigEvent.Unloading) {
            CpuOrder.apply(false)
            return
        }
        CpuOrder.apply(AnConfig.SMALLEST_CPU_FIRST.get())
    }

    /** Before any chunk with sets in it loads. */
    private fun onServerAboutToStart(event: ServerAboutToStartEvent) = OldSets.onServerStarting(event.server)

    private fun onLogin(event: PlayerEvent.PlayerLoggedInEvent) {
        (event.entity as? ServerPlayer)?.connection?.send(OldSetsPayload(OldSets.inWorld))
    }

    private fun onServerStarted(event: ServerStartedEvent) {
        CpuOrder.apply(AnConfig.SMALLEST_CPU_FIRST.get())
    }

    private fun onServerStopping(event: ServerStoppingEvent) {
        AdvancedHandlerTracker.reset()
        CardClaims.reset()
        NodeCardEdit.reset()
        CpuOrder.apply(false)
    }

    private fun onContainerOpen(event: PlayerContainerEvent.Open) {
        val player = event.entity as? ServerPlayer ?: return
        AdvancedTerminal.menuOpened(player, event.container)
    }

    private fun onServerTick(event: ServerTickEvent.Post) {
        NodeCardEdit.tick()
        tick++
        AdvancedHandlerTracker.tick(tick)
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
