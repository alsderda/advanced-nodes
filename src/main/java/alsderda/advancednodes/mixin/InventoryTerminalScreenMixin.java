package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.AdvancedTerminalClient;
import alsderda.advancednodes.client.AdvancedTerminalScreenHost;
import damien.nodeworks.screen.InventoryTerminalMenu;
import damien.nodeworks.screen.InventoryTerminalScreen;
import damien.nodeworks.screen.widget.ChannelPickerWidget;
import damien.nodeworks.screen.widget.SlicedButton;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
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
    private EditBox searchBox;
    @Shadow
    private void unfocusSearchBox() { throw new AssertionError(); }
    @Unique
    private boolean advancedNodes$focusGrid;
    @Shadow
    private int craftX;
    @Shadow
    private int craftY;
    @Shadow
    private boolean craftingCollapsed;
    @Shadow
    @Nullable
    private String craftDialogueItemId;
    /** The last of Nodeworks' buttons left of the window. */
    @Shadow
    private int channelBtnX;
    @Shadow
    private int channelBtnY;
    @Shadow
    @Nullable
    private ChannelPickerWidget channelPicker;
    /** Where the mouse really is this frame. */
    @Unique
    private int advancedNodes$mouseX;

    private InventoryTerminalScreenMixin(InventoryTerminalMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 176, 166);
    }

    /** Whether the mouse and keyboard aren't for the Processing tab: it isn't there, or the craft
     *  dialogue is open over it. */
    @Unique
    private boolean advancedNodes$blocked() {
        return craftingCollapsed || craftDialogueItemId != null;
    }

    @Override
    public AdvancedTerminalClient.@Nullable HoveredGhost advancedNodesHoveredGhost(int mx, int my) {
        return advancedNodes$blocked() || searchBox.isFocused() ? null : AdvancedTerminalClient.INSTANCE.hoveredGhost(menu, craftX, craftY, mx, my);
    }

    @Override
    public void advancedNodesFocusGrid() {
        advancedNodes$focusGrid = true;
        unfocusSearchBox();
    }

    @Override
    public void advancedNodesRebuild() {
        rebuildWidgets();
    }

    @Override
    public List<AdvancedTerminalClient.DropSlot> advancedNodesDropSlots() {
        return AdvancedTerminalClient.INSTANCE.dropSlots(craftX, craftY, advancedNodes$blocked());
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void advancedNodes$init(CallbackInfo ci) {
        List<AbstractWidget> widgets = AdvancedTerminalClient.INSTANCE.widgets(menu, font, craftX, craftY, craftingCollapsed);
        // Returning from JEI's recipes or uses rebuilds this same screen and auto-focuses search again.
        if (advancedNodes$focusGrid) unfocusSearchBox();
        for (GuiEventListener child : List.copyOf(children())) {
            if (child instanceof SlicedButton button && AdvancedTerminalClient.INSTANCE.replaces(craftX, craftY, button.getX(), button.getY())) removeWidget(button);
        }
        for (AbstractWidget widget : widgets) {
            addRenderableWidget(widget);
        }
        AbstractWidget reports = AdvancedTerminalClient.INSTANCE.reportButton(menu, channelBtnX, channelBtnY);
        if (reports != null) addRenderableWidget(reports);
    }

    @Inject(method = "extractBackground", at = @At("TAIL"))
    private void advancedNodes$background(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        AdvancedTerminalClient.INSTANCE.drawBackground(menu, graphics, font, craftX, craftY, craftingCollapsed);
    }

    /** Nodeworks doesn't see the mouse over the tag field or the Processing tab's slots, so
     *  nothing underneath is hovered. */
    @ModifyVariable(method = "extractRenderState", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private int advancedNodes$hover(int mouseX, GuiGraphicsExtractor graphics, int originalX, int mouseY, float partialTick) {
        advancedNodes$mouseX = mouseX;
        boolean covered = craftDialogueItemId == null && AdvancedTerminalClient.INSTANCE.overTagField(mouseX, mouseY)
            || AdvancedTerminalClient.INSTANCE.coversGrid(craftX, craftY, advancedNodes$blocked(), mouseX, mouseY)
            || AdvancedTerminalClient.INSTANCE.overClear(craftX, craftY, advancedNodes$blocked(), mouseX, mouseY);
        return covered ? -1000 : mouseX;
    }

    /** JEI draws an item dragged from it in there, at the mouse. The slots under the tab are Nodeworks' own to light up. */
    @ModifyArg(
        method = "extractRenderState", index = 1,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/inventory/AbstractContainerScreen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V")
    )
    private int advancedNodes$realMouse(int seenX) {
        return advancedNodes$mouseX;
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void advancedNodes$tooltips(GuiGraphicsExtractor graphics, int seenX, int mouseY, float partialTick, CallbackInfo ci) {
        int mouseX = advancedNodes$mouseX;
        AdvancedTerminalClient.INSTANCE.drawHover(graphics, craftX, craftY, advancedNodes$blocked(), mouseX, mouseY);
        if (craftDialogueItemId == null) AdvancedTerminalClient.INSTANCE.drawTagField(graphics, mouseX, mouseY, partialTick);
        AdvancedTerminalClient.INSTANCE.drawTooltips(menu, graphics, font, craftX, craftY, advancedNodes$blocked(), mouseX, mouseY);
        // The list of channels opens over the button.
        boolean picking = channelPicker != null && channelPicker.getExpanded();
        if (craftDialogueItemId == null && !picking) AdvancedTerminalClient.INSTANCE.drawReportTooltip(graphics, font, mouseX, mouseY);
        // The held item went wherever Nodeworks thought the mouse was.
        if (seenX != mouseX) AdvancedTerminalClient.INSTANCE.drawCarried(graphics, font, menu.getCarried(), mouseX, mouseY);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$click(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        // Nodeworks passes clicks in the dialogue on to whatever button is under it.
        AdvancedTerminalClient.INSTANCE.buttonsActive(craftDialogueItemId == null);
        if (AdvancedTerminalClient.INSTANCE.mouseClicked(menu, craftX, craftY, advancedNodes$blocked(), event, doubleClick)) {
            advancedNodesFocusGrid();
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseClicked", at = @At("RETURN"))
    private void advancedNodes$clicked(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        AdvancedTerminalClient.INSTANCE.buttonsActive(true);
    }

    @Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$drag(MouseButtonEvent event, double dragX, double dragY, CallbackInfoReturnable<Boolean> cir) {
        if (AdvancedTerminalClient.INSTANCE.mouseDragged(craftY, event)) cir.setReturnValue(true);
    }

    /** Drags and the drop key look for the real crafting grid on their own. */
    @Inject(method = "getCraftSlotAt", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$noGrid(int mouseX, int mouseY, CallbackInfoReturnable<Integer> cir) {
        if (AdvancedTerminalClient.INSTANCE.hidesGrid()) cir.setReturnValue(-1);
    }

    @Inject(method = "isCraftOutputAt", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$noOutput(int mouseX, int mouseY, CallbackInfoReturnable<Boolean> cir) {
        if (AdvancedTerminalClient.INSTANCE.hidesGrid()) cir.setReturnValue(false);
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$release(MouseButtonEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (AdvancedTerminalClient.INSTANCE.mouseReleased()) cir.setReturnValue(true);
    }

    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$scroll(double mouseX, double mouseY, double scrollX, double scrollY, CallbackInfoReturnable<Boolean> cir) {
        // macOS turns the wheel sideways while Shift is held.
        double scroll = scrollY != 0 ? scrollY : -scrollX;
        if (AdvancedTerminalClient.INSTANCE.mouseScrolled(craftX, craftY, advancedNodes$blocked(), mouseX, mouseY, scroll)) cir.setReturnValue(true);
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$key(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (craftDialogueItemId == null && AdvancedTerminalClient.INSTANCE.keyPressed(event)) cir.setReturnValue(true);
    }

    @Inject(method = "charTyped", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$char(CharacterEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (craftDialogueItemId == null && AdvancedTerminalClient.INSTANCE.charTyped(event)) cir.setReturnValue(true);
    }
}
