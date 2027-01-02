package alsderda.advancednodes.mixin;

import alsderda.advancednodes.bridge.WaitingJob;
import alsderda.advancednodes.interfaces.WaitingCrafts;
import alsderda.advancednodes.policy.Refill;
import alsderda.advancednodes.policy.RefillClock;
import alsderda.advancednodes.policy.SharedTimeout;
import damien.nodeworks.block.entity.CraftingCoreBlockEntity;
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity;
import damien.nodeworks.platform.ItemStorageHandle;
import damien.nodeworks.resource.Resource;
import damien.nodeworks.resource.ResourceContainer;
import damien.nodeworks.script.BufferKey;
import damien.nodeworks.script.CardHandle;
import damien.nodeworks.script.OutputAllocation;
import damien.nodeworks.script.ProcessingJob;
import damien.nodeworks.script.RecipeIngredient;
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

/** Lets an Interface Handler hand a waiting job its outputs, see {@link WaitingCrafts}, jobs share a timeout, see
 *  {@link SharedTimeout}, and wait for more than they started with, see {@link Refill}. */
@Mixin(value = ProcessingJob.class, remap = false)
public abstract class ProcessingJobMixin implements WaitingJob {

    @Shadow @Final private ProcessingStorageBlockEntity.ProcessingApiInfo api;
    @Shadow @Final private CraftingCoreBlockEntity cpu;
    @Shadow @Final private int opId;
    @Shadow @Final private SchedulerImpl scheduler;
    @Shadow @Final private List<SchedulerImpl.PendingJob> pulls;
    @Shadow private long deadlineTick;
    @Shadow @Final private List<Object> remaining;
    @Shadow @Final private List<Object> optional;
    @Shadow private boolean progressUnsaved;
    @Unique private boolean advancedNodes$sharedTimeout;
    @Unique private final RefillClock advancedNodes$refillClock = new RefillClock();
    /** Every output it started with. Nodeworks drops one from {@code remaining} when all of it is in. */
    @Unique private List<Object> advancedNodes$required = List.of();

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

    @Override
    public RefillClock advancedNodesRefillClock() {
        return advancedNodes$refillClock;
    }

    @Override
    public boolean advancedNodesCanExpect(List<RecipeIngredient> outputs) {
        return outputs.stream().allMatch(output -> advancedNodes$find(output) != null);
    }

    @Override
    public void advancedNodesExpect(List<Pair<RecipeIngredient, Long>> outputs) {
        for (Pair<RecipeIngredient, Long> output : outputs) {
            OutputStateAccessor state = advancedNodes$find(output.getFirst());
            if (state == null) continue;
            state.advancedNodesSetAmount(Math.max(0L, state.advancedNodesAmount()) + output.getSecond());
            if (!output.getFirst().getOptional() && remaining.stream().noneMatch(known -> known == state)) remaining.add(state);
        }
        // Sending inputs is no evidence that the machine is producing outputs.
        progressUnsaved = true;
        saveProgress$common();
    }

    @Unique
    private OutputStateAccessor advancedNodes$find(RecipeIngredient output) {
        BufferKey.Key key = output.bufferKey();
        for (Object known : output.getOptional() ? optional : advancedNodes$required) {
            OutputStateAccessor state = (OutputStateAccessor) known;
            if (state.advancedNodesItemId().equals(key.getItemId()) && state.advancedNodesComponentsHash().equals(key.getComponentsHash())) return state;
        }
        return null;
    }

    @Inject(method = "startPoll", at = @At("HEAD"))
    private void advancedNodes$outputs(CallbackInfo ci) {
        advancedNodes$required = List.copyOf(remaining);
        // The first poll can collect outputs before the CPU checks whether to refill.
        advancedNodes$refillClock.refilled(Refill.load(this, api));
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
