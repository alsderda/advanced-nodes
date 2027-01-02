package alsderda.advancednodes.mixin;

import alsderda.advancednodes.bridge.WaitingJob;
import alsderda.advancednodes.policy.SharedTimeout;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;

/** Starts the time of the jobs with a {@link SharedTimeout} over when anything comes out of their block. */
@Mixin(targets = "damien.nodeworks.script.OutputCollector", remap = false)
public abstract class OutputCollectorMixin {

    @Shadow @Final private ArrayList<?> members;

    /** Only set there once something was found. */
    @Inject(
        method = "collect",
        at = @At(value = "FIELD", target = "Ldamien/nodeworks/script/OutputCollector;lastFindTick:J", opcode = Opcodes.PUTFIELD)
    )
    private void advancedNodes$collected(CallbackInfo ci) {
        advancedNodes$stillWorking();
    }

    /** Late copies for a job that is done already. */
    @Inject(
        method = {"drainOnce", "drainResource"},
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/script/OutputCollector$Drain;setLastFind(J)V"),
        require = 2
    )
    private void advancedNodes$drained(CallbackInfoReturnable<Boolean> cir) {
        advancedNodes$stillWorking();
    }

    @Unique
    private void advancedNodes$stillWorking() {
        for (Object member : members) ((WaitingJob) (Object) ((CollectorMemberAccessor) member).advancedNodesJob()).advancedNodesMachineWorked();
    }
}
