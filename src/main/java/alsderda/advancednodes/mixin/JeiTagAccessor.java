package alsderda.advancednodes.mixin;

import damien.nodeworks.integration.jei.ProcessingSetTransferHandler;
import damien.nodeworks.resource.Resource;
import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The tag behind an input JEI shows several items or fluids for. */
@Mixin(value = ProcessingSetTransferHandler.class, remap = false)
public interface JeiTagAccessor {
    @Invoker("detectTag")
    @Nullable String advancedNodesTag(IRecipeSlotView slot, ItemStack shown);

    @Invoker("detectTag")
    @Nullable String advancedNodesTag(IRecipeSlotView slot, Resource shown);
}
