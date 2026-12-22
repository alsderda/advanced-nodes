package alsderda.advancednodes.mixin;

import alsderda.advancednodes.node.NodeCardRules;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The card slots of the node screen: add-on cards go only in an Advanced Node's, and one
 *  card at a time, as Advanced Nodes' cards stack. */
@Mixin(targets = "damien.nodeworks.screen.NodeSideScreenHandler$CardOnlySlot", remap = false)
public abstract class NodeCardSlotMixin extends Slot {

    private NodeCardSlotMixin(Container container, int slot, int x, int y) {
        super(container, slot, x, y);
    }

    @ModifyReturnValue(method = "mayPlace", at = @At("RETURN"))
    private boolean advancedNodes$fits(boolean original, ItemStack stack) {
        return original && NodeCardRules.fitsSlot(container, stack);
    }

    @Override
    public int getMaxStackSize() {
        return 1;
    }
}
