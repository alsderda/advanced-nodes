package alsderda.advancednodes.mixin;

import net.minecraft.world.Container;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;

/** Shift-clicking a stack of add-on cards would make all of them the template and leave none to program. */
@Mixin(targets = "damien.nodeworks.screen.CardProgrammerMenu$TemplateSlot", remap = false)
public abstract class CardProgrammerSlotMixin extends Slot {

    private CardProgrammerSlotMixin(Container container, int slot, int x, int y) {
        super(container, slot, x, y);
    }

    @Override
    public int getMaxStackSize() {
        return 1;
    }
}
