package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.AdvancedNodeClient;
import damien.nodeworks.screen.NodeSideScreen;
import damien.nodeworks.screen.NodeSideScreenHandler;
import java.util.List;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Right-clicking a card in an Advanced Node's screen opens its settings, and its tooltip says so. */
@Mixin(value = NodeSideScreen.class, remap = false)
public abstract class NodeSideScreenMixin extends AbstractContainerScreen<NodeSideScreenHandler> {

    private NodeSideScreenMixin(NodeSideScreenHandler menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 176, 166);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$configure(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        if (AdvancedNodeClient.INSTANCE.clicked(menu, hoveredSlot, event.button())) cir.setReturnValue(true);
    }

    @Override
    protected List<Component> getTooltipFromContainerItem(ItemStack stack) {
        return AdvancedNodeClient.INSTANCE.tooltip(menu, hoveredSlot, super.getTooltipFromContainerItem(stack));
    }
}
