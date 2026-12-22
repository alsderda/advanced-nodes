package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import alsderda.advancednodes.craft.PlanWatch;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import damien.nodeworks.script.cpu.CpuOpExecutor;
import damien.nodeworks.script.cpu.CraftPlan;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A Crafting Card's handler is in no block, the CPU gets it from the position it is registered under.
 *  And whoever waits for a craft from before a reload hears that it is done. */
@Mixin(value = CpuOpExecutor.class, remap = false)
public abstract class CpuOpExecutorMixin {

    @WrapOperation(
        method = {"executeProcess", "exclusiveHandlerFor"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"),
        require = 2
    )
    private BlockEntity advancedNodes$cardHandler(ServerLevel level, BlockPos pos, Operation<BlockEntity> original) {
        BlockEntity card = AnHooks.handlerAt(pos);
        return card != null ? card : original.call(level, pos);
    }

    @Inject(method = "onPlanCompleted", at = @At("HEAD"))
    private void advancedNodes$completed(CraftPlan plan, CallbackInfo ci) {
        PlanWatch.completed(plan);
    }
}
