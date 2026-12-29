package alsderda.advancednodes.star;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Tells when a block next to it changed. In Java, because Building Gadgets asks for the shape without a random, and
 * Kotlin would refuse the null.
 */
public abstract class NeighborAwareBlock extends BaseEntityBlock {
    protected NeighborAwareBlock(Properties properties) {
        super(properties);
    }

    protected abstract void neighborUpdated(ServerLevel level, BlockPos pos);

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction side,
                                     BlockPos neighborPos, BlockState neighbor, RandomSource random) {
        if (level instanceof ServerLevel server) neighborUpdated(server, pos);
        return super.updateShape(state, level, ticks, pos, side, neighborPos, neighbor, random);
    }
}
