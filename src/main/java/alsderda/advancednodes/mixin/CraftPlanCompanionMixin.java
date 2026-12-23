package alsderda.advancednodes.mixin;

import alsderda.advancednodes.bridge.OrderedItem;
import damien.nodeworks.script.cpu.CraftPlan;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStackTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "damien.nodeworks.script.cpu.CraftPlan$Companion", remap = false)
public abstract class CraftPlanCompanionMixin {

    @Inject(method = "loadFromNBT", at = @At("RETURN"))
    private void advancedNodes$load(CompoundTag tag, HolderLookup.Provider registries, CallbackInfoReturnable<CraftPlan> cir) {
        Tag saved = tag.get("advanced_nodes_ordered");
        if (saved == null || !((Object) cir.getReturnValue() instanceof OrderedItem plan)) return;
        ItemStackTemplate.CODEC.parse(registries.createSerializationContext(NbtOps.INSTANCE), saved).result().ifPresent(plan::setAdvancedNodesOrdered);
    }
}
