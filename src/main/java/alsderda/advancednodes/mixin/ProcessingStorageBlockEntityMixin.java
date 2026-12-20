package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import alsderda.advancednodes.migration.LegacyMigration;
import alsderda.advancednodes.bridge.AdvancedStateHolder;
import alsderda.advancednodes.storage.AdvancedStorage;
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Nodeworks' Processing Storage block entity, built by the Advanced Storage block, becomes
 * the Advanced Processing Storage: Advanced Nodes' block entity type, a tag index
 * ({@link AdvancedStorage}), and a nudge to Advanced Handlers whenever its sets change.
 */
@Mixin(value = ProcessingStorageBlockEntity.class, remap = false)
public abstract class ProcessingStorageBlockEntityMixin implements AdvancedStateHolder {

    @Unique
    private Object advancedNodes$state;

    @Override
    public Object getAdvancedNodesState() {
        return advancedNodes$state;
    }

    @Override
    public void setAdvancedNodesState(Object state) {
        advancedNodes$state = state;
    }

    @ModifyArg(
        method = "<init>",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/BlockEntity;<init>(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"),
        index = 0
    )
    private static BlockEntityType<?> advancedNodes$type(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        return AnHooks.storageType(type, state);
    }

    @Unique
    private void advancedNodes$changed() {
        AdvancedStorage.changed((ProcessingStorageBlockEntity) (Object) this);
    }

    @Inject(method = "setItem", at = @At("TAIL"))
    private void advancedNodes$setItem(int slot, ItemStack stack, CallbackInfo ci) {
        advancedNodes$changed();
    }

    @Inject(method = "removeItem", at = @At("TAIL"))
    private void advancedNodes$removeItem(int slot, int amount, CallbackInfoReturnable<ItemStack> cir) {
        advancedNodes$changed();
    }

    @Inject(method = "removeItemNoUpdate", at = @At("TAIL"))
    private void advancedNodes$removeItemNoUpdate(int slot, CallbackInfoReturnable<ItemStack> cir) {
        advancedNodes$changed();
    }

    @Inject(method = "clearContent", at = @At("TAIL"))
    private void advancedNodes$clearContent(CallbackInfo ci) {
        advancedNodes$changed();
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void advancedNodes$load(ValueInput input, CallbackInfo ci) {
        LegacyMigration.loaded((ProcessingStorageBlockEntity) (Object) this);
        advancedNodes$changed();
    }

    @Inject(method = "setLevel", at = @At("TAIL"))
    private void advancedNodes$setLevel(Level level, CallbackInfo ci) {
        LegacyMigration.loaded((ProcessingStorageBlockEntity) (Object) this);
        advancedNodes$changed();
    }

    @Inject(method = "setRemoved", at = @At("TAIL"))
    private void advancedNodes$setRemoved(CallbackInfo ci) {
        advancedNodes$changed();
    }
}
