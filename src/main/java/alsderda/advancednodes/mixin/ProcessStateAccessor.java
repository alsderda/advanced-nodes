package alsderda.advancednodes.mixin;

import damien.nodeworks.script.CraftingHelper;
import damien.nodeworks.script.ProcessingJob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The job a Crafting CPU waits on for one processing step. */
@Mixin(targets = "damien.nodeworks.script.cpu.CpuOpExecutor$ProcessState", remap = false)
public interface ProcessStateAccessor {
    @Accessor("pending")
    CraftingHelper.PendingHandlerJob advancedNodesPending();

    @Accessor("processingJob")
    ProcessingJob advancedNodesJob();
}
