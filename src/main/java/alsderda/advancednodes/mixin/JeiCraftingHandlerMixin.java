package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.AdvancedTerminalClient;
import alsderda.advancednodes.client.JeiProcessingFill;
import alsderda.advancednodes.client.NoTransfer;
import alsderda.advancednodes.client.StockPanel;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import damien.nodeworks.integration.jei.InventoryTerminalTransferHandler;
import damien.nodeworks.screen.InventoryTerminalMenu;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = InventoryTerminalTransferHandler.class, remap = false)
public abstract class JeiCraftingHandlerMixin {
    @WrapMethod(
        method = "transferRecipe(Ldamien/nodeworks/screen/InventoryTerminalMenu;Lnet/minecraft/world/item/crafting/RecipeHolder;Lmezz/jei/api/gui/ingredient/IRecipeSlotsView;Lnet/minecraft/world/entity/player/Player;ZZ)Lmezz/jei/api/recipe/transfer/IRecipeTransferError;"
    )
    private @Nullable IRecipeTransferError advancedNodes$fillCrafting(InventoryTerminalMenu menu, RecipeHolder<?> recipe,
            IRecipeSlotsView slots, Player player, boolean max, boolean doTransfer, Operation<IRecipeTransferError> original) {
        if (StockPanel.isStockManager(menu)) return NoTransfer.INSTANCE;
        if (AdvancedTerminalClient.INSTANCE.isAdvanced(menu)) {
            slots = JeiProcessingFill.craftingSlots(menu, slots);
            if (doTransfer) {
                AdvancedTerminalClient.INSTANCE.setProcessing(menu, false);
                JeiProcessingFill.announce(menu, recipe, slots);
            }
        }
        return original.call(menu, recipe, slots, player, max, doTransfer);
    }
}
