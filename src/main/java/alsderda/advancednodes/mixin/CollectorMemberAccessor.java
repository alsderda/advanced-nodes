package alsderda.advancednodes.mixin;

import damien.nodeworks.script.ProcessingJob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A job waiting for the outputs of a block. */
@Mixin(targets = "damien.nodeworks.script.OutputCollector$Member", remap = false)
public interface CollectorMemberAccessor {
    @Accessor("job")
    ProcessingJob advancedNodesJob();
}
