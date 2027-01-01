package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import alsderda.advancednodes.craft.BufferTier;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import damien.nodeworks.block.entity.CraftingStorageBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Nodeworks' Crafting Buffer block entity, built by one of the {@link BufferTier} blocks, takes
 * Advanced Nodes' block entity type, holds more items and makes more heat.
 */
@Mixin(value = CraftingStorageBlockEntity.class, remap = false)
public abstract class CraftingStorageBlockEntityMixin {

    @ModifyArg(
        method = "<init>",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/BlockEntity;<init>(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"),
        index = 0
    )
    private static BlockEntityType<?> advancedNodes$type(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        return AnHooks.bufferType(type, state);
    }

    @ModifyReturnValue(method = "getStorageCapacity", at = @At("RETURN"))
    private long advancedNodes$capacity(long capacity) {
        BufferTier tier = advancedNodes$tier();
        return tier == null ? capacity : capacity * tier.getTimes();
    }

    @ModifyReturnValue(method = "getStorageHeat", at = @At("RETURN"))
    private int advancedNodes$heat(int heat) {
        BufferTier tier = advancedNodes$tier();
        return tier == null ? heat : heat + tier.getExtraHeat();
    }

    @Unique
    private BufferTier advancedNodes$tier() {
        return BufferTier.of(((BlockEntity) (Object) this).getBlockState().getBlock());
    }
}
