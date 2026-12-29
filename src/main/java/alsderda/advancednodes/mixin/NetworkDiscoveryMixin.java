package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import damien.nodeworks.network.Connectable;
import damien.nodeworks.network.NetworkDiscovery;
import damien.nodeworks.network.NetworkSnapshot;
import damien.nodeworks.network.NodeSnapshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** In front of a Crafting Card's handler there is one machine, not a network to walk. And a Micro Star Storage
 *  is storage of the network without a card. */
@Mixin(value = NetworkDiscovery.class, remap = false)
public abstract class NetworkDiscoveryMixin {

    @Inject(method = "discoverNetwork", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$cardNetwork(ServerLevel level, BlockPos start, CallbackInfoReturnable<NetworkSnapshot> cir) {
        NetworkSnapshot card = AnHooks.cardNetwork(start);
        if (card != null) cir.setReturnValue(card);
    }

    @ModifyExpressionValue(
        method = "doDiscoverNetwork",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/network/NodeConnectionHelper;getConnectable(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Ldamien/nodeworks/network/Connectable;")
    )
    private Connectable advancedNodes$found(Connectable found, @Local(ordinal = 0) List<NodeSnapshot> nodes) {
        AnHooks.foundStar(found, nodes);
        return found;
    }

    @Inject(method = "doDiscoverNetwork", at = @At(value = "INVOKE", target = "Ldamien/nodeworks/network/NetworkDiscovery;assignAutoAliases(Ljava/util/List;Ljava/util/List;Ljava/util/List;Ljava/util/List;)V"))
    private void advancedNodes$walked(CallbackInfoReturnable<NetworkSnapshot> cir, @Local(ordinal = 0) List<NodeSnapshot> nodes) {
        AnHooks.foundAll(nodes);
    }
}
