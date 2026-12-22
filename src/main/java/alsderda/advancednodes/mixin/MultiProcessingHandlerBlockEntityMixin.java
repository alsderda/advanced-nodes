package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import alsderda.advancednodes.bridge.AdvancedStateHolder;
import damien.nodeworks.block.entity.MultiProcessingHandlerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Nodeworks' Multi-Processing Handler block entity, built by the Advanced Handler block,
 * becomes the Advanced Multi-Processing Handler: it takes Advanced Nodes' block entity
 * type (so it saves and reloads as one), keeps an
 * {@link alsderda.advancednodes.handler.AdvancedHandler} for its Tags mode and Distributed
 * settings, and answers Nodeworks' binding questions from it. Nodeworks' own Handlers are
 * left alone: every hook checks the type first.
 */
@Mixin(value = MultiProcessingHandlerBlockEntity.class, remap = false)
public abstract class MultiProcessingHandlerBlockEntityMixin implements AdvancedStateHolder {

    @Shadow
    private Boolean legacyTagMode;
    @Shadow
    private String legacyRecipeTag;
    @Shadow
    private Boolean legacyDistributed;

    @Unique
    private Object advancedNodes$state;

    @Override
    public Object getAdvancedNodesState() {
        return advancedNodes$state;
    }

    @Override
    public void setAdvancedNodesState(Object state) {
        advancedNodes$state = state;
    }

    @ModifyArg(
        method = "<init>",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/block/entity/ProcessingHandlerBlockEntity;<init>(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"),
        index = 0
    )
    private static BlockEntityType<?> advancedNodes$type(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        return AnHooks.handlerType(type, state);
    }

    @Inject(method = "boundSetNames", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$boundSetNames(CallbackInfoReturnable<List<String>> cir) {
        List<String> names = AnHooks.boundSetNames((MultiProcessingHandlerBlockEntity) (Object) this);
        if (names != null) cir.setReturnValue(names);
    }

    @Inject(method = "handles", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$handles(String apiName, CallbackInfoReturnable<Boolean> cir) {
        Boolean handles = AnHooks.handles((MultiProcessingHandlerBlockEntity) (Object) this, apiName);
        if (handles != null) cir.setReturnValue(handles);
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"))
    private void advancedNodes$save(ValueOutput output, CallbackInfo ci) {
        AnHooks.saveHandler((MultiProcessingHandlerBlockEntity) (Object) this, output);
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void advancedNodes$load(ValueInput input, CallbackInfo ci) {
        if (AnHooks.loadHandler((MultiProcessingHandlerBlockEntity) (Object) this, input)) {
            // Nodeworks reads the same keys into fields of its own: on this block they are ours.
            legacyTagMode = null;
            legacyRecipeTag = null;
            legacyDistributed = null;
        }
    }
}
