package alsderda.advancednodes.mixin;

import damien.nodeworks.screen.InventoryTerminalMenu;
import damien.nodeworks.screen.InventoryTerminalNetworkSource;
import damien.nodeworks.network.NetworkSnapshot;
import damien.nodeworks.script.NetworkInventoryCache;
import kotlin.jvm.functions.Function0;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/** Where an Inventory Terminal menu's network is, which Handheld opened it, and how it fills its crafting grid. */
@Mixin(value = InventoryTerminalMenu.class, remap = false)
public interface InventoryTerminalMenuAccessor {
    @Accessor("source")
    InventoryTerminalNetworkSource advancedNodesSource();

    @Accessor("crystalHolderProvider")
    @Nullable Function0<ItemStack> advancedNodesHolder();

    @Accessor("serverLevel")
    @Nullable ServerLevel advancedNodesLevel();

    @Accessor("snapshot")
    @Nullable NetworkSnapshot advancedNodesSnapshot();

    @Accessor("cache")
    @Nullable NetworkInventoryCache advancedNodesCache();

    @Accessor("needsImmediateSync")
    void advancedNodesSyncNow(boolean now);

    /** While on, changes of the slots are neither synced nor looked at. */
    @Accessor("suppressSlotsChanged")
    void advancedNodesSuppress(boolean on);

    /** Whether the player's inventory has room for all of a stack. */
    @Invoker("canFitFully")
    boolean advancedNodesFits(ItemStack stack);

    @Invoker("resolveRecipeIngredients")
    List<Ingredient> advancedNodesIngredients(@Nullable Identifier recipe);

    /** The ids an unclaimed ingredient takes besides [shown]. Marks that ingredient as claimed. */
    @Invoker("pickCandidatesFor")
    List<String> advancedNodesCandidates(String shown, List<Ingredient> ingredients, boolean[] claimed);

    /** How many of an item the terminal's channel holds, whatever data they have. */
    @Invoker("cachedCount")
    long advancedNodesCount(NetworkInventoryCache cache, String item);

    /** How many of exactly this variant of an item the terminal's channel holds. */
    @Invoker("variantCount")
    long advancedNodesCount(@Nullable NetworkInventoryCache cache, ServerLevel level, NetworkSnapshot snapshot, String item, DataComponentPatch data);

    @Invoker("extractRealStacks")
    List<ItemStack> advancedNodesExtract(ServerLevel level, NetworkSnapshot snapshot, @Nullable NetworkInventoryCache cache, String item, long max,
                                         @Nullable DataComponentPatch data, boolean settle);
}
