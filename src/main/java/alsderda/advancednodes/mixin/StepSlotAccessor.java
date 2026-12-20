package alsderda.advancednodes.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** One input slot of a Nodeworks Handler call: the cards it can go to. */
@Mixin(targets = "damien.nodeworks.script.cpu.BlockProcessingHandler$StepSlot", remap = false)
public interface StepSlotAccessor {
    @Accessor("cards")
    List<Object> advancedNodesCards();
}
