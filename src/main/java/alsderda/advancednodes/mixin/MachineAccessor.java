package alsderda.advancednodes.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** One machine group of a Nodeworks Handler call: its card slots and top card priority. */
@Mixin(targets = "damien.nodeworks.script.cpu.BlockProcessingHandler$Machine", remap = false)
public interface MachineAccessor {
    @Accessor("slots")
    List<Object> advancedNodesSlots();

    @Accessor("topPriority")
    int advancedNodesTopPriority();
}
