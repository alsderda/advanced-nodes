package alsderda.advancednodes.mixin;

import alsderda.advancednodes.bridge.EarlyPull;
import damien.nodeworks.script.cpu.Operation;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Saves with a pull that its items were collected, so a reload doesn't take them again. */
@Mixin(value = Operation.class, remap = false)
public abstract class OperationMixin implements EarlyPull {

    @Unique
    private boolean advancedNodes$collected;

    @Override
    public boolean getAdvancedNodesCollected() {
        return advancedNodes$collected;
    }

    @Override
    public void setAdvancedNodesCollected(boolean collected) {
        advancedNodes$collected = collected;
    }

    @Inject(method = "saveToNBT", at = @At("TAIL"))
    private void advancedNodes$save(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        if (advancedNodes$collected) tag.putBoolean("advanced_nodes_collected", true);
    }
}
