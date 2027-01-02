package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.JeiProcessingFill;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import damien.nodeworks.integration.jei.InstructionSetTransferHandler;
import damien.nodeworks.screen.InstructionSetScreenHandler;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

/** JEI's [+] prefers what the network can craft in an editor opened from a Recipe Manager. */
@Mixin(value = InstructionSetTransferHandler.class, remap = false)
public abstract class JeiInstructionSetMixin {
    @WrapMethod(
        method = "transferRecipe(Ldamien/nodeworks/screen/InstructionSetScreenHandler;Lnet/minecraft/world/item/crafting/RecipeHolder;Lmezz/jei/api/gui/ingredient/IRecipeSlotsView;Lnet/minecraft/world/entity/player/Player;ZZ)Lmezz/jei/api/recipe/transfer/IRecipeTransferError;"
    )
    private @Nullable IRecipeTransferError advancedNodes$preferCraftable(InstructionSetScreenHandler menu, RecipeHolder<?> recipe,
            IRecipeSlotsView slots, Player player, boolean max, boolean doTransfer, Operation<IRecipeTransferError> original) {
        return original.call(menu, recipe, doTransfer ? JeiProcessingFill.editorSlots(menu, slots) : slots, player, max, doTransfer);
    }
}
