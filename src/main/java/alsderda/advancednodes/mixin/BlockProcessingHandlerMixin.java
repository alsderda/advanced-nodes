package alsderda.advancednodes.mixin;

import alsderda.advancednodes.policy.AnDispatch;
import alsderda.advancednodes.policy.PerCardDispatch;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import damien.nodeworks.block.entity.CraftingCoreBlockEntity;
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity;
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity;
import damien.nodeworks.network.NetworkSnapshot;
import damien.nodeworks.script.BufferKey;
import damien.nodeworks.script.RecipeIngredient;
import damien.nodeworks.script.cpu.BankWait;
import damien.nodeworks.script.cpu.BlockProcessingHandler;
import damien.nodeworks.script.cpu.StepOutcome;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

/**
 * Brackets each Handler call with {@link AnDispatch}, so the machine bank knows whether
 * the call fills one machine at a time, and puts idle machines first with Distributed off.
 * With Parallel per input card, {@link PerCardDispatch} picks the cards instead and the
 * call waits while another recipe is on every card it could use.
 */
@Mixin(value = BlockProcessingHandler.class, remap = false)
public abstract class BlockProcessingHandlerMixin {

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
    }

    @Inject(method = "invokeBatches$common", at = @At("RETURN"))
    private void advancedNodes$end(CraftingCoreBlockEntity cpu, ServerLevel level, ProcessingStorageBlockEntity.ProcessingApiInfo api,
                                   ProcessingHandlerBlockEntity handler, long maxBatches, int opId, List<RecipeIngredient> inputs,
                                   List<BufferKey.Key> channelKeys, BankWait bankWait,
                                   CallbackInfoReturnable<BlockProcessingHandler.BatchInvoke> cir) {
        BlockProcessingHandler.BatchInvoke sent = cir.getReturnValue();
        if (sent != null && sent.getResult() instanceof BlockProcessingHandler.InvokeResult.InProgress running) {
            PerCardDispatch.claim(cpu, opId, running.getPending());
        }
        PerCardDispatch.end();
        AnDispatch.end();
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

    /** Per input card, or not in batches: no machine bank, so Nodeworks goes on to the pooled send below. */
    @WrapOperation(
        method = "invokeBatches$common",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/script/cpu/BlockProcessingHandler;machineGroups(Ljava/util/List;)Ljava/util/List;")
    )
    private List<Object> advancedNodes$noBank(BlockProcessingHandler self, List<Object> slots, Operation<List<Object>> original) {
        return PerCardDispatch.active() || !AnDispatch.inBatches() ? List.of() : original.call(self, slots);
    }

    /** Per input card: the pooled send, over one choice of cards at a time until one takes a batch. */
    @WrapOperation(
        method = "invokeBatches$common",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/script/cpu/BlockProcessingHandler;sendSteps(Lnet/minecraft/server/level/ServerLevel;Ldamien/nodeworks/block/entity/CraftingCoreBlockEntity;Ldamien/nodeworks/block/entity/ProcessingStorageBlockEntity$ProcessingApiInfo;Ljava/util/List;J)Ldamien/nodeworks/script/cpu/StepOutcome;")
    )
    private StepOutcome advancedNodes$sendPerCard(BlockProcessingHandler self, ServerLevel level, CraftingCoreBlockEntity cpu,
                                                  ProcessingStorageBlockEntity.ProcessingApiInfo api, List<Object> slots, long batches,
                                                  Operation<StepOutcome> original) {
        // A recipe without inputs has no card to go to.
        if (!PerCardDispatch.active() || slots.isEmpty()) return original.call(self, level, cpu, api, slots, batches);
        boolean full = true;
        for (Object slot : slots) full = full && !((StepSlotAccessor) slot).advancedNodesCards().isEmpty();
        StepOutcome refused = null;
        for (Iterator<?> choices = PerCardDispatch.choices(slots); choices.hasNext(); ) {
            choices.next();
            StepOutcome outcome = original.call(self, level, cpu, api, slots, batches);
            if (outcome.getSent() > 0L || outcome.getLost()) return outcome;
            if (refused == null || (outcome.getFull() && !refused.getFull())) refused = outcome;
        }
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
