package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.AdvancedTerminalClient;
import alsderda.advancednodes.client.JeiProcessingFill;
import damien.nodeworks.integration.jei.InventoryTerminalCraftOutputHandler;
import damien.nodeworks.screen.InventoryTerminalMenu;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * JEI's [+] on a machine recipe fills the Advanced Terminal's Processing tab from either tab. Everywhere else it still asks the network to craft the output.
 */
@Mixin(value = InventoryTerminalCraftOutputHandler.class, remap = false)
public abstract class JeiCraftOutputHandlerMixin {
    @Inject(
        method = "transferRecipe(Ldamien/nodeworks/screen/InventoryTerminalMenu;Ljava/lang/Object;Lmezz/jei/api/gui/ingredient/IRecipeSlotsView;Lnet/minecraft/world/entity/player/Player;ZZ)Lmezz/jei/api/recipe/transfer/IRecipeTransferError;",
        at = @At("HEAD"), cancellable = true
    )
    private void advancedNodes$fillProcessing(InventoryTerminalMenu menu, Object recipe, IRecipeSlotsView slots, Player player,
                                              boolean max, boolean doTransfer, CallbackInfoReturnable<IRecipeTransferError> cir) {
        if (!AdvancedTerminalClient.INSTANCE.isAdvanced(menu) || !JeiProcessingFill.usable(slots)) return;
        if (doTransfer) {
            AdvancedTerminalClient.INSTANCE.setProcessing(menu, true);
            JeiProcessingFill.fill(menu, recipe, slots);
        }
        cir.setReturnValue(null);
    }
}
