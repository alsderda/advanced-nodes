package alsderda.advancednodes.mixin;

import alsderda.advancednodes.bridge.RecipeMenuTag;
import alsderda.advancednodes.item.AdvancedProcessingSet;
import damien.nodeworks.screen.ProcessingSetScreenHandler;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(value = ProcessingSetScreenHandler.class, remap = false)
public abstract class ProcessingSetMenuMixin implements RecipeMenuTag {
    @Shadow @Final private ProcessingSetScreenHandler.SaveMode saveMode;
    @Shadow public abstract void markDirty();
    @Unique private String advancedNodes$pendingTag;

    @Override
    public void advancedNodesEditTag(Player player, String tag) {
        if (saveMode instanceof ProcessingSetScreenHandler.SaveMode.Handheld held &&
                AdvancedProcessingSet.isAdvanced(player.getItemInHand(held.getHand()))) {
            advancedNodes$pendingTag = tag;
            markDirty();
        }
    }

    // Both branches receive the exact item being configured, after any stack split.
    @ModifyArg(method = "saveRecipe", index = 0, require = 2, at = @At(value = "INVOKE",
        target = "Ldamien/nodeworks/card/ProcessingSet$Companion;setRecipe(Lnet/minecraft/world/item/ItemStack;Ljava/lang/String;Ljava/util/List;Ljava/util/List;IZZ[I[ILnet/minecraft/core/HolderLookup$Provider;Z)V"))
    private ItemStack advancedNodes$tagCopy(ItemStack stack) {
        if (advancedNodes$pendingTag != null && AdvancedProcessingSet.isAdvanced(stack))
            AdvancedProcessingSet.setRecipeTag(stack, advancedNodes$pendingTag);
        return stack;
    }
}
