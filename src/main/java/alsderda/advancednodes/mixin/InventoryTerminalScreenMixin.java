package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.AdvancedTerminalClient;
import alsderda.advancednodes.client.AdvancedTerminalScreenHost;
import damien.nodeworks.screen.InventoryTerminalMenu;
import damien.nodeworks.screen.InventoryTerminalScreen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * The Advanced Terminal's buttons and Processing tab on Nodeworks' Inventory Terminal
 * screen, see {@link AdvancedTerminalClient}. Ordinary terminals get nothing: every hook
 * returns at once when the menu is not an advanced one.
 */
@Mixin(value = InventoryTerminalScreen.class, remap = false)
public abstract class InventoryTerminalScreenMixin extends AbstractContainerScreen<InventoryTerminalMenu> implements AdvancedTerminalScreenHost {

    @Shadow
    private int craftX;
    @Shadow
    private int craftY;
    @Shadow
    private boolean craftingCollapsed;

    private InventoryTerminalScreenMixin(InventoryTerminalMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 176, 166);
    }

    @Override
    public void advancedNodesRebuild() {
        rebuildWidgets();
    }

    @Override
    public List<AdvancedTerminalClient.DropSlot> advancedNodesDropSlots() {
        return AdvancedTerminalClient.INSTANCE.dropSlots(craftX, craftY, craftingCollapsed);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void advancedNodes$init(CallbackInfo ci) {
        for (AbstractWidget widget : AdvancedTerminalClient.INSTANCE.widgets(menu, font, craftX, craftY, craftingCollapsed)) {
            addRenderableWidget(widget);
        }
    }

    @Inject(method = "extractBackground", at = @At("TAIL"))
    private void advancedNodes$background(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        AdvancedTerminalClient.INSTANCE.drawBackground(menu, graphics, font, craftX, craftY, craftingCollapsed);
    }

    /** Items under the open tag field aren't hovered. */
    @ModifyVariable(method = "extractRenderState", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int advancedNodes$hover(int mouseX, GuiGraphicsExtractor graphics, int originalX, int mouseY, float partialTick) {
        return AdvancedTerminalClient.INSTANCE.overTagField(mouseX, mouseY) ? -1000 : mouseX;
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void advancedNodes$tooltips(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        AdvancedTerminalClient.INSTANCE.drawTagField(graphics, mouseX, mouseY, partialTick);
        AdvancedTerminalClient.INSTANCE.drawTooltips(graphics, font, craftX, craftY, craftingCollapsed, mouseX, mouseY);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$click(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        if (AdvancedTerminalClient.INSTANCE.mouseClicked(menu, craftX, craftY, craftingCollapsed, event, doubleClick)) cir.setReturnValue(true);
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$release(MouseButtonEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (AdvancedTerminalClient.INSTANCE.mouseReleased()) cir.setReturnValue(true);
    }

    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$scroll(double mouseX, double mouseY, double scrollX, double scrollY, CallbackInfoReturnable<Boolean> cir) {
        if (AdvancedTerminalClient.INSTANCE.mouseScrolled(craftX, craftY, craftingCollapsed, mouseX, mouseY, scrollY)) cir.setReturnValue(true);
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$key(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (AdvancedTerminalClient.INSTANCE.keyPressed(event)) cir.setReturnValue(true);
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$char(CharacterEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (AdvancedTerminalClient.INSTANCE.charTyped(event)) cir.setReturnValue(true);
    }
}
