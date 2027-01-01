package alsderda.advancednodes.mixin;

import alsderda.advancednodes.bridge.RoomRecheck;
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
 * A machine bank gives each machine all it has room for before the next gets any, probes
 * only as far as that needs, and never waits for busy peers. Only one built during the call
 * of a Handler with Distributed on (see {@link AnDispatch}) keeps the patch's even spread.
 */
@Mixin(targets = "damien.nodeworks.script.cpu.MachineBank", remap = false)
public abstract class MachineBankMixin implements RoomRecheck {

    @Shadow @Final private int[] priorities;
    @Shadow @Final private Function1<Integer, MachineProbe> probe;
    @Shadow @Final private MachineProbe[] probes;
    @Shadow private int probed;
    @Shadow @Final private long[] taken;
    @Shadow @Final private boolean[] refused;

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

    @Override
    public boolean advancedNodesRecheckRoom() {
        boolean more = false;
        for (int i = 0; i < probed; i++) {
            if (taken[i] == 0L || refused[i] || room(i) > 0L) continue;
            long room = probe.invoke(i).getCap();
            if (room <= 0L) continue;
            // The cap counts what the machine already took, so the next shares even out the totals.
            probes[i] = new MachineProbe(taken[i] + room, probes[i].getPriority(), true);
            more = true;
        }
        return more;
    }

    @ModifyVariable(method = "dispatch", at = @At("HEAD"), argsOnly = true)
    private Function0<Integer> advancedNodes$noWait(Function0<Integer> waitForPeers) {
        return advancedNodes$fillFirst ? null : waitForPeers;
    }

    @Inject(method = "probeEnoughFor", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$probeFillFirst(long left, CallbackInfo ci) {
        if (!advancedNodes$fillFirst) return;
        ci.cancel();
        FillFirst.Probing probing = new FillFirst.Probing(left, this::room, i -> probes[i].getPriority());
        while (probed < priorities.length && !probing.enough(probed, priorities[probed])) {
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
