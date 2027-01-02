package alsderda.advancednodes.mixin;

import alsderda.advancednodes.bridge.RoomRecheck;
import alsderda.advancednodes.bridge.WaitingJob;
import alsderda.advancednodes.interfaces.InterfaceDispatch;
import alsderda.advancednodes.policy.AnDispatch;
import alsderda.advancednodes.policy.PerCardDispatch;
import alsderda.advancednodes.policy.Refill;
import alsderda.advancednodes.policy.SharedTimeout;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import damien.nodeworks.block.entity.CraftingCoreBlockEntity;
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity;
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity;
import damien.nodeworks.network.CardSnapshot;
import damien.nodeworks.network.NetworkSnapshot;
import damien.nodeworks.script.BufferKey;
import damien.nodeworks.script.RecipeIngredient;
import damien.nodeworks.script.cpu.BankWait;
import damien.nodeworks.script.cpu.BlockProcessingHandler;
import damien.nodeworks.script.cpu.MachineBank;
import damien.nodeworks.script.cpu.StepOutcome;
import damien.nodeworks.script.cpu.StepTransfers;
import kotlin.Pair;
import kotlin.jvm.functions.Function0;
import kotlin.jvm.functions.Function2;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * Brackets each Handler call with {@link AnDispatch}, so the machine bank knows whether
 * the call fills one machine at a time, and puts idle machines first with Distributed off.
 * With Parallel per input card, {@link PerCardDispatch} narrows the call to free cards, and it
 * waits while another recipe is on every card it could use. A call that refills machines adds to the running
 * job, see {@link Refill}.
 */
@Mixin(value = BlockProcessingHandler.class, remap = false)
public abstract class BlockProcessingHandlerMixin {

    @Shadow
    private boolean stepFits(ServerLevel level, List<?> slots, long batches, boolean[] exact) {
        throw new AssertionError();
    }

    @Shadow
    private StepOutcome sendSteps(ServerLevel level, CraftingCoreBlockEntity cpu, ProcessingStorageBlockEntity.ProcessingApiInfo api,
                                  List<?> slots, long batches) {
        throw new AssertionError();
    }

    @Inject(method = "invokeBatches$common", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$begin(CraftingCoreBlockEntity cpu, ServerLevel level, ProcessingStorageBlockEntity.ProcessingApiInfo api,
                                     ProcessingHandlerBlockEntity handler, long maxBatches, int opId, List<RecipeIngredient> inputs,
                                     List<BufferKey.Key> channelKeys, BankWait bankWait,
                                     CallbackInfoReturnable<BlockProcessingHandler.BatchInvoke> cir) {
        if (PerCardDispatch.begin(cpu, handler, opId)) {
            cir.setReturnValue(new BlockProcessingHandler.BatchInvoke(
                new BlockProcessingHandler.InvokeResult.WaitingForPeers(PerCardDispatch.BUSY_TICKS), 0L));
            return;
        }
        AnDispatch.begin(handler);
        InterfaceDispatch.begin(handler);
    }

    @Inject(method = "invokeBatches$common", at = @At("RETURN"))
    private void advancedNodes$end(CraftingCoreBlockEntity cpu, ServerLevel level, ProcessingStorageBlockEntity.ProcessingApiInfo api,
                                   ProcessingHandlerBlockEntity handler, long maxBatches, int opId, List<RecipeIngredient> inputs,
                                   List<BufferKey.Key> channelKeys, BankWait bankWait,
                                   CallbackInfoReturnable<BlockProcessingHandler.BatchInvoke> cir) {
        BlockProcessingHandler.BatchInvoke sent = cir.getReturnValue();
        if (sent != null && sent.getResult() instanceof BlockProcessingHandler.InvokeResult.InProgress running) {
            PerCardDispatch.claim(cpu, opId, running.getPending(), Refill.running() != null);
            WaitingJob job = (WaitingJob) (Object) running.getJob();
            InterfaceDispatch.started(job);
            if (Refill.running() == null) SharedTimeout.sent(handler, job);
        }
        PerCardDispatch.end();
        AnDispatch.end();
        InterfaceDispatch.end();
    }

    @WrapOperation(
        method = "invokeBatches$common",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/script/cpu/BlockProcessingHandler;startJob(Ldamien/nodeworks/block/entity/CraftingCoreBlockEntity;Lnet/minecraft/server/level/ServerLevel;Ldamien/nodeworks/block/entity/ProcessingStorageBlockEntity$ProcessingApiInfo;Lnet/minecraft/server/level/ServerLevel;Ljava/util/UUID;Ljava/util/List;Ljava/util/List;I)Ldamien/nodeworks/script/cpu/BlockProcessingHandler$InvokeResult;")
    )
    private BlockProcessingHandler.InvokeResult advancedNodes$refilled(
        BlockProcessingHandler self, CraftingCoreBlockEntity cpu, ServerLevel level, ProcessingStorageBlockEntity.ProcessingApiInfo api, ServerLevel handlerLevel,
        UUID network, List<CardSnapshot> outputCards, List<Pair<RecipeIngredient, Long>> outputs, int opId, Operation<BlockProcessingHandler.InvokeResult> original) {
        BlockProcessingHandler.InvokeResult.InProgress running = Refill.running();
        return running != null ? Refill.expect(running, outputs) : original.call(self, cpu, level, api, handlerLevel, network, outputCards, outputs, opId);
    }

    @ModifyExpressionValue(
        method = "invokeBatches$common",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/script/NetworkStorageHelper;getStorageCards(Ldamien/nodeworks/network/NetworkSnapshot;)Ljava/util/List;")
    )
    private List<CardSnapshot> advancedNodes$outputCards(List<CardSnapshot> cards) {
        return InterfaceDispatch.outputCards(cards);
    }

    @WrapOperation(
        method = {"routeInput", "routeResource"},
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/script/cpu/StepTransfers;record(Ljava/lang/Object;Ljava/lang/Object;J)V")
    )
    private void advancedNodes$delivered(StepTransfers<Object, Object> transfers, Object card, Object key, long count, Operation<Void> original) {
        original.call(transfers, card, key, count);
        InterfaceDispatch.delivered(card, count);
    }

    @ModifyArg(
        method = "invokeBatches$common",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/script/cpu/BlockProcessingHandler;inputCards(Lnet/minecraft/server/level/ServerLevel;Ldamien/nodeworks/network/NetworkSnapshot;Ljava/lang/String;Ldamien/nodeworks/script/RecipeIngredient;Ldamien/nodeworks/network/ChannelFilter;)Ljava/util/List;"),
        index = 1
    )
    private NetworkSnapshot advancedNodes$snapshot(NetworkSnapshot snapshot) {
        PerCardDispatch.snapshot(snapshot);
        return snapshot;
    }

    /** Not in batches, or per input card without Distributed: no machine bank, so Nodeworks goes on to
     *  the send below. Per input card with Distributed: only free cards. */
    @WrapOperation(
        method = "invokeBatches$common",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/script/cpu/BlockProcessingHandler;machineGroups(Ljava/util/List;)Ljava/util/List;")
    )
    private List<Object> advancedNodes$bank(BlockProcessingHandler self, List<Object> slots, Operation<List<Object>> original) {
        boolean perCard = PerCardDispatch.active();
        if (!AnDispatch.inBatches() || (perCard && AnDispatch.fillFirst())) return List.of();
        List<Object> machines = original.call(self, slots);
        return perCard ? PerCardDispatch.bank(slots, machines, (level, narrowed) -> stepFits(level, narrowed, 1L, null)) : machines;
    }

    /** Per input card: the bank gives a machine one card. What didn't fit is spread again as long as the
     *  machines show more room, and only then goes to their other free cards. */
    @WrapOperation(
        method = "invokeBatches$common",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/script/cpu/MachineBank;dispatch(JLkotlin/jvm/functions/Function0;Lkotlin/jvm/functions/Function2;)Ldamien/nodeworks/script/cpu/StepOutcome;")
    )
    private StepOutcome advancedNodes$fillLeftover(MachineBank bank, long batches, Function0<Integer> waitForPeers,
                                                   Function2<Integer, Long, StepOutcome> send, Operation<StepOutcome> original,
                                                   @Local(argsOnly = true) CraftingCoreBlockEntity cpu,
                                                   @Local(argsOnly = true) ProcessingStorageBlockEntity.ProcessingApiInfo api) {
        StepOutcome outcome = original.call(bank, batches, waitForPeers, send);
        if (!PerCardDispatch.active() || outcome == null || outcome.getLost() || outcome.getRetryAfter() > 0) return outcome;
        long sent = outcome.getSent();
        while (sent < batches && ((RoomRecheck) (Object) bank).advancedNodesRecheckRoom()) {
            // Not waiting for peers: the call has already sent something.
            StepOutcome more = original.call(bank, batches - sent, null, send);
            sent += more.getSent();
            if (more.getLost()) return new StepOutcome(sent, more.getReason(), false, true, 0);
            if (more.getSent() == 0L) break;
        }
        if (sent >= batches) return new StepOutcome(sent, null, false, false, 0);
        return advancedNodes$fillCards(PerCardDispatch.level(), cpu, api, PerCardDispatch.slots(), batches, sent);
    }

    @Inject(method = "sendSteps", at = @At("RETURN"))
    private void advancedNodes$sent(ServerLevel level, CraftingCoreBlockEntity cpu, ProcessingStorageBlockEntity.ProcessingApiInfo api,
                                    List<Object> slots, long batches, CallbackInfoReturnable<StepOutcome> cir) {
        if (cir.getReturnValue().getSent() > 0L) PerCardDispatch.sent(slots);
        InterfaceDispatch.stepsDone(cir.getReturnValue().getSent());
    }

    /** Per input card: the pooled send, one choice of free cards after the other. */
    @WrapOperation(
        method = "invokeBatches$common",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/script/cpu/BlockProcessingHandler;sendSteps(Lnet/minecraft/server/level/ServerLevel;Ldamien/nodeworks/block/entity/CraftingCoreBlockEntity;Ldamien/nodeworks/block/entity/ProcessingStorageBlockEntity$ProcessingApiInfo;Ljava/util/List;J)Ldamien/nodeworks/script/cpu/StepOutcome;")
    )
    private StepOutcome advancedNodes$sendPerCard(BlockProcessingHandler self, ServerLevel level, CraftingCoreBlockEntity cpu,
                                                  ProcessingStorageBlockEntity.ProcessingApiInfo api, List<Object> slots, long batches,
                                                  Operation<StepOutcome> original) {
        // A recipe without inputs has no card to go to.
        if (!PerCardDispatch.active() || slots.isEmpty()) return original.call(self, level, cpu, api, slots, batches);
        return advancedNodes$fillCards(level, cpu, api, slots, batches, 0L);
    }

    /** Fills one choice of free cards after the other. {@code sent} batches are already out. */
    @Unique
    private StepOutcome advancedNodes$fillCards(ServerLevel level, CraftingCoreBlockEntity cpu, ProcessingStorageBlockEntity.ProcessingApiInfo api,
                                                List<Object> slots, long batches, long sent) {
        boolean full = true;
        for (Object slot : slots) full = full && !((StepSlotAccessor) slot).advancedNodesCards().isEmpty();
        StepOutcome refused = null;
        long before;
        // The choices over loose cards are capped, so after a pass that sent something there can be more.
        do {
            before = sent;
            for (Iterator<?> choices = PerCardDispatch.choices(slots); sent < batches && choices.hasNext(); ) {
                choices.next();
                StepOutcome outcome = sendSteps(level, cpu, api, slots, batches - sent);
                sent += outcome.getSent();
                if (outcome.getLost()) return new StepOutcome(sent, outcome.getReason(), false, true, 0);
                if (refused == null || (outcome.getFull() && !refused.getFull())) refused = outcome;
            }
        } while (sent > before && sent < batches);
        if (sent > 0L) return new StepOutcome(sent, refused != null ? refused.getReason() : null, false, false, 0);
        if (PerCardDispatch.waitsForCard()) return new StepOutcome(0L, null, false, false, PerCardDispatch.BUSY_TICKS);
        return refused != null ? refused : new StepOutcome(0L, null, full, false, 0);
    }

    /** The machines sorted by card priority: with Distributed off, idle ones first within each. */
    @WrapOperation(
        method = "invokeBatches$common",
        at = @At(value = "INVOKE", target = "Lkotlin/collections/CollectionsKt;sortedWith(Ljava/lang/Iterable;Ljava/util/Comparator;)Ljava/util/List;")
    )
    private List<Object> advancedNodes$idleFirst(Iterable<Object> machines, Comparator<Object> byPriority, Operation<List<Object>> original) {
        return AnDispatch.order(original.call(machines, byPriority));
    }
}
