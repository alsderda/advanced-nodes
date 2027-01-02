package alsderda.advancednodes.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** One output a Nodeworks job waits for, and how much of it is still to come. */
@Mixin(targets = "damien.nodeworks.script.ProcessingJob$OutputState", remap = false)
public interface OutputStateAccessor {
    @Accessor("itemId")
    String advancedNodesItemId();

    @Accessor("componentsHash")
    String advancedNodesComponentsHash();

    @Accessor("amount")
    long advancedNodesAmount();

    @Accessor("amount")
    void advancedNodesSetAmount(long amount);
}
