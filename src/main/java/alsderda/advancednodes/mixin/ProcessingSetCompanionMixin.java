package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import alsderda.advancednodes.item.OldSets;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import damien.nodeworks.script.RecipeIngredient;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Writing a recipe into a set (the recipe editor's save) keeps the set's tag, and sets older than Metadata: Exact/Any work as before. */
@Mixin(targets = "damien.nodeworks.card.ProcessingSet$Companion", remap = false)
public abstract class ProcessingSetCompanionMixin {

    @Inject(method = "setRecipe", at = @At("HEAD"))
    private void advancedNodes$beforeSetRecipe(ItemStack stack, String name, List<RecipeIngredient> inputs, List<RecipeIngredient> outputs, int timeout, boolean fuzzy, boolean serial, int[] inputPositions, int[] outputPositions, HolderLookup.Provider registries, boolean metadataAny, CallbackInfo ci) {
        AnHooks.beforeSetRecipe(stack);
    }

    @Inject(method = "setRecipe", at = @At("RETURN"))
    private void advancedNodes$afterSetRecipe(ItemStack stack, String name, List<RecipeIngredient> inputs, List<RecipeIngredient> outputs, int timeout, boolean fuzzy, boolean serial, int[] inputPositions, int[] outputPositions, HolderLookup.Provider registries, boolean metadataAny, CallbackInfo ci) {
        AnHooks.afterSetRecipe(stack);
    }

    @ModifyReturnValue(method = "isMetadataAny", at = @At("RETURN"))
    private boolean advancedNodes$oldSets(boolean any, ItemStack stack) {
        return any || OldSets.isAny(stack);
    }
}
