package alsderda.advancednodes.mixin;

import alsderda.advancednodes.node.AddonCard;
import damien.nodeworks.screen.CardProgrammerMenu;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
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

    @Shadow @Final
    private Inventory playerInventory;

    /** What the last card couldn't take. */
    @Unique @Nullable
    private Component advancedNodes$dropped;

    @Inject(method = "applyTemplate", at = @At("TAIL"))
    private void advancedNodes$copy(ItemStack stack, CallbackInfo ci) {
        advancedNodes$dropped = AddonCard.copySettings(getTemplate(), stack, getCopyChannel());
        advancedNodes$tell(playerInventory.player);
    }

    /** Again once the screen is closed, which on a small window covers the text above the hotbar. */
    @Inject(method = "removed", at = @At("TAIL"))
    private void advancedNodes$closed(Player player, CallbackInfo ci) {
        advancedNodes$tell(player);
    }

    @Unique
    private void advancedNodes$tell(Player player) {
        if (advancedNodes$dropped != null && player instanceof ServerPlayer to) to.sendSystemMessage(advancedNodes$dropped.copy().withStyle(ChatFormatting.RED), true);
    }
}
