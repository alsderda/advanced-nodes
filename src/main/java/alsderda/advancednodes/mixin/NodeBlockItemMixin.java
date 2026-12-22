package alsderda.advancednodes.mixin;

import alsderda.advancednodes.item.BlockPlacing;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import damien.nodeworks.block.NodeBlock;
import damien.nodeworks.block.PipeBlock;
import damien.nodeworks.item.NodeBlockItem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;

/** A Node put into a Pipe gives the Pipe back, also when a protection mod undoes it. So it is asked first. */
@Mixin(value = NodeBlockItem.class)
public abstract class NodeBlockItemMixin extends BlockItem {

    private NodeBlockItemMixin(Block block, Properties properties) {
        super(block, properties);
    }

    @WrapMethod(method = "useOn")
    private InteractionResult advancedNodes$askFirst(UseOnContext context, Operation<InteractionResult> original) {
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        if (!(context.getLevel() instanceof ServerLevel level) || player == null || player.isShiftKeyDown() ||
            !(level.getBlockState(pos).getBlock() instanceof PipeBlock)) return original.call(context);
        BlockState node = NodeBlock.Companion.rebuildState(level, pos, getBlock().defaultBlockState());
        if (BlockPlacing.refused(level, pos, context.getClickedFace(), player, node)) return InteractionResult.FAIL;
        return BlockPlacing.asked(level, () -> original.call(context));
    }
}
