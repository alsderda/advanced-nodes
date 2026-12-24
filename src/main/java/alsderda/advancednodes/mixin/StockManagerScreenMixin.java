package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.StockPanel;
import alsderda.advancednodes.client.StockTerminalHost;
import damien.nodeworks.compat.AcsCompat;
import damien.nodeworks.screen.InventoryRepo;
import damien.nodeworks.screen.InventoryTerminalMenu;
import damien.nodeworks.screen.InventoryTerminalScreen;
import damien.nodeworks.screen.widget.ChannelPickerWidget;
import damien.nodeworks.screen.widget.VirtualSlotGrid;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Turns Nodeworks' Inventory Terminal screen into the Stock Manager when it was opened from
 * one, see {@link StockPanel}. The window, layouts, search, sorting, grid and scrollbar stay
 * the terminal's. The grid also gets the room of the crafting grid and the player's inventory,
 * which are moved off the screen, and the groups go to the right of it. Every other terminal
 * has no panel and gets nothing.
 */
@Mixin(value = InventoryTerminalScreen.class, remap = false)
public abstract class StockManagerScreenMixin extends AbstractContainerScreen<InventoryTerminalMenu> implements StockTerminalHost {

    @Shadow private InventoryTerminalScreen.Layout layout;
    @Shadow private int gridX;
    @Shadow private int gridY;
    @Shadow private int searchW;
    @Shadow private int craftX;
    @Shadow private int scrollOffset;
    @Shadow private int channelBtnX;
    @Shadow private int channelBtnY;
    @Shadow private boolean craftingCollapsed;
    @Shadow private EditBox searchBox;
    @Shadow private VirtualSlotGrid playerMainGrid;
    @Shadow private VirtualSlotGrid playerHotbarGrid;
    @Shadow @Nullable private ChannelPickerWidget channelPicker;
    @Shadow @Nullable private String craftDialogueItemId;
    @Shadow @Final private InventoryRepo repo;

    @Unique private static final int ADVANCED_NODES$AWAY = -9999;
    /** Two of the terminal's side buttons are gone, the ones below them move up by this. */
    @Unique private static final int ADVANCED_NODES$MOVED_UP = 2 * 22;
    /** Height of the window above and below the grid. */
    @Unique private static final int ADVANCED_NODES$AROUND_GRID = 53;
    /** Width of the window left and right of the grid, without the panel, and of the buttons outside it. */
    @Unique private static final int ADVANCED_NODES$BESIDE_GRID = 26 + 2 * 24;
    @Unique @Nullable private StockPanel advancedNodes$panel;

    private StockManagerScreenMixin(InventoryTerminalMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 176, 166);
    }

    @Override
    public @Nullable StockPanel advancedNodesStockPanel() {
        return advancedNodes$panel;
    }

    @Override
    public void advancedNodesAdd(AbstractWidget widget) {
        addRenderableWidget(widget);
    }

    @Override
    public void advancedNodesRemove(AbstractWidget widget) {
        removeWidget(widget);
    }

    /** The panel, unless something of the terminal's takes clicks and keys first. */
    @Unique @Nullable
    private StockPanel advancedNodes$forInput() {
        return advancedNodes$panel != null && advancedNodes$panel.getPickingChannel() ? null : advancedNodes$active();
    }

    /** The panel, unless the terminal's craft dialogue is open over it. */
    @Unique @Nullable
    private StockPanel advancedNodes$active() {
        return craftDialogueItemId == null ? advancedNodes$panel : null;
    }

    @Inject(method = "init", at = @At("HEAD"))
    private void advancedNodes$beforeInit(CallbackInfo ci) {
        if (advancedNodes$panel == null && StockPanel.isStockManager(menu)) {
            advancedNodes$panel = new StockPanel((InventoryTerminalScreen) (Object) this, this, repo);
        }
        // The groups need the room, whatever the terminals' own setting is.
        if (advancedNodes$panel != null) craftingCollapsed = false;
    }

    /** As many of the layout's columns as leave the buttons on both sides on the screen. */
    @Redirect(
        method = {"getMAX_PINNED", "computeLayout", "init", "extractBackground", "extractRenderState", "mouseClicked", "mouseDragged", "handleDropAtCursor"},
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/screen/InventoryTerminalScreen$Layout;getCols()I"),
        require = 38
    )
    private int advancedNodes$cols(InventoryTerminalScreen.Layout layout) {
        int cols = layout.getCols();
        if (advancedNodes$panel == null) return cols;
        return Math.clamp((width - ADVANCED_NODES$BESIDE_GRID - StockPanel.WIDTH) / 18, Math.min(cols, 9), cols);
    }

    /** As many more rows as fit on the screen. */
    @Redirect(
        method = {"computeLayout", "init", "extractBackground", "extractRenderState", "mouseClicked", "mouseDragged"},
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/screen/InventoryTerminalScreen$Layout;getRows()I"),
        require = 9
    )
    private int advancedNodes$rows(InventoryTerminalScreen.Layout layout) {
        int rows = layout.getRows();
        if (advancedNodes$panel == null) return rows;
        int fit = (height - ADVANCED_NODES$AROUND_GRID) / 18 - rows;
        return rows + Math.clamp(fit, 0, StockPanel.MORE_ROWS);
    }

    @Inject(method = "computeLayout", at = @At("TAIL"))
    private void advancedNodes$size(CallbackInfo ci) {
        if (advancedNodes$panel == null) return;
        AcsCompat.INSTANCE.setImageSize(this, imageWidth + StockPanel.WIDTH, ADVANCED_NODES$AROUND_GRID + advancedNodes$rows(layout) * 18);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void advancedNodes$init(CallbackInfo ci) {
        StockPanel panel = advancedNodes$panel;
        if (panel == null) return;
        if (channelPicker != null) removeWidget(channelPicker);
        channelBtnY -= ADVANCED_NODES$MOVED_UP;
        // The swatch sits in the middle of a side button, which is 20 wide.
        channelPicker = panel.channelPicker(channelBtnX + (20 - ChannelPickerWidget.SWATCH) / 2, channelBtnY + (20 - ChannelPickerWidget.SWATCH) / 2);
        addRenderableWidget(channelPicker);
        panel.arrangeButtons(leftPos - 24, topPos + 24, craftX - 18);
        // The box comes back empty from a change of layout or sorting, the search doesn't end with it.
        if (searchBox.getValue().isEmpty()) searchBox.setValue(panel.getKeptSearch());
        searchW -= 18;
        searchBox.setWidth(searchW);
        panel.place(gridX, gridY, advancedNodes$cols(layout), advancedNodes$rows(layout));
        craftX = ADVANCED_NODES$AWAY;
        playerMainGrid.moveTo(ADVANCED_NODES$AWAY, ADVANCED_NODES$AWAY);
        playerHotbarGrid.moveTo(ADVANCED_NODES$AWAY, ADVANCED_NODES$AWAY);
    }

    /** The network's saved channel belongs to terminals. A Stock Manager has its own. */
    @Inject(method = "onNetworkSynced", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$ownChannel(CallbackInfo ci) {
        if (StockPanel.isStockManager(menu)) ci.cancel();
    }

    @ModifyVariable(method = "sideButtonTooltip", at = @At("HEAD"), argsOnly = true, ordinal = 1)
    private int advancedNodes$movedButtons(int mouseY) {
        return advancedNodes$panel != null && mouseY >= topPos + 24 + ADVANCED_NODES$MOVED_UP ? mouseY + ADVANCED_NODES$MOVED_UP : mouseY;
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (advancedNodes$panel != null) advancedNodes$panel.tick();
    }

    @Inject(method = "extractBackground", at = @At("TAIL"))
    private void advancedNodes$background(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        if (advancedNodes$panel != null) advancedNodes$panel.draw(graphics, mouseX, mouseY, advancedNodes$active() != null);
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void advancedNodes$over(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        StockPanel panel = advancedNodes$active();
        if (panel != null) panel.drawOver(graphics, mouseX, mouseY);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$click(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        StockPanel panel = advancedNodes$forInput();
        if (panel != null && panel.clicked(event, doubleClick, scrollOffset)) cir.setReturnValue(true);
    }

    @Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$drag(MouseButtonEvent event, double dragX, double dragY, CallbackInfoReturnable<Boolean> cir) {
        StockPanel panel = advancedNodes$active();
        if (panel != null && panel.dragged(event)) cir.setReturnValue(true);
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$release(MouseButtonEvent event, CallbackInfoReturnable<Boolean> cir) {
        StockPanel panel = advancedNodes$active();
        if (panel != null && panel.released(event)) cir.setReturnValue(true);
    }

    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$scroll(double mouseX, double mouseY, double scrollX, double scrollY, CallbackInfoReturnable<Boolean> cir) {
        StockPanel panel = advancedNodes$active();
        if (panel != null && panel.scrolled(mouseX, mouseY, scrollX, scrollY)) cir.setReturnValue(true);
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$key(KeyEvent event, CallbackInfoReturnable<Boolean> cir) {
        StockPanel panel = advancedNodes$forInput();
        if (panel != null && !searchBox.isFocused() && panel.keyPressed(event)) cir.setReturnValue(true);
    }
}
