package alsderda.advancednodes.mixin;

import alsderda.advancednodes.tool.ToolMining;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Tall plants drop before they are destroyed, with what the player holds, so {@link ServerPlayerGameModeMixin} misses them. */
@Mixin(value = Block.class, remap = false)
public abstract class BlockMixin {

    @ModifyVariable(
        method = "dropResources(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/item/ItemStack;)V",
        at = @At("HEAD"), argsOnly = true
    )
    private static ItemStack advancedNodes$pickUp(ItemStack tool, BlockState state, Level level, BlockPos pos, BlockEntity blockEntity, Entity breaker) {
        return ToolMining.harvester(tool, state, level, pos, blockEntity, breaker);
    }
}
