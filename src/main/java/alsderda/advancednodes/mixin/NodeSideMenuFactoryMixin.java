package alsderda.advancednodes.mixin;

import alsderda.advancednodes.node.AdvancedNodeBlockEntity;
import alsderda.advancednodes.node.NodeCardRules;
import damien.nodeworks.screen.NodeSideOpenData;
import damien.nodeworks.screen.NodeSideScreenHandler;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The client's node screen works on a stand-in inventory, note when it is an Advanced Node's. */
@Mixin(value = NodeSideScreenHandler.Companion.class, remap = false)
public abstract class NodeSideMenuFactoryMixin {

    @Inject(method = "clientFactory", at = @At("RETURN"))
    private void advancedNodes$mark(int syncId, Inventory inventory, NodeSideOpenData data, CallbackInfoReturnable<NodeSideScreenHandler> cir) {
        if (inventory.player.level().getBlockEntity(data.getNodePos()) instanceof AdvancedNodeBlockEntity) {
            NodeCardRules.markClientScreen(cir.getReturnValue().slots.get(0).container);
        }
    }
}
