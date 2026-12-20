package alsderda.advancednodes.mixin;

import alsderda.advancednodes.policy.AnDispatch;
import alsderda.advancednodes.policy.FillFirst;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import damien.nodeworks.script.cpu.MachineProbe;
import damien.nodeworks.script.cpu.MachineShares;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function1;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Distributed off: a machine bank built during a fill-first Handler call (see
 * {@link AnDispatch}) gives each machine all it has room for before the next gets any,
 * probes only as far as that needs, and never waits for busy peers. Every other bank
 * keeps Nodeworks' even spread untouched.
 */
@Mixin(targets = "damien.nodeworks.script.cpu.MachineBank", remap = false)
public abstract class MachineBankMixin {

    @Shadow @Final private int[] priorities;
    @Shadow @Final private Function1<Integer, MachineProbe> probe;
    @Shadow @Final private MachineProbe[] probes;
    @Shadow private int probed;

    @Shadow
    private long room(int i) {
        throw new AssertionError();
    }

    @Unique
    private boolean advancedNodes$fillFirst;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void advancedNodes$init(CallbackInfo ci) {
        advancedNodes$fillFirst = AnDispatch.fillFirst();
    }

    @ModifyVariable(method = "dispatch", at = @At("HEAD"), argsOnly = true)
    private Function0<Integer> advancedNodes$noWait(Function0<Integer> waitForPeers) {
        return advancedNodes$fillFirst ? null : waitForPeers;
    }

    @Inject(method = "probeEnoughFor", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$probeFillFirst(long left, CallbackInfo ci) {
        if (!advancedNodes$fillFirst) return;
        ci.cancel();
        while (probed < priorities.length) {
            long[] rooms = new long[probed];
            int[] actual = new int[probed];
            for (int i = 0; i < probed; i++) {
                rooms[i] = room(i);
                actual[i] = probes[i].getPriority();
            }
            if (FillFirst.probedEnough(left, rooms, actual, priorities[probed])) return;
            probes[probed] = probe.invoke(probed);
            probed++;
        }
    }

    @WrapOperation(
        method = "plan",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/script/cpu/MachineShares;plan(J[J[I[J)[J")
    )
    private long[] advancedNodes$planFillFirst(MachineShares shares, long batches, long[] caps, int[] priorities, long[] already, Operation<long[]> original) {
        if (advancedNodes$fillFirst) return FillFirst.plan(batches, caps, priorities);
        return original.call(shares, batches, caps, priorities, already);
    }
}
