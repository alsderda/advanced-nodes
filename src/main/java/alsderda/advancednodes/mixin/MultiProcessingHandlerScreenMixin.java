package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.BatchesToggle;
import damien.nodeworks.screen.MultiProcessingHandlerMenu;
import damien.nodeworks.screen.MultiProcessingHandlerScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds the Work in Batches button, see {@link BatchesToggle}. */
@Mixin(value = MultiProcessingHandlerScreen.class, remap = false)
public abstract class MultiProcessingHandlerScreenMixin extends AbstractContainerScreen<MultiProcessingHandlerMenu> {

    private MultiProcessingHandlerScreenMixin(MultiProcessingHandlerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 176, 276);
    }

    /** Beside the window, as on the Processing Handler's screen. */
    @Inject(method = "init", at = @At("TAIL"))
    private void advancedNodes$addBatches(CallbackInfo ci) {
        addRenderableWidget(new BatchesToggle(leftPos, topPos, menu.containerId, menu.getDevicePos()));
    }
}
