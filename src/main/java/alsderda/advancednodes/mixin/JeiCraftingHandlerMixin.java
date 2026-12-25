package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.AdvancedTerminalClient;
import alsderda.advancednodes.client.JeiProcessingFill;
import alsderda.advancednodes.client.NoTransfer;
import alsderda.advancednodes.client.StockPanel;
import damien.nodeworks.integration.jei.InventoryTerminalTransferHandler;
import damien.nodeworks.screen.InventoryTerminalMenu;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * As {@link JeiCraftOutputHandlerMixin}, for crafting recipes: JEI's [+] fills the Advanced Terminal's Processing tab while that tab
 * is open, and the crafting grid otherwise, where what is missing is shown as ghosts.
 */
@Mixin(value = InventoryTerminalTransferHandler.class, remap = false)
public abstract class JeiCraftingHandlerMixin {
    @Inject(
        method = "transferRecipe(Ldamien/nodeworks/screen/InventoryTerminalMenu;Lnet/minecraft/world/item/crafting/RecipeHolder;Lmezz/jei/api/gui/ingredient/IRecipeSlotsView;Lnet/minecraft/world/entity/player/Player;ZZ)Lmezz/jei/api/recipe/transfer/IRecipeTransferError;",
        at = @At("HEAD"), cancellable = true
    )
    private void advancedNodes$fillProcessing(InventoryTerminalMenu menu, RecipeHolder<?> recipe, IRecipeSlotsView slots, Player player,
                                              boolean max, boolean doTransfer, CallbackInfoReturnable<IRecipeTransferError> cir) {
        if (StockPanel.isStockManager(menu)) {
            // It has no crafting grid to fill.
            cir.setReturnValue(NoTransfer.INSTANCE);
            return;
        }
        if (!AdvancedTerminalClient.INSTANCE.takesRecipes(menu) || !JeiProcessingFill.usable(slots)) {
            if (doTransfer) JeiProcessingFill.announce(menu, recipe, slots);
            return;
        }
        if (doTransfer) JeiProcessingFill.fill(recipe, slots);
        cir.setReturnValue(null);
    }
}
