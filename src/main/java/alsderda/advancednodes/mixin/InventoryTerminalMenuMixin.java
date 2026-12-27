package alsderda.advancednodes.mixin;

import alsderda.advancednodes.stock.StockManagerBlockEntity;
import alsderda.advancednodes.stock.StockViewer;
import alsderda.advancednodes.terminal.GridGhosts;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import damien.nodeworks.network.ChannelFilter;
import damien.nodeworks.screen.InvTerminalChannelPrefs;
import damien.nodeworks.screen.InventoryTerminalMenu;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.UUID;

/** A Stock Manager's grid shows the block's own channel. The one a player chose for the network's
 *  terminals neither applies there nor changes with it. An Advanced Terminal's crafting grid shows
 *  what a recipe misses, see {@link GridGhosts}. */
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

    @WrapMethod(method = "handleCraftGridFill")
    private void advancedNodes$fill(Player player, @Nullable Identifier recipe, List<String> shown, Operation<Void> original) {
        InventoryTerminalMenu menu = (InventoryTerminalMenu) (Object) this;
        try {
            original.call(player, recipe, GridGhosts.beforeFill(menu, recipe, shown));
        } finally {
            GridGhosts.afterFill(menu);
        }
    }

    @ModifyExpressionValue(method = "handleCraftGridFill", at = @At(value = "INVOKE", target = "Ldamien/nodeworks/screen/InventoryTerminalMenu;pickCandidatesFor(Ljava/lang/String;Ljava/util/List;[Z)Ljava/util/List;"))
    private List<String> advancedNodes$preferred(List<String> candidates, @Local int slot) {
        return GridGhosts.fillCandidates((InventoryTerminalMenu) (Object) this, slot, candidates);
    }

    @ModifyArg(method = "slotsChanged", index = 1, require = 2, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/inventory/ResultContainer;setItem(ILnet/minecraft/world/item/ItemStack;)V"))
    private ItemStack advancedNodes$noOtherRecipe(ItemStack result) {
        return GridGhosts.waiting((InventoryTerminalMenu) (Object) this) ? ItemStack.EMPTY : result;
    }

    @Inject(method = "slotsChanged", at = @At("TAIL"))
    private void advancedNodes$gridChanged(Container container, CallbackInfo ci) {
        InventoryTerminalMenu menu = (InventoryTerminalMenu) (Object) this;
        if (container == menu.getCraftingContainer()) GridGhosts.gridChanged(menu);
    }

    @WrapMethod(method = "clicked")
    private void advancedNodes$click(int slot, int button, ContainerInput type, Player player, Operation<Void> original) {
        InventoryTerminalMenu menu = (InventoryTerminalMenu) (Object) this;
        try {
            GridGhosts.beforeClick(menu, slot, type);
            original.call(slot, button, type, player);
        } finally {
            GridGhosts.afterClick(menu);
        }
    }

    @Inject(method = {"handleCollect", "handleDistribute"}, at = @At("HEAD"), require = 2)
    private void advancedNodes$rearranged(CallbackInfo ci) {
        GridGhosts.rearranged((InventoryTerminalMenu) (Object) this);
    }

    @Inject(method = "craftBatch", at = @At("RETURN"))
    private void advancedNodes$batchDone(CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ()) GridGhosts.batchDone((InventoryTerminalMenu) (Object) this);
    }

    @Inject(method = "handleCraftGridAction", at = @At("HEAD"))
    private void advancedNodes$cleared(Player player, int action, CallbackInfo ci) {
        if (action == 1) GridGhosts.clear((InventoryTerminalMenu) (Object) this);
    }
}
