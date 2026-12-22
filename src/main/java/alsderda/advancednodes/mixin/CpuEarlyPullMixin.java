package alsderda.advancednodes.mixin;

import alsderda.advancednodes.bridge.EarlyPull;
import damien.nodeworks.network.NetworkSnapshot;
import damien.nodeworks.script.cpu.CpuOpExecutor;
import damien.nodeworks.script.cpu.CraftPlan;
import damien.nodeworks.script.cpu.CraftScheduler;
import damien.nodeworks.script.cpu.Operation;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A CPU takes a craft's stored ingredients the moment the craft starts. Nodeworks plans with
 * them, but leaves them in storage until the pull's delay is over, up to 16 seconds on a CPU
 * without cooling. Another craft planned in between counts on the same items, and one of the
 * two fails. The delay stays: a pull still takes its time, its items just wait in the CPU.
 */
@Mixin(value = CpuOpExecutor.class, remap = false)
public abstract class CpuEarlyPullMixin {

    @Shadow
    private NetworkSnapshot cachedSnapshot;

    @Shadow
    private boolean insideTick;

    /** The pull that came up short when its craft started, and what it said. */
    @Unique
    private Operation advancedNodes$short;

    @Unique
    private CraftScheduler.OpResult advancedNodes$shortResult;

    @Shadow
    public abstract CraftScheduler.OpResult execute(Operation op);

    /** Only for a craft that starts now, never for one loaded from a save. */
    @Inject(method = "onPlanStarted", at = @At("TAIL"))
    private void advancedNodes$collect(CraftPlan plan, CallbackInfo ci) {
        advancedNodes$short = null;
        advancedNodes$shortResult = null;
        // All pulls share one look at the network, as they do within a tick.
        boolean outside = !insideTick;
        insideTick = true;
        try {
            for (Operation op : plan.getOps()) {
                if (!(op instanceof Operation.Pull) || !op.getDependsOn().isEmpty()) continue;
                CraftScheduler.OpResult result = execute(op);
                if (result instanceof CraftScheduler.OpResult.Completed) {
                    ((EarlyPull) (Object) op).setAdvancedNodesCollected(true);
                } else {
                    // The craft can't work out. It fails on the CPU's next tick, when whoever
                    // ordered it listens, and what was collected goes back to storage.
                    advancedNodes$short = op;
                    advancedNodes$shortResult = result;
                    op.setReadyAt(0L);
                    break;
                }
            }
        } finally {
            if (outside) {
                insideTick = false;
                cachedSnapshot = null;
            }
        }
    }

    @Inject(method = "executePull", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$collected(Operation.Pull op, ServerLevel level, NetworkSnapshot snapshot, CallbackInfoReturnable<CraftScheduler.OpResult> cir) {
        if (((EarlyPull) (Object) op).getAdvancedNodesCollected()) {
            cir.setReturnValue(CraftScheduler.OpResult.Completed.INSTANCE);
        } else if (op == advancedNodes$short) {
            cir.setReturnValue(advancedNodes$shortResult);
        }
    }
}
