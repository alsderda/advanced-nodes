package alsderda.advancednodes.mixin;

import damien.nodeworks.block.entity.MultiProcessingHandlerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.LinkedHashSet;

/** The ticked recipes of a Handler. {@code boundSetNames} leaves them out in Tags mode. */
@Mixin(value = MultiProcessingHandlerBlockEntity.class, remap = false)
public interface MultiProcessingHandlerAccessor {
    @Accessor("boundSets")
    LinkedHashSet<String> advancedNodesBoundSets();
}
