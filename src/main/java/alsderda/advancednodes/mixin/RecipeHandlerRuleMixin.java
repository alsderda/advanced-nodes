package alsderda.advancednodes.mixin;

import alsderda.advancednodes.bridge.LabeledRule;
import alsderda.advancednodes.script.RecipeLabels;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity;
import damien.nodeworks.script.RecipeHandlerRule;
import net.minecraft.core.HolderLookup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** A script's handler for many recipes that asked for labels only takes recipes that have one of them. */
@Mixin(value = RecipeHandlerRule.class, remap = false)
public abstract class RecipeHandlerRuleMixin implements LabeledRule {

    @Unique
    private Object advancedNodes$labels;

    @Override
    public Object getAdvancedNodesLabels() {
        return advancedNodes$labels;
    }

    @Override
    public void setAdvancedNodesLabels(Object labels) {
        advancedNodes$labels = labels;
    }

    @ModifyReturnValue(method = "matches(Ldamien/nodeworks/block/entity/ProcessingStorageBlockEntity$ProcessingApiInfo;Lnet/minecraft/core/HolderLookup$Provider;)Z", at = @At("RETURN"))
    private boolean advancedNodes$label(boolean matches, ProcessingStorageBlockEntity.ProcessingApiInfo recipe, HolderLookup.Provider registries) {
        return matches && RecipeLabels.allows(advancedNodes$labels, recipe.getName());
    }

    /** What the Diagnostic Tool shows. */
    @ModifyReturnValue(method = "getLabel", at = @At("RETURN"))
    private String advancedNodes$describe(String label) {
        return RecipeLabels.describe(label, advancedNodes$labels);
    }
}
