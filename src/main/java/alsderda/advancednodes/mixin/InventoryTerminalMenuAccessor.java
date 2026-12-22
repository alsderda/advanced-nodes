package alsderda.advancednodes.mixin;

import damien.nodeworks.screen.InventoryTerminalMenu;
import damien.nodeworks.screen.InventoryTerminalNetworkSource;
import kotlin.jvm.functions.Function0;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Where an Inventory Terminal menu's network is, and which Handheld opened it. */
@Mixin(value = InventoryTerminalMenu.class, remap = false)
public interface InventoryTerminalMenuAccessor {
    @Accessor("source")
    InventoryTerminalNetworkSource advancedNodesSource();

    @Accessor("crystalHolderProvider")
    Function0<ItemStack> advancedNodesHolder();
}
