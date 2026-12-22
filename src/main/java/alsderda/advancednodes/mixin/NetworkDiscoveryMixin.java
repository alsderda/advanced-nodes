package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import damien.nodeworks.network.NetworkDiscovery;
import damien.nodeworks.network.NetworkSnapshot;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** In front of a Crafting Card's handler there is one machine, not a network to walk. */
@Mixin(value = NetworkDiscovery.class, remap = false)
public abstract class NetworkDiscoveryMixin {

    @Inject(method = "discoverNetwork", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$cardNetwork(ServerLevel level, BlockPos start, long maxAge, CallbackInfoReturnable<NetworkSnapshot> cir) {
        NetworkSnapshot card = AnHooks.cardNetwork(start);
        if (card != null) cir.setReturnValue(card);
    }
}
