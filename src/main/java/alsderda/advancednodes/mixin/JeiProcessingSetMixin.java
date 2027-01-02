package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.JeiProcessingFill;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import damien.nodeworks.integration.jei.ProcessingSetTransferHandler;
import damien.nodeworks.screen.ProcessingSetScreenHandler;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

/** JEI's [+] prefers what the network can craft in an editor opened from a Recipe Manager. */
@Mixin(value = ProcessingSetTransferHandler.class, remap = false)
public abstract class JeiProcessingSetMixin {
    @WrapMethod(
        method = "transferRecipe(Ldamien/nodeworks/screen/ProcessingSetScreenHandler;Ljava/lang/Object;Lmezz/jei/api/gui/ingredient/IRecipeSlotsView;Lnet/minecraft/world/entity/player/Player;ZZ)Lmezz/jei/api/recipe/transfer/IRecipeTransferError;"
    )
    private @Nullable IRecipeTransferError advancedNodes$preferCraftable(ProcessingSetScreenHandler menu, Object recipe,
            IRecipeSlotsView slots, Player player, boolean max, boolean doTransfer, Operation<IRecipeTransferError> original) {
        return original.call(menu, recipe, doTransfer ? JeiProcessingFill.editorSlots(menu, slots) : slots, player, max, doTransfer);
    }
}
