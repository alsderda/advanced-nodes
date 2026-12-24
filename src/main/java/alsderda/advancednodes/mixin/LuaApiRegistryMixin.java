package alsderda.advancednodes.mixin;

import alsderda.advancednodes.script.RecipeLabels;
import damien.nodeworks.script.api.ApiSurface;
import damien.nodeworks.script.api.LuaApiRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** The script editor suggests and explains what Advanced Nodes adds to scripts. */
@Mixin(value = LuaApiRegistry.class, remap = false)
public abstract class LuaApiRegistryMixin {

    @ModifyVariable(method = "register", at = @At("HEAD"), argsOnly = true)
    private ApiSurface advancedNodes$document(ApiSurface surface) {
        return RecipeLabels.document(surface);
    }
}
