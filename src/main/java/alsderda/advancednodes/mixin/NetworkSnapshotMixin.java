package alsderda.advancednodes.mixin;

import alsderda.advancednodes.craft.ExactOutputs;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import damien.nodeworks.network.InstructionSetMatch;
import damien.nodeworks.network.NetworkSnapshot;
import damien.nodeworks.network.ProcessingApiMatch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A plain item is made by a recipe for the plain item, see {@link ExactOutputs}. */
@Mixin(value = NetworkSnapshot.class, remap = false)
public abstract class NetworkSnapshotMixin {

    @ModifyReturnValue(method = "findInstructionSet", at = @At("RETURN"))
    private InstructionSetMatch advancedNodes$plainInstructionSet(InstructionSetMatch found, String id) {
        return ExactOutputs.instructionSet((NetworkSnapshot) (Object) this, id, found);
    }

    @ModifyReturnValue(method = "findProcessingApi", at = @At("RETURN"))
    private ProcessingApiMatch advancedNodes$plainProcessingSet(ProcessingApiMatch found, String id) {
        return ExactOutputs.processingSet((NetworkSnapshot) (Object) this, id, found);
    }
}
