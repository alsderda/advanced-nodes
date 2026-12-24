package alsderda.advancednodes.mixin;

import damien.nodeworks.screen.DiagnosticScreen;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The colour of each kind of card in the Diagnostic Tool, so add-on cards get one too. */
@Mixin(value = DiagnosticScreen.class, remap = false)
public interface DiagnosticScreenAccessor {
    @Accessor("CARD_COLORS")
    static Map<String, Integer> advancedNodes$cardColors() {
        throw new AssertionError();
    }
}
