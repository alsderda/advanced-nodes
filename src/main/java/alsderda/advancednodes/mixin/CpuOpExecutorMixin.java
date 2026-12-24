package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import alsderda.advancednodes.craft.PlanWatch;
import alsderda.advancednodes.script.RecipeLabels;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import damien.nodeworks.script.ProcessingJob;
import damien.nodeworks.script.ScriptEngine;
import damien.nodeworks.script.cpu.CpuOpExecutor;
import damien.nodeworks.script.cpu.CraftPlan;
import damien.nodeworks.shadow.luaj.vm2.LuaTable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A Crafting Card's handler is in no block, the CPU gets it from the position it is registered under.
 *  Whoever waits for a craft from before a reload hears that it is done. And a script's handler is told the
 *  recipe's label. */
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

    @WrapOperation(
        method = "executeProcess",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/script/ProcessingJob;toLuaTable()Ldamien/nodeworks/shadow/luaj/vm2/LuaTable;")
    )
    private LuaTable advancedNodes$label(ProcessingJob job, Operation<LuaTable> original, @Local ScriptEngine script) {
        return RecipeLabels.addTo(original.call(job), script);
    }

    @Inject(method = "onPlanCompleted", at = @At("HEAD"))
    private void advancedNodes$completed(CraftPlan plan, CallbackInfo ci) {
        PlanWatch.completed(plan);
    }
}
