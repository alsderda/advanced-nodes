package alsderda.advancednodes.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = AbstractContainerScreen.class, remap = false)
public interface ContainerHeightAccessor {
    @Mutable @Accessor("imageHeight") void advancedNodesHeight(int height);
}
