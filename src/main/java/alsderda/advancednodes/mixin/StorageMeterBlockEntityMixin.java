package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import alsderda.advancednodes.bridge.AdvancedStateHolder;
import alsderda.advancednodes.meter.AdvancedMeter;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import damien.nodeworks.block.entity.StorageMeterBlockEntity;
import damien.nodeworks.network.ChannelFilter;
import damien.nodeworks.script.NetworkInventoryCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Nodeworks' Storage Meter block entity, built by the Advanced Storage Meter block, takes Advanced
 * Nodes' block entity type and can watch a fluid instead of an item, see {@link AdvancedMeter}.
 */
@Mixin(value = StorageMeterBlockEntity.class, remap = false)
public abstract class StorageMeterBlockEntityMixin implements AdvancedStateHolder {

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

    @Unique
    private StorageMeterBlockEntity advancedNodes$self() {
        return (StorageMeterBlockEntity) (Object) this;
    }

    @ModifyArg(
        method = "<init>",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/BlockEntity;<init>(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"),
        index = 0
    )
    private static BlockEntityType<?> advancedNodes$type(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        return AnHooks.meterType(type, state);
    }

    /** A meter without a target is off, but one that watches a fluid has none either. */
    @ModifyExpressionValue(method = "serverTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;isEmpty()Z"))
    private boolean advancedNodes$hasNoTarget(boolean empty) {
        return empty && AdvancedMeter.fluidOf(advancedNodes$self()) == null;
    }

    @WrapOperation(
        method = "updateCount",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/script/NetworkInventoryCache;variantCount(Ldamien/nodeworks/network/ChannelFilter;Ljava/lang/String;Lnet/minecraft/core/component/DataComponentPatch;)J")
    )
    private long advancedNodes$countFluid(NetworkInventoryCache cache, ChannelFilter channel, String itemId, DataComponentPatch patch, Operation<Long> original) {
        Long fluid = AdvancedMeter.count(advancedNodes$self(), cache, channel);
        return fluid != null ? fluid : original.call(cache, channel, itemId, patch);
    }

    /** Nodeworks has no recipes that make a fluid. */
    @Inject(method = "submitCraft", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$fluidsAreNotCrafted(ServerLevel level, CallbackInfo ci) {
        if (AdvancedMeter.fluidOf(advancedNodes$self()) != null) ci.cancel();
    }

    @Inject(method = "setTarget", at = @At("HEAD"))
    private void advancedNodes$targetSet(ItemStack target, CallbackInfo ci) {
        AdvancedMeter.targetSet(advancedNodes$self());
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"))
    private void advancedNodes$save(ValueOutput output, CallbackInfo ci) {
        AdvancedMeter.save(advancedNodes$self(), output);
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void advancedNodes$load(ValueInput input, CallbackInfo ci) {
        AdvancedMeter.load(advancedNodes$self(), input);
    }
}
