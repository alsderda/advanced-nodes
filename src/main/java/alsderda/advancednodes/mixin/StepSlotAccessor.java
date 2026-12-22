package alsderda.advancednodes.mixin;

import damien.nodeworks.script.BufferKey;
import damien.nodeworks.script.RecipeIngredient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** One input slot of a Nodeworks Handler call: what it sends and the cards it can go to. */
@Mixin(targets = "damien.nodeworks.script.cpu.BlockProcessingHandler$StepSlot", remap = false)
public interface StepSlotAccessor {
    @Accessor("cards")
    List<Object> advancedNodesCards();

    /** Slots are built for one call, so narrowing one changes nothing else. */
    @Mutable
    @Accessor("cards")
    void advancedNodesSetCards(List<?> cards);

    @Accessor("key")
    BufferKey.Key advancedNodesKey();

    @Accessor("ingredient")
    RecipeIngredient advancedNodesIngredient();

    @Accessor("perBatch")
    long advancedNodesPerBatch();
}
