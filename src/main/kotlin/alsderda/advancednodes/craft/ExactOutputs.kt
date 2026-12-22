package alsderda.advancednodes.craft

import damien.nodeworks.network.InstructionSetMatch
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.network.ProcessingApiMatch
import net.minecraft.core.component.DataComponentPatch

/**
 * Nodeworks looks up the recipe for an item without data by its id alone, and may take one that
 * makes the item with data. Whoever ordered the plain item then never gets it, and a Stock
 * Manager orders on and on. A recipe for the plain item goes first if there is one.
 */
object ExactOutputs {

    private fun NetworkSnapshot.plainProcessing(id: String) = findAllProcessingApisByOutput(id, DataComponentPatch.EMPTY).firstOrNull()

    @JvmStatic
    fun instructionSet(network: NetworkSnapshot, id: String, found: InstructionSetMatch?): InstructionSetMatch? {
        val set = found?.instructionSet ?: return null
        if (set.alias == id || (set.outputKnown && set.outputComponents.isEmpty)) return found
        val plain = network.findInstructionSetsByOutput(id).filter { it.instructionSet.outputComponents.isEmpty }
        // A set from an old version doesn't say what data its output has, most have none.
        return plain.firstOrNull { it.instructionSet.outputKnown } ?: plain.firstOrNull()
            // Without an Instruction Set, Nodeworks goes on to the Processing Sets.
            ?: found.takeIf { network.plainProcessing(id) == null }
    }

    @JvmStatic
    fun processingSet(network: NetworkSnapshot, id: String, found: ProcessingApiMatch?): ProcessingApiMatch? =
        if (found == null) null else network.plainProcessing(id) ?: found
}
