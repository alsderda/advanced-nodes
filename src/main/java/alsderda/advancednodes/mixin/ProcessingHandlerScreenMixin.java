package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.BatchesToggle;
import damien.nodeworks.screen.ProcessingHandlerMenu;
import damien.nodeworks.screen.ProcessingHandlerScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds the Work in Batches button, see {@link BatchesToggle}. */
@Mixin(value = ProcessingHandlerScreen.class, remap = false)
public abstract class ProcessingHandlerScreenMixin extends AbstractContainerScreen<ProcessingHandlerMenu> {

    private ProcessingHandlerScreenMixin(ProcessingHandlerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 224, 154);
    }

    /** The screen drops all its widgets whenever it rebuilds its channel pickers. */
    @Inject(method = "rebuildPickers", at = @At("RETURN"))
    private void advancedNodes$addBatches(CallbackInfo ci) {
        addRenderableWidget(new BatchesToggle(leftPos, topPos, menu.containerId, menu.getDevicePos()));
    }
}
