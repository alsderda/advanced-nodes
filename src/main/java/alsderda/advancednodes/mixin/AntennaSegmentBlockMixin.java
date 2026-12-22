package alsderda.advancednodes.mixin;

import alsderda.advancednodes.antenna.AdvancedAntenna;
import damien.nodeworks.block.AntennaSegmentBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Picking an upper part of an Advanced Broadcast Antenna gives that antenna. */
@Mixin(value = AntennaSegmentBlock.class, remap = false)
public abstract class AntennaSegmentBlockMixin {

    @Inject(method = "getCloneItemStack", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$pick(LevelReader level, BlockPos pos, BlockState state, boolean includeData, CallbackInfoReturnable<ItemStack> cir) {
        Block block = AdvancedAntenna.INSTANCE.pickedFrom(level, pos);
        if (block != null) cir.setReturnValue(new ItemStack(block));
    }
}
