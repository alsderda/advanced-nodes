package alsderda.advancednodes.mixin;

import alsderda.advancednodes.policy.CpuOrder;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import damien.nodeworks.block.entity.CraftingCoreBlockEntity;
import damien.nodeworks.network.NetworkSnapshot;
import damien.nodeworks.script.CraftTreeBuilder;
import damien.nodeworks.script.CraftingHelper;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;

/** Picks a craft's CPU in the order its network's Controller is set to, see {@link CpuOrder}. */
@Mixin(value = CraftingHelper.class, remap = false)
public abstract class CraftingHelperMixin {

    @WrapMethod(method = "selectFeasibleCpu")
    private CraftingCoreBlockEntity advancedNodes$inOrder(ServerLevel level, NetworkSnapshot snapshot, CraftTreeBuilder.CraftTreeNode tree, Operation<CraftingCoreBlockEntity> original) {
        return CpuOrder.picking(CpuOrder.isSmallestFirst(level, snapshot), () -> original.call(level, snapshot, tree));
    }
}
