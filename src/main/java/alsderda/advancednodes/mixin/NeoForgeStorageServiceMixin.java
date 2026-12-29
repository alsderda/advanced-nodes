package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import damien.nodeworks.platform.FluidStorageHandle;
import damien.nodeworks.platform.ItemStorageHandle;
import damien.nodeworks.platform.NeoForgeStorageService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Lets Nodeworks into a Micro Star Storage, which has no inventory or tank other mods can see. Only asked where there
 *  is none, so other blocks are looked up as before. */
@Mixin(value = NeoForgeStorageService.class, remap = false)
public abstract class NeoForgeStorageServiceMixin {

    @ModifyReturnValue(method = "getItemStorage", at = @At("RETURN"))
    private ItemStorageHandle advancedNodes$star(ItemStorageHandle found, ServerLevel level, BlockPos pos, Direction face) {
        return found != null ? found : AnHooks.starItems(level, pos);
    }

    @ModifyReturnValue(method = "getFluidStorage", at = @At("RETURN"))
    private FluidStorageHandle advancedNodes$starFluids(FluidStorageHandle found, ServerLevel level, BlockPos pos, Direction face) {
        return found != null ? found : AnHooks.starFluids(level, pos);
    }
}
