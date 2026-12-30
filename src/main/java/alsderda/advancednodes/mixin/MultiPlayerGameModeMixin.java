package alsderda.advancednodes.mixin;

import alsderda.advancednodes.tool.ToolMining;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A shorter pause after a block that a building tool picked up. */
@Mixin(value = MultiPlayerGameMode.class, remap = false)
public abstract class MultiPlayerGameModeMixin {
    @Shadow @Final private Minecraft minecraft;

    /** By the time the pause starts, the block is gone. */
    @Inject(method = "continueDestroyBlock", at = @At("HEAD"))
    private void advancedNodes$look(BlockPos pos, Direction direction, CallbackInfoReturnable<Boolean> cir, @Share("picks") LocalBooleanRef picks) {
        picks.set(ToolMining.picks(minecraft.player.getMainHandItem(), minecraft.level, pos, minecraft.level.getBlockState(pos)));
    }

    /** The first 5 is the pause in creative mode. */
    @ModifyExpressionValue(method = "continueDestroyBlock", at = @At(value = "CONSTANT", args = "intValue=5", ordinal = 1))
    private int advancedNodes$pause(int ticks, BlockPos pos, Direction direction, @Share("picks") LocalBooleanRef picks) {
        return picks.get() ? ToolMining.pause() : ticks;
    }
}
