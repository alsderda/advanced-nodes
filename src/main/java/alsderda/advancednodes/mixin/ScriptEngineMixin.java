package alsderda.advancednodes.mixin;

import alsderda.advancednodes.script.RecipeLabels;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import damien.nodeworks.network.NetworkSnapshot;
import damien.nodeworks.script.RecipeHandlerRule;
import damien.nodeworks.script.ScriptEngine;
import damien.nodeworks.shadow.luaj.vm2.LuaTable;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** Adds {@code :label} to what {@code network:recipes} returns, and knows the labels of the script's own network. */
@Mixin(value = ScriptEngine.class, remap = false)
public abstract class ScriptEngineMixin implements RecipeLabels.Holder {

    @Shadow @Final private ServerLevel level;
    @Shadow @Final private List<RecipeHandlerRule> recipeRules;

    /** The network as it is now. The engine's own copy is only renewed while a preset runs. */
    @Shadow
    private NetworkSnapshot currentNetworkSnapshot() {
        throw new AssertionError();
    }

    @Unique
    private RecipeLabels advancedNodes$labels;

    @Override
    public RecipeLabels getAdvancedNodesLabels() {
        if (advancedNodes$labels == null) advancedNodes$labels = new RecipeLabels(level, this::currentNetworkSnapshot);
        return advancedNodes$labels;
    }

    @ModifyReturnValue(method = "recipeMatcherTable", at = @At("RETURN"))
    private LuaTable advancedNodes$label(LuaTable matcher) {
        getAdvancedNodesLabels().addTo(matcher, recipeRules);
        return matcher;
    }
}
