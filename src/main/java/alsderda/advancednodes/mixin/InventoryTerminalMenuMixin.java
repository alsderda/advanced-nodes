package alsderda.advancednodes.mixin;

import alsderda.advancednodes.stock.StockManagerBlockEntity;
import alsderda.advancednodes.stock.StockViewer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import damien.nodeworks.network.ChannelFilter;
import damien.nodeworks.screen.InvTerminalChannelPrefs;
import damien.nodeworks.screen.InventoryTerminalMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.UUID;

/** A Stock Manager's grid shows the block's own channel. The one a player chose for the network's
 *  terminals neither applies there nor changes with it. */
@Mixin(value = InventoryTerminalMenu.class, remap = false)
public abstract class InventoryTerminalMenuMixin {

    @WrapOperation(method = "connect", at = @At(value = "INVOKE", target = "Ldamien/nodeworks/screen/InvTerminalChannelPrefs;get(Ljava/util/UUID;Ljava/util/UUID;)Ldamien/nodeworks/network/ChannelFilter;"))
    private ChannelFilter advancedNodes$ownChannel(InvTerminalChannelPrefs prefs, UUID player, UUID network, Operation<ChannelFilter> original) {
        StockManagerBlockEntity manager = StockViewer.managerOf((InventoryTerminalMenu) (Object) this);
        return manager != null ? manager.getSettings().getChannel() : original.call(prefs, player, network);
    }

    @WrapOperation(method = "applyRequestedChannel", at = @At(value = "INVOKE", target = "Ldamien/nodeworks/screen/InvTerminalChannelPrefs;set(Ljava/util/UUID;Ljava/util/UUID;Ldamien/nodeworks/network/ChannelFilter;)V"))
    private void advancedNodes$keepTerminals(InvTerminalChannelPrefs prefs, UUID player, UUID network, ChannelFilter channel, Operation<Void> original) {
        if (StockViewer.managerOf((InventoryTerminalMenu) (Object) this) == null) original.call(prefs, player, network, channel);
    }
}
