package alsderda.advancednodes.mixin;

import damien.nodeworks.network.NetworkDiscovery;
import damien.nodeworks.network.NetworkSnapshot;
import damien.nodeworks.screen.InventoryTerminalMenu;
import damien.nodeworks.screen.InventoryTerminalNetworkSource;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** An open terminal keeps the picture of the network it opened with, so it couldn't order a
 *  recipe saved since. Every order looks at the network as it is now. */
@Mixin(value = InventoryTerminalMenu.class, remap = false)
public abstract class InventoryTerminalMenuMixin {
    @Shadow private ServerLevel serverLevel;
    @Shadow private InventoryTerminalNetworkSource source;
    @Shadow private NetworkSnapshot snapshot;

    @Inject(method = "handleCraftRequest", at = @At("HEAD"))
    private void advancedNodes$currentNetwork(CallbackInfo ci) {
        if (serverLevel == null || source == null || snapshot == null) return;
        snapshot = NetworkDiscovery.INSTANCE.discoverNetwork(serverLevel, source.getEntryPoint(), 0L);
    }
}
