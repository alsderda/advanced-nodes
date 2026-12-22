package alsderda.advancednodes.mixin;

import alsderda.advancednodes.craft.TreeBudget;
import com.llamalad7.mixinextras.sugar.Local;
import damien.nodeworks.script.CraftTreeBuilder;
import net.minecraft.core.component.DataComponentPatch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Ends a craft tree that grows without end, see {@link TreeBudget}. */
@Mixin(value = CraftTreeBuilder.class, remap = false)
public abstract class CraftTreeBuilderMixin {

    @Inject(method = "buildCraftTree", at = @At("HEAD"))
    private void advancedNodes$start(CallbackInfoReturnable<CraftTreeBuilder.CraftTreeNode> cir) {
        TreeBudget.start();
    }

    @Inject(method = "buildInternal", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$count(CallbackInfoReturnable<CraftTreeBuilder.CraftTreeNode> cir,
                                     @Local(argsOnly = true) String itemId, @Local(argsOnly = true, ordinal = 0) int count,
                                     @Local(argsOnly = true) DataComponentPatch components) {
        CraftTreeBuilder.CraftTreeNode end = TreeBudget.next(itemId, count, components);
        if (end != null) cir.setReturnValue(end);
    }
}
