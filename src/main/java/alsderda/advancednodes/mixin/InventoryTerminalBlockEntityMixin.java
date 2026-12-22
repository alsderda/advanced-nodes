package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import damien.nodeworks.block.entity.InventoryTerminalBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** As {@link InstructionStorageBlockEntityMixin}, for the Advanced Terminal. */
@Mixin(value = InventoryTerminalBlockEntity.class, remap = false)
public abstract class InventoryTerminalBlockEntityMixin {

    @ModifyArg(
        method = "<init>",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/BlockEntity;<init>(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"),
        index = 0
    )
    private static BlockEntityType<?> advancedNodes$type(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        return AnHooks.terminalType(type, state);
    }
}
