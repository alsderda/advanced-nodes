package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import damien.nodeworks.block.BroadcastAntennaBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The Advanced Broadcast Antenna opens its own screen where Nodeworks would open the ordinary one. */
@Mixin(value = BroadcastAntennaBlock.class, remap = false)
public abstract class BroadcastAntennaBlockMixin {

    @Inject(
        method = "useWithoutItem",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/platform/PlatformServices;getMenu()Ldamien/nodeworks/platform/MenuService;"),
        cancellable = true
    )
    private void advancedNodes$openMenu(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir) {
        if (AnHooks.openAntennaMenu(level, pos, player)) cir.setReturnValue(InteractionResult.SUCCESS);
    }
}
