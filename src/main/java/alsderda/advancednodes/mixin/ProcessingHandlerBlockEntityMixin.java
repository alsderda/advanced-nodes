package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import alsderda.advancednodes.bridge.BatchesHolder;
import alsderda.advancednodes.registry.AnBlockEntities;
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Whether a Handler works in batches. On for one that is placed. One saved without the setting
 * was placed before there was one, and keeps Nodeworks' routing. An Advanced Handler stays on, it
 * never had that routing. Clients get it with the rest of what the block entity saves.
 */
@Mixin(value = ProcessingHandlerBlockEntity.class, remap = false)
public abstract class ProcessingHandlerBlockEntityMixin implements BatchesHolder {

    @Unique private static final String ADVANCED_NODES$KEY = "advanced_nodes_work_in_batches";
    @Unique private boolean advancedNodes$worksInBatches = true;

    @Override
    public boolean advancedNodesWorksInBatches() {
        return advancedNodes$worksInBatches;
    }

    @Override
    public void advancedNodesSetWorksInBatches(boolean on) {
        if (advancedNodes$worksInBatches == on) return;
        advancedNodes$worksInBatches = on;
        BlockEntity self = (BlockEntity) (Object) this;
        self.setChanged();
        if (self.getLevel() != null) self.getLevel().sendBlockUpdated(self.getBlockPos(), self.getBlockState(), self.getBlockState(), Block.UPDATE_ALL);
    }

    @Inject(method = "preRemoveSideEffects", at = @At("TAIL"))
    private void advancedNodes$broken(BlockPos pos, BlockState state, CallbackInfo ci) {
        AnHooks.handlerBroken((ProcessingHandlerBlockEntity) (Object) this);
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"))
    private void advancedNodes$saveBatches(ValueOutput output, CallbackInfo ci) {
        output.putBoolean(ADVANCED_NODES$KEY, advancedNodes$worksInBatches);
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void advancedNodes$loadBatches(ValueInput input, CallbackInfo ci) {
        advancedNodes$worksInBatches = input.getBooleanOr(ADVANCED_NODES$KEY, AnBlockEntities.INSTANCE.isAdvancedHandler(((BlockEntity) (Object) this).getType()));
    }
}
