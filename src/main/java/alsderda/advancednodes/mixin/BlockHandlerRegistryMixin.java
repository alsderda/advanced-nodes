package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity;
import damien.nodeworks.script.cpu.BlockHandlerRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.UUID;

/**
 * Advanced Handlers' tag claims ({@link alsderda.advancednodes.handler.AnTagRegistry}) sit
 * under Nodeworks' name bindings: a lookup that finds no name binding falls back to them,
 * and they follow the same lifecycle (sync, unregister, reset).
 */
@Mixin(value = BlockHandlerRegistry.class, remap = false)
public abstract class BlockHandlerRegistryMixin {

    @Inject(method = "syncFromBE", at = @At("TAIL"))
    private void advancedNodes$sync(ProcessingHandlerBlockEntity handler, CallbackInfo ci) {
        AnHooks.afterRegistrySync(handler);
    }

    @Inject(method = "unregisterByPos", at = @At("TAIL"))
    private void advancedNodes$unregister(GlobalPos pos, CallbackInfo ci) {
        AnHooks.afterUnregister(pos);
    }

    @Inject(method = "reset", at = @At("TAIL"))
    private void advancedNodes$reset(CallbackInfo ci) {
        AnHooks.afterRegistryReset();
    }

    @ModifyReturnValue(method = "find", at = @At("RETURN"))
    private BlockPos advancedNodes$find(BlockPos bound, UUID networkId, String apiName) {
        return bound != null ? bound : AnHooks.findDerived(networkId, apiName);
    }

    @ModifyReturnValue(method = "handlersOnNetwork", at = @At("RETURN"))
    private Map<String, BlockPos> advancedNodes$handlersOnNetwork(Map<String, BlockPos> bound, UUID networkId) {
        return AnHooks.handlersOnNetwork(networkId, bound);
    }
}
