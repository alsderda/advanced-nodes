package alsderda.advancednodes.mixin;

import alsderda.advancednodes.node.NodeCardRules;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import damien.nodeworks.block.entity.NodeBlockEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Hoppers and other automation put add-on cards only in Advanced Nodes. */
@Mixin(value = NodeBlockEntity.class, remap = false)
public abstract class NodeCardRulesMixin {

    @ModifyReturnValue(method = {"canPlaceItem", "canPlaceItemThroughFace"}, at = @At("RETURN"), require = 5)
    private boolean advancedNodes$fits(boolean original, int slot, ItemStack stack) {
        return original && NodeCardRules.fits((NodeBlockEntity) (Object) this, stack);
    }
}
