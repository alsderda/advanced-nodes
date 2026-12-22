package alsderda.advancednodes.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import damien.nodeworks.block.entity.NodeBlockEntity;
import damien.nodeworks.screen.NodeSideScreenHandler;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Shift-clicking a stack of cards puts one in the node. Minecraft repeats the move until it
 *  returns nothing, which would put a card in every free slot. */
@Mixin(value = NodeSideScreenHandler.class, remap = false)
public abstract class NodeSideScreenHandlerMixin {

    @ModifyReturnValue(method = "quickMoveStack", at = @At("RETURN"))
    private ItemStack advancedNodes$once(ItemStack moved, Player player, int slot) {
        return slot < NodeBlockEntity.TOTAL_SLOTS ? moved : ItemStack.EMPTY;
    }
}
