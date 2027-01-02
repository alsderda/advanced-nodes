package alsderda.advancednodes.bridge;

import alsderda.advancednodes.policy.RefillClock;
import damien.nodeworks.block.entity.CraftingCoreBlockEntity;
import damien.nodeworks.platform.ItemStorageHandle;
import damien.nodeworks.resource.Resource;
import damien.nodeworks.resource.ResourceContainer;
import damien.nodeworks.script.BufferKey;
import damien.nodeworks.script.RecipeIngredient;
import kotlin.Pair;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Set;

/** What Advanced Nodes asks of a Nodeworks job that waits for its outputs, mostly for an Interface Handler. */
public interface WaitingJob {
    enum State {
        /** Takes its outputs. */
        LIVE,
        /** Its Crafting CPU is not formed right now. */
        PAUSED,
        /** Its craft was cancelled. */
        CANCELLED,
        /** Done, failed or unloaded. */
        OVER
    }

    CraftingCoreBlockEntity advancedNodesCpu();

    int advancedNodesOpId();

    State advancedNodesState();

    Set<BufferKey.Key> advancedNodesOutputs();

    long advancedNodesRequiredLeft(BufferKey.Key key);

    /** {@code source} only matters to a cancelled job, which never gets anything here. */
    void advancedNodesTake(ItemStack stack, ItemStorageHandle source);

    void advancedNodesTake(Resource resource, long amount, ResourceContainer source);

    void advancedNodesDropTimeLimit();

    /** Whether its time starts over with any output of its machine, see {@link alsderda.advancednodes.policy.SharedTimeout}. */
    void advancedNodesShareTimeout(boolean shared);

    /** Something came out of its machine, maybe for another job. */
    void advancedNodesMachineWorked();

    RefillClock advancedNodesRefillClock();

    /** Whether the job can wait for more of {@code outputs}. One from before a restart doesn't know those that were all in by then. */
    boolean advancedNodesCanExpect(List<RecipeIngredient> outputs);

    /** More batches went into its machines, which make {@code outputs}. */
    void advancedNodesExpect(List<Pair<RecipeIngredient, Long>> outputs);

    /** Has the job fail on the next tick. */
    void advancedNodesEnd();
}
