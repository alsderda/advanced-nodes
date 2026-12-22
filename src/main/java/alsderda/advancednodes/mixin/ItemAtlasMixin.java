package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.StockPanel;
import net.minecraft.client.gui.render.DynamicAtlasAllocator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.function.BiPredicate;

/**
 * Minecraft keeps the item icons it drew in an atlas, but throws animated and glinting ones
 * away after every frame. Each costs several draw calls to draw again, and a Stock Manager can
 * show a screen full of them. While one is open each is drawn again every few frames only,
 * not all in the same frame.
 */
@Mixin(DynamicAtlasAllocator.class)
public abstract class ItemAtlasMixin {
    @Shadow @Final
    private int width;
    @Unique
    private static final int ADVANCED_NODES$EVERY = 6;
    @Unique
    private int advancedNodes$frame;

    @ModifyArg(
        method = "endFrame",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/DynamicAtlasAllocator;freeSlotIf(Ljava/util/function/BiPredicate;)V")
    )
    private BiPredicate<Object, DynamicAtlasAllocator.Slot> advancedNodes$fewerRedraws(BiPredicate<Object, DynamicAtlasAllocator.Slot> discard) {
        if (!StockPanel.isOpen()) return discard;
        int turn = advancedNodes$frame = (advancedNodes$frame + 1) % ADVANCED_NODES$EVERY;
        return (key, slot) -> (slot.x() + slot.y() * width) % ADVANCED_NODES$EVERY == turn && discard.test(key, slot);
    }
}
