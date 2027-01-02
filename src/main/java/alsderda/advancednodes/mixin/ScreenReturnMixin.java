package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.ScreenReturnClient;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Recipe editors and card settings go straight back to the screen they were opened from, see {@link ScreenReturnClient}.
 *  Here because Nodeworks' screens inherit or call this method. */
@Mixin(value = AbstractContainerScreen.class, remap = false)
public abstract class ScreenReturnMixin {
    @Shadow @Final protected AbstractContainerMenu menu;

    @Inject(method = "onClose", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$goBack(CallbackInfo ci) {
        if (ScreenReturnClient.close(menu)) ci.cancel();
    }
}
