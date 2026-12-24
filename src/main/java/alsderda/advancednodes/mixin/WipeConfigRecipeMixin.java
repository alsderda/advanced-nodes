package alsderda.advancednodes.mixin;

import alsderda.advancednodes.node.AddonCard;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import damien.nodeworks.recipe.WipeConfigRecipe;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Nodeworks' recipe that clears a card in a crafting grid looks for settings where its own cards keep them. */
@Mixin(value = WipeConfigRecipe.class, remap = false)
public abstract class WipeConfigRecipeMixin {

    @WrapOperation(
        method = "matches(Lnet/minecraft/world/item/crafting/CraftingInput;Lnet/minecraft/world/level/Level;)Z",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;get(Lnet/minecraft/core/component/DataComponentType;)Ljava/lang/Object;"),
        require = 2
    )
    private Object advancedNodes$settings(ItemStack stack, DataComponentType<?> type, Operation<Object> original) {
        Object data = original.call(stack, type);
        return data == null && AddonCard.isConfigured(stack) ? Boolean.TRUE : data;
    }
}
