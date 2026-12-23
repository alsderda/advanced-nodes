package alsderda.advancednodes.mixin;

import alsderda.advancednodes.bridge.OrderedItem;
import damien.nodeworks.script.cpu.CraftPlan;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.item.ItemStackTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Saves with a plan which variant was ordered, so its block finds the right one again. */
@Mixin(value = CraftPlan.class, remap = false)
public abstract class CraftPlanMixin implements OrderedItem {

    @Unique
    private ItemStackTemplate advancedNodes$ordered;

    @Override
    public ItemStackTemplate getAdvancedNodesOrdered() {
        return advancedNodes$ordered;
    }

    @Override
    public void setAdvancedNodesOrdered(ItemStackTemplate item) {
        advancedNodes$ordered = item;
    }

    @Inject(method = "saveToNBT", at = @At("TAIL"))
    private void advancedNodes$save(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        if (advancedNodes$ordered == null) return;
        ItemStackTemplate.CODEC.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), advancedNodes$ordered)
            .result().ifPresent(saved -> tag.put("advanced_nodes_ordered", saved));
    }
}
