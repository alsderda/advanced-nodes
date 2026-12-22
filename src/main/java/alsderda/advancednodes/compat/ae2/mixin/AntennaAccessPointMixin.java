package alsderda.advancednodes.compat.ae2.mixin;

import alsderda.advancednodes.antenna.AdvancedAntenna;
import alsderda.advancednodes.compat.ae2.AntennaGrid;
import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.util.AECableType;
import appeng.api.util.DimensionalBlockPos;
import damien.nodeworks.block.entity.BroadcastAntennaBlockEntity;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * Other mods find the AE2 network of a linked item by asking the block entity at the linked
 * position whether it is one of these two. Only applied when AE2 is installed. An ordinary
 * Broadcast Antenna answers like an access point that is connected to nothing.
 */
@Mixin(value = BroadcastAntennaBlockEntity.class, remap = false)
public abstract class AntennaAccessPointMixin implements IWirelessAccessPoint, IInWorldGridNodeHost {

    @Unique
    private AntennaGrid advancedNodes$grid;

    @Unique
    @Nullable
    private AntennaGrid advancedNodes$grid() {
        BroadcastAntennaBlockEntity self = (BroadcastAntennaBlockEntity) (Object) this;
        if (!(self.getLevel() instanceof ServerLevel) || !AdvancedAntenna.INSTANCE.isAdvanced(self)) return null;
        if (advancedNodes$grid == null) advancedNodes$grid = new AntennaGrid(self);
        return advancedNodes$grid;
    }

    @Override
    public DimensionalBlockPos getLocation() {
        return new DimensionalBlockPos((BroadcastAntennaBlockEntity) (Object) this);
    }

    @Override
    public double getRange() {
        return ((BroadcastAntennaBlockEntity) (Object) this).getEffectiveRange();
    }

    @Override
    public boolean isActive() {
        AntennaGrid grid = advancedNodes$grid();
        return grid != null && grid.isActive();
    }

    @Override
    @Nullable
    public IGrid getGrid() {
        AntennaGrid grid = advancedNodes$grid();
        return grid != null && grid.isActive() ? grid : null;
    }

    @Override
    @Nullable
    public IGridNode getActionableNode() {
        AntennaGrid grid = advancedNodes$grid();
        return grid == null ? null : grid.getNode();
    }

    /** No side takes a cable. */
    @Override
    @Nullable
    public IGridNode getGridNode(@Nullable Direction side) {
        return side == null ? getActionableNode() : null;
    }

    @Override
    public AECableType getCableConnectionType(Direction side) {
        return AECableType.NONE;
    }
}
