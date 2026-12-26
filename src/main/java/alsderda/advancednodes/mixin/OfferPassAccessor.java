package alsderda.advancednodes.mixin;

import damien.nodeworks.platform.OfferPass;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = OfferPass.class, remap = false)
public interface OfferPassAccessor {
    @Accessor("unfinished")
    void advancedNodesSetUnfinished(boolean unfinished);
}
