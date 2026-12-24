package alsderda.advancednodes.mixin;

import alsderda.advancednodes.bridge.CpuOrderHolder;
import damien.nodeworks.block.entity.NetworkControllerBlockEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Whether a Controller's network sends crafts to the smallest CPU first. On for one that is
 * placed. One saved without the setting was placed before there was one, and keeps Nodeworks'
 * order. Clients get it with the rest of what the block entity saves.
 */
@Mixin(value = NetworkControllerBlockEntity.class, remap = false)
public abstract class NetworkControllerBlockEntityMixin implements CpuOrderHolder {

    @Unique private static final String ADVANCED_NODES$KEY = "advanced_nodes_smallest_cpu_first";
    @Unique private boolean advancedNodes$smallestCpuFirst = true;

    @Override
    public boolean advancedNodesSmallestCpuFirst() {
        return advancedNodes$smallestCpuFirst;
    }

    @Override
    public void advancedNodesSetSmallestCpuFirst(boolean on) {
        if (advancedNodes$smallestCpuFirst == on) return;
        advancedNodes$smallestCpuFirst = on;
        BlockEntity self = (BlockEntity) (Object) this;
        self.setChanged();
        if (self.getLevel() != null) self.getLevel().sendBlockUpdated(self.getBlockPos(), self.getBlockState(), self.getBlockState(), Block.UPDATE_ALL);
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"))
    private void advancedNodes$save(ValueOutput output, CallbackInfo ci) {
        output.putBoolean(ADVANCED_NODES$KEY, advancedNodes$smallestCpuFirst);
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void advancedNodes$load(ValueInput input, CallbackInfo ci) {
        advancedNodes$smallestCpuFirst = input.getBooleanOr(ADVANCED_NODES$KEY, false);
    }
}
