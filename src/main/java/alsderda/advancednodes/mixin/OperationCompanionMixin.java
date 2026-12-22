package alsderda.advancednodes.mixin;

import alsderda.advancednodes.bridge.EarlyPull;
import damien.nodeworks.script.cpu.Operation;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "damien.nodeworks.script.cpu.Operation$Companion", remap = false)
public abstract class OperationCompanionMixin {

    @Inject(method = "loadFromNBT", at = @At("RETURN"))
    private void advancedNodes$load(CompoundTag tag, HolderLookup.Provider registries, CallbackInfoReturnable<Operation> cir) {
        if ((Object) cir.getReturnValue() instanceof EarlyPull pull) pull.setAdvancedNodesCollected(tag.getBooleanOr("advanced_nodes_collected", false));
    }
}
