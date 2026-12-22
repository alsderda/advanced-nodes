package alsderda.advancednodes.mixin;

import damien.nodeworks.script.cpu.BlockHandlerRegistry;
import net.minecraft.core.GlobalPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;
import java.util.UUID;

/** Nodeworks' name bindings alone, without Advanced Nodes' tag claims. */
@Mixin(value = BlockHandlerRegistry.class, remap = false)
public interface BlockHandlerRegistryAccessor {
    /** Static: Nodeworks' registry is a Kotlin object, its state lives in static fields. */
    @Accessor("byNetwork")
    static Map<UUID, Map<String, GlobalPos>> advancedNodesByNetwork() {
        throw new AssertionError();
    }
}
