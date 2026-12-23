package alsderda.advancednodes.mixin;

import alsderda.advancednodes.node.NodeCardEdit;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import damien.nodeworks.screen.CardSettingsMenu;
import damien.nodeworks.screen.StorageCardMenu;
import damien.nodeworks.screen.TransferCardMenu;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Nodeworks' card menus edit the card in the player's hand. Opened from an Advanced Node,
 * they edit that node's card instead, see {@link NodeCardEdit}.
 */
@Mixin(value = {CardSettingsMenu.class, StorageCardMenu.class, TransferCardMenu.class}, remap = false)
public abstract class CardMenuHandMixin {

    @WrapOperation(
        method = {"<init>", "setCardName", "removed", "stillValid"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getItemInHand(Lnet/minecraft/world/InteractionHand;)Lnet/minecraft/world/item/ItemStack;"),
        require = 4
    )
    private ItemStack advancedNodes$cardInNode(Player player, InteractionHand hand, Operation<ItemStack> original) {
        return NodeCardEdit.held(player, original.call(player, hand));
    }

    @Inject(method = "removed", at = @At("RETURN"))
    private void advancedNodes$closed(Player player, CallbackInfo ci) {
        NodeCardEdit.finished(player);
    }
}
