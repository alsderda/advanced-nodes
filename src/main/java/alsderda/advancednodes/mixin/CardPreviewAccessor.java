package alsderda.advancednodes.mixin;

import damien.nodeworks.render.CardPlacementPreviewRenderer;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The colour of each kind of card in the preview of where it goes, so add-on cards get one too. */
@Mixin(value = CardPlacementPreviewRenderer.class, remap = false)
public interface CardPreviewAccessor {
    @Accessor("CARD_COLORS")
    static Map<String, Integer> advancedNodes$cardColors() {
        throw new AssertionError();
    }
}
