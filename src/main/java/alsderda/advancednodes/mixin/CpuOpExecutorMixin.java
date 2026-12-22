package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import damien.nodeworks.script.cpu.CpuOpExecutor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A Crafting Card's handler is in no block, the CPU gets it from the position it is registered under. */
@Mixin(value = CpuOpExecutor.class, remap = false)
public abstract class CpuOpExecutorMixin {

    @WrapOperation(
        method = {"executeProcess", "exclusiveHandlerFor"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"),
        require = 2
    )
    private BlockEntity advancedNodes$cardHandler(ServerLevel level, BlockPos pos, Operation<BlockEntity> original) {
        BlockEntity card = AnHooks.handlerAt(pos);
        return card != null ? card : original.call(level, pos);
    }
}
