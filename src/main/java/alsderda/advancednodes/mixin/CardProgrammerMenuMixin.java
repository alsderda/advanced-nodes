package alsderda.advancednodes.mixin;

import alsderda.advancednodes.card.AdvancedTransferCard;
import damien.nodeworks.card.TransferCard;
import damien.nodeworks.screen.CardProgrammerMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Copies the channel of an Advanced Transfer Card as that of a Transfer Card, where all channels
 *  and the white one differ. */
@Mixin(value = CardProgrammerMenu.class, remap = false)
public abstract class CardProgrammerMenuMixin {
    @Shadow public abstract boolean getCopyChannel();
    @Shadow public abstract ItemStack getTemplate();

    @Inject(method = "applyTemplate", at = @At("TAIL"))
    private void advancedNodes$channel(ItemStack stack, CallbackInfo ci) {
        if (!getCopyChannel() || !(getTemplate().getItem() instanceof AdvancedTransferCard)) return;
        TransferCard.Companion.setChannelFilter(stack, TransferCard.Companion.getChannelFilter(getTemplate()));
    }
}
