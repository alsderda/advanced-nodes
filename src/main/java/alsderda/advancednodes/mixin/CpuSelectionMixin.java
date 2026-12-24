package alsderda.advancednodes.mixin;

import alsderda.advancednodes.policy.CpuOrder;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import damien.nodeworks.script.cpu.CpuSelection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Comparator;

/** Smallest-fitting CPU first: {@link CpuOrder} replaces the order Nodeworks tries
 *  eligible CPUs in, for networks whose Controller has it on. */
@Mixin(value = CpuSelection.class, remap = false)
public abstract class CpuSelectionMixin {

    @ModifyExpressionValue(
        method = "select",
        at = @At(value = "FIELD", target = "Ldamien/nodeworks/script/cpu/CpuSelection;ORDER:Ljava/util/Comparator;")
    )
    private Comparator<CpuSelection.Stats> advancedNodes$order(Comparator<CpuSelection.Stats> nodeworksOrder) {
        return CpuOrder.orderFor(nodeworksOrder);
    }
}
