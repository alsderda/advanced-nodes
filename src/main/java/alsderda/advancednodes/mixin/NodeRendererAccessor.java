package alsderda.advancednodes.mixin;

import damien.nodeworks.render.NodeRenderer;
import java.util.Map;
import kotlin.Triple;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The colour of each kind of card on a Node, so add-on cards get one too. */
@Mixin(value = NodeRenderer.class, remap = false)
public interface NodeRendererAccessor {
    @Accessor("CARD_COLORS")
    static Map<String, Triple<Integer, Integer, Integer>> advancedNodes$cardColors() {
        throw new AssertionError();
    }
}
