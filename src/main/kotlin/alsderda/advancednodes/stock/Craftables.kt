package alsderda.advancednodes.stock

import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.script.cpu.BlockHandlerRegistry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate

/** What a network can craft: the results of its Instruction Sets, and of its Processing Sets
 *  that something handles. Results a machine only sometimes gives don't count. */
object Craftables {
    fun on(level: ServerLevel, snapshot: NetworkSnapshot): Set<ItemStackTemplate> {
        val out = LinkedHashSet<ItemStackTemplate>()
        forEach(level, snapshot, { true }) { if (!it.isEmpty) out += StockSettings.key(it) }
        return out
    }

    /** Whether [item] is in [on], without gathering the rest. */
    fun has(level: ServerLevel, snapshot: NetworkSnapshot, item: ItemStackTemplate): Boolean {
        val wanted = item.item().value()
        forEach(level, snapshot, { it === wanted }) { if (it.item === wanted && it.componentsPatch == item.components()) return true }
        return false
    }

    /** Visits the results whose item passes [wanted], the check that is cheap. */
    private inline fun forEach(level: ServerLevel, snapshot: NetworkSnapshot, wanted: (Item) -> Boolean, visit: (ItemStack) -> Unit) {
        if (!snapshot.hasController) return
        for (crafter in snapshot.crafters) for (set in crafter.instructionSets) {
            val item = Identifier.tryParse(set.outputItemId)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) } ?: continue
            if (wanted(item)) visit(ItemStack(item).also { it.applyComponents(set.outputComponents) })
        }
        for (storage in snapshot.processingApis) {
            val network = storage.remoteNetworkId ?: snapshot.networkId
            val terminals = storage.remoteTerminalPositions ?: snapshot.terminalPositions
            for (api in storage.apis) {
                if (api.outputs.none { !it.optional && wanted(it.stack.item) }) continue
                val handled = BlockHandlerRegistry.find(network, api.name) != null ||
                    PlatformServices.modState.findProcessingEngine(level, terminals, api.name, storage.remoteDimension, api) != null
                if (handled) for (output in api.outputs) if (!output.optional) visit(output.stack)
            }
        }
    }
}
