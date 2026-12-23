package alsderda.advancednodes.bridge;

import net.minecraft.world.item.ItemStackTemplate;
import org.jspecify.annotations.Nullable;

/** On every CPU plan. Only one that a block or card of ours ordered has it. */
public interface OrderedItem {
    /** What was asked for, with its data. The plan itself only names the item. */
    @Nullable ItemStackTemplate getAdvancedNodesOrdered();

    void setAdvancedNodesOrdered(@Nullable ItemStackTemplate item);
}
