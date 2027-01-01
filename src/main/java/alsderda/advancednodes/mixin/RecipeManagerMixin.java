package alsderda.advancednodes.mixin;

import alsderda.advancednodes.craft.BufferRecipes;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** {@link BufferRecipes} on what the data packs have, every time. Finalizing runs again once the config is there. */
@Mixin(value = RecipeManager.class, remap = false)
public abstract class RecipeManagerMixin {

    @Shadow
    private RecipeMap recipes;

    @Unique
    private RecipeMap advancedNodes$loaded;
    @Unique
    private RecipeMap advancedNodes$adapted;

    @Inject(method = "finalizeRecipeLoading", at = @At("HEAD"))
    private void advancedNodes$bufferRecipes(FeatureFlagSet enabledFlags, CallbackInfo ci) {
        if (recipes != advancedNodes$adapted) advancedNodes$loaded = recipes;
        recipes = advancedNodes$adapted = BufferRecipes.adapt(advancedNodes$loaded);
    }
}
