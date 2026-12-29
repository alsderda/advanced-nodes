package alsderda.advancednodes.mixin;

import alsderda.advancednodes.star.StarPos;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import damien.nodeworks.network.CardSnapshot;
import damien.nodeworks.script.CardHandle;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** A job pulls from the position a script's handle names, where only the network finds a Micro Star Storage. Without
 *  one it asks the handle itself. */
@Mixin(value = CardHandle.class, remap = false)
public abstract class CardHandleMixin {

    @Shadow
    @Final
    private CardSnapshot card;

    @ModifyExpressionValue(method = "toLuaTable", at = @At(value = "INVOKE", target = "Ljava/lang/String;valueOf(J)Ljava/lang/String;"))
    private String advancedNodes$noPosition(String pos) {
        return card.getCapability().getAdjacentPos() instanceof StarPos ? "" : pos;
    }
}
