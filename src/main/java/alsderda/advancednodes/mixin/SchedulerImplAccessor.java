package alsderda.advancednodes.mixin;

import damien.nodeworks.script.SchedulerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** The jobs Nodeworks' scheduler is waiting on, for the machines they keep busy. */
@Mixin(value = SchedulerImpl.class, remap = false)
public interface SchedulerImplAccessor {
    @Accessor("pendingJobs")
    List<SchedulerImpl.PendingJob> advancedNodesPendingJobs();
}
