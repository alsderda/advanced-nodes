package alsderda.advancednodes.stock

import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.script.cpu.BlockHandlerRegistry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate

/** What a network can craft: the results of its Instruction Sets, and of its Processing Sets
 *  that something handles. Results a machine only sometimes gives don't count. */
object Craftables {
    fun on(level: ServerLevel, snapshot: NetworkSnapshot): Set<ItemStackTemplate> {
        val out = LinkedHashSet<ItemStackTemplate>()
        if (!snapshot.hasController) return out
        fun add(stack: ItemStack) {
            if (!stack.isEmpty) out += StockSettings.key(stack)
        }
        for (crafter in snapshot.crafters) for (set in crafter.instructionSets) {
            val item = Identifier.tryParse(set.outputItemId)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) } ?: continue
            add(ItemStack(item).also { it.applyComponents(set.outputComponents) })
        }
        for (storage in snapshot.processingApis) {
            val network = storage.remoteNetworkId ?: snapshot.networkId
            val terminals = storage.remoteTerminalPositions ?: snapshot.terminalPositions
            for (api in storage.apis) {
                val handled = BlockHandlerRegistry.find(network, api.name) != null ||
                    PlatformServices.modState.findProcessingEngine(level, terminals, api.name, storage.remoteDimension, api) != null
                if (handled) for (output in api.outputs) if (!output.optional) add(output.stack)
            }
        }
        return out
    }
}
