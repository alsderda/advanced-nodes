package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import damien.nodeworks.block.entity.MultiProcessingHandlerBlockEntity;
import damien.nodeworks.item.DiagnosticToolItem;
import damien.nodeworks.network.Connectable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** The Diagnostic Tool on an Advanced Handler in Tags mode names the tag and lists the
 *  sets it resolved to, and one on an Advanced Storage Meter names the fluid it watches. */
@Mixin(value = DiagnosticToolItem.class, remap = false)
public abstract class DiagnosticToolItemMixin {

    @Inject(method = "useOn", at = @At("HEAD"))
    private void advancedNodes$reset(UseOnContext context, CallbackInfoReturnable<InteractionResult> cir) {
        AnHooks.diagnosticReset();
    }

    @WrapOperation(
        method = "useOn",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/block/entity/MultiProcessingHandlerBlockEntity;boundSetNames()Ljava/util/List;")
    )
    private List<String> advancedNodes$names(MultiProcessingHandlerBlockEntity entity, Operation<List<String>> original) {
        return AnHooks.diagnosticNames(entity, original.call(entity));
    }

    @ModifyExpressionValue(method = "useOn", require = 4, at = @At(value = "INVOKE", target = "Ldamien/nodeworks/network/NodeConnectionHelper;getConnectable(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Ldamien/nodeworks/network/Connectable;"))
    private Connectable advancedNodes$entity(Connectable entity) {
        AnHooks.diagnosticMeter(entity);
        return entity;
    }

    @ModifyArg(method = "useOn", require = 75, at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
    private Object advancedNodes$line(Object detail) {
        return AnHooks.diagnosticDetail(detail);
    }
}
