package alsderda.advancednodes.mixin;

import damien.nodeworks.script.cpu.Operation;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Up to 0.2.6 this add-on kept under its own key what a pull now saves as "collected". Without it a
 *  craft that was running then would take its ingredients twice. */
@Mixin(targets = "damien.nodeworks.script.cpu.Operation$Companion", remap = false)
public abstract class OperationCompanionMixin {

    @Inject(method = "loadFromNBT", at = @At("RETURN"))
    private void advancedNodes$load(CompoundTag tag, HolderLookup.Provider registries, CallbackInfoReturnable<Operation> cir) {
        if (cir.getReturnValue() instanceof Operation.Pull pull && tag.getBooleanOr("advanced_nodes_collected", false)) pull.setCollected(true);
    }
}
