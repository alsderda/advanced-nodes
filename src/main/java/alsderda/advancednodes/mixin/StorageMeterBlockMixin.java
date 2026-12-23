package alsderda.advancednodes.mixin;

import alsderda.advancednodes.meter.AdvancedMeter;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import damien.nodeworks.block.StorageMeterBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The Advanced Storage Meter opens its own screen where Nodeworks would open the ordinary one. */
@Mixin(value = StorageMeterBlock.class, remap = false)
public abstract class StorageMeterBlockMixin {

    @Inject(
        method = "useWithoutItem",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/platform/PlatformServices;getMenu()Ldamien/nodeworks/platform/MenuService;"),
        cancellable = true
    )
    private void advancedNodes$openMenu(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir) {
        if (player instanceof ServerPlayer opener && AdvancedMeter.openMenu(opener, level.getBlockEntity(pos))) cir.setReturnValue(InteractionResult.SUCCESS);
    }

    /** The item a meter watches opens its screen, any other becomes the new target. A bucket of the fluid it watches counts as the former. */
    @WrapOperation(
        method = "useItemOn",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;isSameItemSameComponents(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z")
    )
    private boolean advancedNodes$isTarget(ItemStack held, ItemStack target, Operation<Boolean> original, @Local(argsOnly = true) Level level, @Local(argsOnly = true) BlockPos pos) {
        return original.call(held, target) || AdvancedMeter.isBucketOfFluid(level.getBlockEntity(pos), held);
    }
}
