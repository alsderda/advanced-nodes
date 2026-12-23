package alsderda.advancednodes.stock

import alsderda.advancednodes.craft.CraftTarget
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.script.RecipeIngredient
import damien.nodeworks.script.cpu.BlockHandlerRegistry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack

/** What a network can craft: the results of its Instruction Sets, and of its Processing Sets
 *  that something handles. Results a machine only sometimes gives don't count. */
object Craftables {
    fun on(level: ServerLevel, snapshot: NetworkSnapshot): Set<CraftTarget> {
        val out = LinkedHashSet<CraftTarget>()
        forEach(level, snapshot, { true }) { made -> CraftTarget.of(made)?.let { out += it } }
        return out
    }

    /** Whether [target] is in [on], without gathering the rest. */
    fun has(level: ServerLevel, snapshot: NetworkSnapshot, target: CraftTarget): Boolean {
        val wanted = target.id
        forEach(level, snapshot, { it == wanted }) {
            if (it.itemId == wanted && (target.item == null || it.stack.componentsPatch == target.item.components())) return true
        }
        return false
    }

    /** Visits the results whose id passes [wanted], the check that is cheap. */
    private inline fun forEach(level: ServerLevel, snapshot: NetworkSnapshot, wanted: (String) -> Boolean, visit: (RecipeIngredient) -> Unit) {
        if (!snapshot.hasController) return
        for (crafter in snapshot.crafters) for (set in crafter.instructionSets) {
            if (!wanted(set.outputItemId)) continue
            val item = Identifier.tryParse(set.outputItemId)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) } ?: continue
            visit(RecipeIngredient(ItemStack(item).also { it.applyComponents(set.outputComponents) }, 1))
        }
        for (storage in snapshot.processingApis) {
            val network = storage.remoteNetworkId ?: snapshot.networkId
            val terminals = storage.remoteTerminalPositions ?: snapshot.terminalPositions
            for (api in storage.apis) {
                if (api.outputs.none { !it.optional && wanted(it.itemId) }) continue
                val handled = BlockHandlerRegistry.find(network, api.name) != null ||
                    PlatformServices.modState.findProcessingEngine(level, terminals, api.name, storage.remoteDimension, api) != null
                if (handled) for (output in api.outputs) if (!output.optional) visit(output)
            }
        }
    }
}
