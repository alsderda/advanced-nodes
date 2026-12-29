package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import damien.nodeworks.card.StorageSideCapability;
import damien.nodeworks.resource.Resource;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** What goes into a Micro Star Storage is up to its slots. As rules, one for each slot, they would push all others
 *  out of the few that Nodeworks remembers, and it would read them again for every item. */
@Mixin(value = StorageSideCapability.class, remap = false)
public abstract class StorageSideCapabilityMixin {

    @Inject(method = "acceptsItem(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/HolderLookup$Provider;)Z", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$starItem(ItemStack stack, HolderLookup.Provider registries, CallbackInfoReturnable<Boolean> cir) {
        Boolean accepts = AnHooks.starAccepts((StorageSideCapability) (Object) this, stack);
        if (accepts != null) cir.setReturnValue(accepts);
    }

    @Inject(method = "acceptsItem(Ljava/lang/String;Z)Z", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$starItemId(String itemId, boolean hasData, CallbackInfoReturnable<Boolean> cir) {
        Boolean accepts = AnHooks.starAccepts((StorageSideCapability) (Object) this, itemId, hasData);
        if (accepts != null) cir.setReturnValue(accepts);
    }

    @Inject(method = "accepts", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$starFluid(Resource resource, CallbackInfoReturnable<Boolean> cir) {
        Boolean accepts = AnHooks.starAccepts((StorageSideCapability) (Object) this, resource);
        if (accepts != null) cir.setReturnValue(accepts);
    }
}
