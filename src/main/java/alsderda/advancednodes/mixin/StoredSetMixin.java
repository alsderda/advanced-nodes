package alsderda.advancednodes.mixin;

import alsderda.advancednodes.manager.StoredSetEdit;
import damien.nodeworks.screen.InstructionSetScreenHandler;
import damien.nodeworks.screen.ProcessingSetScreenHandler;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Nodeworks' recipe editors only save to a set the player carries. One opened from a Recipe Manager is in none of their
 *  slots, see {@link StoredSetEdit}. */
@Mixin(value = {InstructionSetScreenHandler.SaveMode.Handheld.class, ProcessingSetScreenHandler.SaveMode.Handheld.class}, remap = false)
public abstract class StoredSetMixin {
    @Shadow(remap = false) @Final private ItemStack set;

    @Inject(method = "setOf", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$stored(Player player, CallbackInfoReturnable<ItemStack> cir) {
        if (StoredSetEdit.isOpen(player, set)) cir.setReturnValue(set);
    }
}
