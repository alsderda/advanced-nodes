package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import alsderda.advancednodes.node.AdvancedNodeBlockEntity;
import alsderda.advancednodes.policy.Refill;
import alsderda.advancednodes.script.RecipeLabels;
import alsderda.advancednodes.terminal.FailedCraftReports;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import damien.nodeworks.block.entity.CraftingCoreBlockEntity;
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity;
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity;
import damien.nodeworks.network.NetworkSnapshot;
import damien.nodeworks.script.ProcessingJob;
import damien.nodeworks.script.RecipeIngredient;
import damien.nodeworks.script.ScriptEngine;
import damien.nodeworks.script.cpu.CpuOpExecutor;
import damien.nodeworks.script.cpu.CraftPlan;
import damien.nodeworks.script.cpu.CraftScheduler;
import damien.nodeworks.script.cpu.CraftState;
import damien.nodeworks.shadow.luaj.vm2.LuaTable;
import kotlin.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;

/** A Crafting Card's handler is in no block, the CPU gets it from the position it is registered under.
 *  A script's handler is told the
 *  recipe's label. Failed crafts are reported to those who want to know, see {@link FailedCraftReports}.
 *  While a step waits for its machines, they can get more of it, see {@link Refill}. */
@Mixin(value = CpuOpExecutor.class, remap = false)
public abstract class CpuOpExecutorMixin {
    @Shadow @Final
    private CraftingCoreBlockEntity cpu;
    @Shadow
    private NetworkSnapshot snapshotForTick(ServerLevel level) { throw new AssertionError(); }
    @Shadow
    private String formatNetworkLabel(ServerLevel level) { throw new AssertionError(); }

    @Shadow @Final
    private Map<Integer, Object> processState;
    @Shadow
    private Pair<ServerLevel, ProcessingHandlerBlockEntity> blockHandlerFor(damien.nodeworks.script.cpu.Operation.Process op, ServerLevel level, NetworkSnapshot snapshot) { throw new AssertionError(); }
    @Shadow
    private List<RecipeIngredient> dispatchInputs(damien.nodeworks.script.cpu.Operation.Process op, ProcessingStorageBlockEntity.ProcessingApiInfo api, List<Long> demand) { throw new AssertionError(); }

    @Inject(method = "executeProcess", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$refill(damien.nodeworks.script.cpu.Operation.Process op, ServerLevel level, NetworkSnapshot snapshot,
                                      CallbackInfoReturnable<CraftScheduler.OpResult> cir) {
        ProcessStateAccessor state = (ProcessStateAccessor) processState.get(op.getId());
        if (state == null || state.advancedNodesPending().isComplete()) return;
        String failed = Refill.refill(cpu, op, level, snapshot, state.advancedNodesPending(), state.advancedNodesJob(), new Refill.Step() {
            @Override
            public Pair<ServerLevel, ProcessingHandlerBlockEntity> handler() {
                return blockHandlerFor(op, level, snapshot);
            }

            @Override
            public List<RecipeIngredient> inputs(ProcessingStorageBlockEntity.ProcessingApiInfo api, List<Long> demand) {
                return dispatchInputs(op, api, demand);
            }
        });
        // What the CPU keeps about the step goes with the failed plan.
        if (failed != null) cir.setReturnValue(new CraftScheduler.OpResult.Failed("Block handler '" + op.getProcessingApiName() + "' failed: " + failed, CraftState.FAILED));
    }

    @Inject(method = "onPlanFailed", at = @At("TAIL"))
    private void advancedNodes$report(CraftPlan plan, String reason, CallbackInfo ci) {
        if (cpu.getLevel() instanceof ServerLevel level) FailedCraftReports.craftFailed(cpu, plan, reason, snapshotForTick(level), formatNetworkLabel(level));
    }

    // Both early deliveries and the final one pass here. A recipe with Metadata: Any
    // can give the result data that wasn't on its preview.
    @Inject(method = "insertToStorage", at = @At("RETURN"))
    private void advancedNodes$delivered(CallbackInfoReturnable<Integer> cir, @Local(argsOnly = true) ItemStack stack,
                                         @Local(argsOnly = true) ServerLevel level) {
        CraftPlan plan = cpu.getScheduler().getCurrentPlan();
        if (cir.getReturnValueI() <= 0 || plan == null) return;
        BlockPos pos = plan.getRequester();
        if (pos != null && level.isLoaded(pos) && level.getBlockEntity(pos) instanceof AdvancedNodeBlockEntity node) {
            node.delivered(plan, stack, cir.getReturnValueI());
        }
    }

    @WrapOperation(
        method = {"executeProcess", "blockHandlerFor"},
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
}
