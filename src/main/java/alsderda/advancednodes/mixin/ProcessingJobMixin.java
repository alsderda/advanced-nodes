package alsderda.advancednodes.mixin;

import alsderda.advancednodes.bridge.WaitingJob;
import alsderda.advancednodes.interfaces.WaitingCrafts;
import alsderda.advancednodes.policy.SharedTimeout;
import damien.nodeworks.block.entity.CraftingCoreBlockEntity;
import damien.nodeworks.platform.ItemStorageHandle;
import damien.nodeworks.resource.Resource;
import damien.nodeworks.resource.ResourceContainer;
import damien.nodeworks.script.BufferKey;
import damien.nodeworks.script.CardHandle;
import damien.nodeworks.script.OutputAllocation;
import damien.nodeworks.script.ProcessingJob;
import damien.nodeworks.script.SchedulerImpl;
import kotlin.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Lets an Interface Handler hand a waiting job its outputs, see {@link WaitingCrafts}, and jobs share a timeout, see {@link SharedTimeout}. */
@Mixin(value = ProcessingJob.class, remap = false)
public abstract class ProcessingJobMixin implements WaitingJob {

    @Shadow @Final private CraftingCoreBlockEntity cpu;
    @Shadow @Final private int opId;
    @Shadow @Final private SchedulerImpl scheduler;
    @Shadow @Final private List<SchedulerImpl.PendingJob> pulls;
    @Shadow private long deadlineTick;
    @Unique private boolean advancedNodes$sharedTimeout;

    @Shadow
    private void refreshDeadline() {
        throw new AssertionError();
    }

    @Shadow
    public abstract boolean getHasLivePoll$common();

    @Shadow
    public abstract OutputAllocation.Mode allocationMode$common();

    @Shadow
    public abstract Map<BufferKey.Key, ItemStack> outputTypes$common();

    @Shadow
    public abstract long requiredLeft$common(BufferKey.Key type);

    @Shadow
    public abstract void takeRequired$common(ItemStack stack, ItemStorageHandle source);

    @Shadow
    public abstract void takeRequired$common(Resource resource, long amount, ResourceContainer source);

    @Shadow
    public abstract void saveProgress$common();

    @Override
    public CraftingCoreBlockEntity advancedNodesCpu() {
        return cpu;
    }

    @Override
    public int advancedNodesOpId() {
        return opId;
    }

    @Override
    public State advancedNodesState() {
        OutputAllocation.Mode mode = allocationMode$common();
        if (mode == null || !getHasLivePoll$common()) return State.OVER;
        return switch (mode) {
            case LIVE -> State.LIVE;
            case PAUSED -> State.PAUSED;
            case STALE -> State.CANCELLED;
        };
    }

    @Override
    public Set<BufferKey.Key> advancedNodesOutputs() {
        return outputTypes$common().keySet();
    }

    @Override
    public long advancedNodesRequiredLeft(BufferKey.Key key) {
        return requiredLeft$common(key);
    }

    @Override
    public void advancedNodesTake(ItemStack stack, ItemStorageHandle source) {
        takeRequired$common(stack, source);
        saveProgress$common();
    }

    @Override
    public void advancedNodesTake(Resource resource, long amount, ResourceContainer source) {
        takeRequired$common(resource, amount, source);
        saveProgress$common();
    }

    @Override
    public void advancedNodesDropTimeLimit() {
        deadlineTick = Long.MAX_VALUE;
        for (SchedulerImpl.PendingJob pull : pulls) pull.setTimeoutAt(Long.MAX_VALUE);
    }

    @Override
    public void advancedNodesShareTimeout(boolean shared) {
        advancedNodes$sharedTimeout = shared;
    }

    @Override
    public void advancedNodesMachineWorked() {
        if (advancedNodes$sharedTimeout) refreshDeadline();
    }

    @Override
    public void advancedNodesEnd() {
        for (SchedulerImpl.PendingJob pull : pulls) pull.setTimeoutAt(scheduler.getCurrentTick());
    }

    /** A job from before a restart goes on here. One that was just sent is not known yet, and is told apart by that. */
    @Inject(method = "startPoll", at = @At("RETURN"))
    private void advancedNodes$resumed(List<? extends CardHandle.StorageGetter> getters, List<Pair<BlockPos, Direction>> pullTargets,
                                       ResourceKey<Level> dimension, Set<GlobalPos> machines, List<Pair<BlockPos, Direction>> readTargets,
                                       List<? extends Set<Integer>> readSlots, CallbackInfo ci) {
        if (!pullTargets.isEmpty()) return;
        WaitingCrafts.resumed(this, machines);
        SharedTimeout.resumed(this);
    }
}
