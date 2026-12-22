package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import damien.nodeworks.script.cpu.HandlerReservations;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Crafting Cards on one machine take turns: their jobs reserve the machine, not the card. */
@Mixin(value = HandlerReservations.class, remap = false)
public abstract class HandlerReservationsMixin {

    @ModifyVariable(
        method = {
            "holder(Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/core/BlockPos;)Ldamien/nodeworks/script/cpu/HandlerReservations$Holder;",
            "reserve(Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/core/BlockPos;Ldamien/nodeworks/script/cpu/HandlerReservations$Holder;)Z"
        },
        at = @At("HEAD"), argsOnly = true, require = 2
    )
    private BlockPos advancedNodes$machine(BlockPos pos) {
        return AnHooks.reservationPos(pos);
    }
}
