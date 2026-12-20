package alsderda.advancednodes.mixin;

import alsderda.advancednodes.policy.AnDispatch;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import damien.nodeworks.block.entity.CraftingCoreBlockEntity;
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity;
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity;
import damien.nodeworks.script.BufferKey;
import damien.nodeworks.script.RecipeIngredient;
import damien.nodeworks.script.cpu.BankWait;
import damien.nodeworks.script.cpu.BlockProcessingHandler;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Comparator;
import java.util.List;

/**
 * Brackets each Handler call with {@link AnDispatch}, so the machine bank knows whether
 * the call fills one machine at a time, and puts idle machines first in such a call.
 */
@Mixin(value = BlockProcessingHandler.class, remap = false)
public abstract class BlockProcessingHandlerMixin {

    @Inject(method = "invokeBatches$common", at = @At("HEAD"))
    private void advancedNodes$begin(CraftingCoreBlockEntity cpu, ServerLevel level, ProcessingStorageBlockEntity.ProcessingApiInfo api,
                                     ProcessingHandlerBlockEntity handler, long maxBatches, int opId, List<RecipeIngredient> inputs,
                                     List<BufferKey.Key> channelKeys, BankWait bankWait,
                                     CallbackInfoReturnable<BlockProcessingHandler.BatchInvoke> cir) {
        AnDispatch.begin(handler);
    }

    @Inject(method = "invokeBatches$common", at = @At("RETURN"))
    private void advancedNodes$end(CraftingCoreBlockEntity cpu, ServerLevel level, ProcessingStorageBlockEntity.ProcessingApiInfo api,
                                   ProcessingHandlerBlockEntity handler, long maxBatches, int opId, List<RecipeIngredient> inputs,
                                   List<BufferKey.Key> channelKeys, BankWait bankWait,
                                   CallbackInfoReturnable<BlockProcessingHandler.BatchInvoke> cir) {
        AnDispatch.end();
    }

    /** The machines sorted by card priority: in a fill-first call, idle ones first within each. */
    @WrapOperation(
        method = "invokeBatches$common",
        at = @At(value = "INVOKE", target = "Lkotlin/collections/CollectionsKt;sortedWith(Ljava/lang/Iterable;Ljava/util/Comparator;)Ljava/util/List;")
    )
    private List<Object> advancedNodes$idleFirst(Iterable<Object> machines, Comparator<Object> byPriority, Operation<List<Object>> original) {
        return AnDispatch.order(original.call(machines, byPriority));
    }
}
