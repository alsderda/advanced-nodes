package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.StoredSetClient;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** From an editor opened in a Recipe Manager straight back to it, without moving the mouse. Nodeworks' editors inherit this method. */
@Mixin(value = AbstractContainerScreen.class, remap = false)
public abstract class SetEditorScreenMixin {
    @Shadow @Final protected AbstractContainerMenu menu;

    @Inject(method = "onClose", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$backToManager(CallbackInfo ci) {
        if (StoredSetClient.close(menu)) ci.cancel();
    }
}
