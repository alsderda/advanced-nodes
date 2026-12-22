package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import damien.nodeworks.block.entity.InstructionStorageBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Nodeworks' Instruction Storage block entity, built by the Advanced Instruction Storage
 * block, takes Advanced Nodes' block entity type, so it saves and reloads as Advanced while
 * Nodeworks still sees its own class. The Advanced Terminal writes crafting recipes into it.
 */
@Mixin(value = InstructionStorageBlockEntity.class, remap = false)
public abstract class InstructionStorageBlockEntityMixin {

    @ModifyArg(
        method = "<init>",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/BlockEntity;<init>(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"),
        index = 0
    )
    private static BlockEntityType<?> advancedNodes$type(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        return AnHooks.instructionStorageType(type, state);
    }
}
