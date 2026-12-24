package alsderda.advancednodes.mixin;

import alsderda.advancednodes.node.AddonCard;
import alsderda.advancednodes.node.NodeCardRules;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import damien.nodeworks.block.NodeBlock;
import damien.nodeworks.block.entity.NodeBlockEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Clicking an add-on card onto a Node: an ordinary one says where it does fit. */
@Mixin(value = NodeBlock.Companion.class, remap = false)
public abstract class NodeQuickPlaceMixin {

    @Inject(method = "tryQuickPlaceCard", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$onlyAdvanced(ItemStack stack, Level level, NodeBlock.Companion.PlacementTarget target, Player player,
                                            CallbackInfoReturnable<InteractionResult> cir) {
        if (!(level.getBlockEntity(target.getNodePos()) instanceof NodeBlockEntity node) || NodeCardRules.fits(node, stack)) return;
        if (player instanceof ServerPlayer server) {
            server.sendSystemMessage(Component.translatable("tooltip.advanced_nodes.advanced_node_only"), true);
        }
        cir.setReturnValue(InteractionResult.FAIL);
    }

    /** The puff has the card's colour, white is for kinds Nodeworks doesn't know. */
    @ModifyReturnValue(method = "cardTypeColor", at = @At("RETURN"))
    private int advancedNodes$color(int original, String type) {
        return AddonCard.COLORS.getOrDefault(type, original);
    }
}
