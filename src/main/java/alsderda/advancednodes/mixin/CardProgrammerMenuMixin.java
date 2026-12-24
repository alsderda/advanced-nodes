package alsderda.advancednodes.mixin;

import alsderda.advancednodes.node.AddonCard;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import damien.nodeworks.screen.CardProgrammerMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The Card Programmer copies the settings of add-on cards too. */
@Mixin(value = CardProgrammerMenu.class, remap = false)
public abstract class CardProgrammerMenuMixin {

    @Shadow
    public abstract ItemStack getTemplate();

    @Shadow
    public abstract boolean getCopyChannel();

    @ModifyReturnValue(method = "isValidInput", at = @At("RETURN"))
    private boolean advancedNodes$sameKind(boolean original, ItemStack stack) {
        return original && AddonCard.sameKind(getTemplate(), stack);
    }

    @Inject(method = "applyTemplate", at = @At("TAIL"))
    private void advancedNodes$copy(ItemStack stack, CallbackInfo ci) {
        AddonCard.copySettings(getTemplate(), stack, getCopyChannel());
    }
}
