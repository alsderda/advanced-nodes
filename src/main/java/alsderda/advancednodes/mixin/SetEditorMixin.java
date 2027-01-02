package alsderda.advancednodes.mixin;

import alsderda.advancednodes.manager.StoredSetEdit;
import damien.nodeworks.screen.InstructionSetScreenHandler;
import damien.nodeworks.screen.ProcessingSetScreenHandler;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Puts a set edited from a Recipe Manager back into its storage, after the editor saved to it. */
@Mixin(value = {InstructionSetScreenHandler.class, ProcessingSetScreenHandler.class}, remap = false)
public abstract class SetEditorMixin {
    @Inject(method = "removed", at = @At("RETURN"))
    private void advancedNodes$closed(Player player, CallbackInfo ci) {
        StoredSetEdit.finished(player);
    }
}
