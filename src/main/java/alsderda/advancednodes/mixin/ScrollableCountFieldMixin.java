package alsderda.advancednodes.mixin;

import damien.nodeworks.screen.widget.ScrollableCountField;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** A big step up from 1 lands on the round number: 1 to 64 with Ctrl and 1 to 10 with Shift, not 65 and 11. */
@Mixin(ScrollableCountField.class)
public abstract class ScrollableCountFieldMixin {
    @Shadow
    public abstract int getCurrentValue();

    @ModifyArg(method = "mouseScrolled", at = @At(value = "INVOKE",
        target = "Ldamien/nodeworks/screen/widget/ScrollableCountField;setCurrentValue(I)V"))
    private int advancedNodes$roundFirstStep(int next) {
        return getCurrentValue() == 1 && next > 2 ? next - 1 : next;
    }
}
