package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.InlineTagHost;
import alsderda.advancednodes.client.InlineTagRow;
import alsderda.advancednodes.network.RecipeTagsPayload;
import damien.nodeworks.compat.GuiCompatKt;
import damien.nodeworks.screen.ProcessingSetScreen;
import damien.nodeworks.screen.ProcessingSetScreenHandler;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep the fork's actual screen and menu so JEI transfers and ghost drops still target them. */
@Mixin(value = ProcessingSetScreen.class, remap = false)
public abstract class ProcessingSetScreenMixin extends AbstractContainerScreen<ProcessingSetScreenHandler> implements InlineTagHost {
    @Unique private InlineTagRow advancedNodes$row;

    protected ProcessingSetScreenMixin(ProcessingSetScreenHandler menu, Inventory inv, Component title) {
        super(menu, inv, title, 180, 218);
    }

    @Override
    public void showRecipeTags(RecipeTagsPayload data) {
        if (advancedNodes$row != null) return;
        advancedNodes$row = new InlineTagRow((ProcessingSetScreen)(Object)this, data);
        ((ContainerHeightAccessor)this).advancedNodesHeight(236);
        // Only the 36 ordinary player slots move. Keep all menu indices intact.
        for (int i = ProcessingSetScreenHandler.PLAYER_SLOT_START; i < menu.slots.size(); i++) {
            Slot slot = menu.slots.get(i);
            Slot moved = new Slot(slot.container, slot.getSlotIndex(), slot.x, slot.y + 18);
            moved.index = i;
            menu.slots.set(i, moved);
        }
        rebuildWidgets();
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void advancedNodes$init(CallbackInfo ci) {
        if (advancedNodes$row != null) addRenderableWidget(advancedNodes$row.initBox());
    }

    @ModifyConstant(method = "extractBackground", constant = {
        @Constant(intValue = 122), @Constant(intValue = 126, ordinal = 1), @Constant(intValue = 136)
    }, require = 3)
    private int advancedNodes$moveInventory(int y) {
        return advancedNodes$row == null ? y : y + 18;
    }

    // Repeat a plain row of the recessed panel just like the original tagged editor.
    @Redirect(method = "extractBackground", at = @At(value = "INVOKE",
        target = "Ldamien/nodeworks/compat/GuiCompatKt;blit(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/resources/Identifier;IIFFIIII)V"))
    private void advancedNodes$panel(GuiGraphicsExtractor g, Identifier texture, int x, int y, float u, float v,
                                     int w, int h, int tw, int th) {
        if (advancedNodes$row == null) {
            GuiCompatKt.blit(g, texture, x, y, u, v, w, h, tw, th);
            return;
        }
        GuiCompatKt.blit(g, texture, x, y, 0, 0, w, 90, tw, th);
        for (int i = 0; i < 18; i++) GuiCompatKt.blit(g, texture, x, y+90+i, 0, 90, w, 1, tw, th);
        GuiCompatKt.blit(g, texture, x, y+108, 0, 90, w, h-90, tw, th);
    }

    @Inject(method = "extractBackground", at = @At("TAIL"))
    private void advancedNodes$draw(GuiGraphicsExtractor g, int x, int y, float tick, CallbackInfo ci) {
        if (advancedNodes$row != null) advancedNodes$row.drawTagRow(g, x, y);
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void advancedNodes$overlay(GuiGraphicsExtractor g, int x, int y, float tick, CallbackInfo ci) {
        if (advancedNodes$row != null) advancedNodes$row.overlay(g, x, y);
    }

    @Override
    protected void extractTooltip(GuiGraphicsExtractor g, int x, int y) {
        if (advancedNodes$row == null || !advancedNodes$row.covers(x, y)) super.extractTooltip(g, x, y);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$click(MouseButtonEvent e, boolean twice, CallbackInfoReturnable<Boolean> ci) {
        if (advancedNodes$row != null && advancedNodes$row.click(e)) ci.setReturnValue(true);
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$release(MouseButtonEvent e, CallbackInfoReturnable<Boolean> ci) {
        if (advancedNodes$row != null && advancedNodes$row.release()) ci.setReturnValue(true);
    }

    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$scroll(double x, double y, double dx, double dy, CallbackInfoReturnable<Boolean> ci) {
        if (advancedNodes$row != null && advancedNodes$row.scroll(x, y, dy)) ci.setReturnValue(true);
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$key(KeyEvent e, CallbackInfoReturnable<Boolean> ci) {
        if (advancedNodes$row != null && advancedNodes$row.key(e)) ci.setReturnValue(true);
    }
}
