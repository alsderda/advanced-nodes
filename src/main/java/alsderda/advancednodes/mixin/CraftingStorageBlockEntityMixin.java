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
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Nodeworks' Crafting Buffer block entity, built by one of the {@link BufferTier} blocks, takes
 * Advanced Nodes' block entity type and holds more items.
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
        BufferTier tier = BufferTier.of(((BlockEntity) (Object) this).getBlockState().getBlock());
        return tier == null ? capacity : capacity * tier.getTimes();
    }
}
