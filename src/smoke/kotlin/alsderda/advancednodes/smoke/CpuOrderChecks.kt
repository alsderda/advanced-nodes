package alsderda.advancednodes.smoke

import alsderda.advancednodes.network.AnNetwork
import alsderda.advancednodes.network.SetCpuOrderPayload
import alsderda.advancednodes.policy.smallestCpuFirst
import alsderda.advancednodes.smoke.LiveNetwork.Companion.LOG
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.NetworkControllerBlockEntity
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.screen.NetworkControllerMenu
import damien.nodeworks.script.CraftingHelper
import net.minecraft.core.BlockPos
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.entity.BlockEntity
import net.neoforged.neoforge.common.util.FakePlayerFactory

/** The Network Controller's CPU order, on a network with a small and a large Crafting CPU. */
internal object CpuOrderChecks {
    private const val KEY = "advanced_nodes_smallest_cpu_first"

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build()
        val small = origin.east(4)
        val large = origin.south()
        val placed = listOf(large, large.south(), large.below())
        SmokeScenarios.place(level, placed[0], ModBlocks.CRAFTING_CORE.defaultBlockState())
        for (pos in placed.drop(1)) SmokeScenarios.place(level, pos, ModBlocks.CRAFTING_STORAGE.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, origin)
        net.run(5)
        fun controller() = level.getBlockEntity(origin) as NetworkControllerBlockEntity
        fun cpu(pos: BlockPos) = level.getBlockEntity(pos) as CraftingCoreBlockEntity
        check("one CPU is larger", cpu(small).isFormed && cpu(large).bufferCapacity > cpu(small).bufferCapacity) { "${cpu(small).bufferCapacity} ${cpu(large).bufferCapacity}" }

        fun goesTo(what: String, expected: BlockPos) {
            net.storage.clearContent()
            net.storage.setItem(0, ItemStack(LOG, 1))
            net.recount()
            val craft = CraftingHelper.craft("minecraft:oak_planks", 4, level, NetworkDiscovery.discoverNetwork(level, origin))
            val busy = listOf(small, large).filter { cpu(it).isCrafting || !cpu(it).scheduler.isIdle }
            check(what, craft != null && busy == listOf(expected)) { "${CraftingHelper.lastFailReason}, busy $busy" }
            net.runUntil(3000) { listOf(small, large).all { cpu(it).scheduler.isIdle && !cpu(it).isCrafting } }
        }

        check("a new Controller starts with the smallest CPU", controller().smallestCpuFirst)
        goesTo("a new Controller sends a craft to the smallest CPU", small)

        // As a world from before the setting has it.
        val saved = controller().saveWithFullMetadata(level.registryAccess())
        check("the CPU order is saved", saved.getBooleanOr(KEY, false))
        saved.remove(KEY)
        val old = BlockEntity.loadStatic(origin, level.getBlockState(origin), saved, level.registryAccess()) as NetworkControllerBlockEntity
        check("a Controller from before the setting starts with the largest CPU", !old.smallestCpuFirst)
        controller().smallestCpuFirst = false
        goesTo("then a craft goes to the largest CPU", large)
        net.reload(origin)
        check("the CPU order is kept over a reload", !controller().smallestCpuFirst)
        check("clients get the CPU order", controller().getUpdateTag(level.registryAccess()).getBooleanOr(KEY, true).not())

        val player = FakePlayerFactory.getMinecraft(level)
        val at = player.position()
        player.setPos(origin.x + 0.5, origin.y + 1.0, origin.z + 0.5)
        AnNetwork.setCpuOrder(player, SetCpuOrderPayload(7, true))
        check("without its screen the CPU order can't be changed", !controller().smallestCpuFirst)
        player.containerMenu = NetworkControllerMenu.createServer(7, player.inventory, controller())
        AnNetwork.setCpuOrder(player, SetCpuOrderPayload(6, true))
        check("nor from another screen", !controller().smallestCpuFirst)
        AnNetwork.setCpuOrder(player, SetCpuOrderPayload(7, true))
        check("the Controller's screen changes the CPU order", controller().smallestCpuFirst)
        player.containerMenu = player.inventoryMenu
        player.setPos(at)
        goesTo("and the next craft follows it", small)

        for (pos in placed.reversed()) level.removeBlock(pos, false)
        net.clear()
    }
}
