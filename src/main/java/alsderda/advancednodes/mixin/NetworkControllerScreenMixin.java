package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.CpuOrderRow;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import damien.nodeworks.screen.NetworkControllerMenu;
import damien.nodeworks.screen.NetworkControllerScreen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Adds the CPU order as one more row below the Network Controller's own settings, see {@link CpuOrderRow}. */
@Mixin(value = NetworkControllerScreen.class, remap = false)
public abstract class NetworkControllerScreenMixin extends AbstractContainerScreen<NetworkControllerMenu> {

    @Shadow @Final private List<?> properties;
    @Shadow private int scrollOffset;
    @Shadow private int listTop;
    @Shadow private int listBottom;
    @Shadow private int listLeft;
    @Shadow private int listRight;
    @Unique private CpuOrderRow advancedNodes$row;

    private NetworkControllerScreenMixin(NetworkControllerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, 260, 180);
    }

    /** The list scrolls as far as its rows go. */
    @ModifyExpressionValue(
        method = {"init", "renderScrollbar", "mouseDragged"},
        at = @At(value = "INVOKE", target = "Ljava/util/List;size()I"),
        require = 3
    )
    private int advancedNodes$oneMore(int rows) {
        return rows + 1;
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void advancedNodes$add(CallbackInfo ci) {
        advancedNodes$row = new CpuOrderRow(menu);
        addRenderableWidget(advancedNodes$row.getButton());
    }

    /** Where the list is still cut off at its edges. */
    @Inject(
        method = "extractBackground",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;disableScissor()V")
    )
    private void advancedNodes$draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        advancedNodes$row.draw(graphics, font, properties.size(), listLeft, listRight, listTop, listBottom, scrollOffset);
    }
}
