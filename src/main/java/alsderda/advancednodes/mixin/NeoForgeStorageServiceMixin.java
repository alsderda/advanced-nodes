package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import alsderda.advancednodes.star.StarPos;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import damien.nodeworks.platform.FluidStorageHandle;
import damien.nodeworks.platform.ItemStorageHandle;
import damien.nodeworks.platform.NeoForgeStorageService;
import damien.nodeworks.platform.SlottedItemStorageHandle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Lets the network into a Micro Star Storage, which has no inventory or tank that blocks next to it can see. */
@Mixin(value = NeoForgeStorageService.class, remap = false)
public abstract class NeoForgeStorageServiceMixin {

    @ModifyReturnValue(method = "getItemStorage", at = @At("RETURN"))
    private ItemStorageHandle advancedNodes$star(ItemStorageHandle found, ServerLevel level, BlockPos pos, Direction face) {
        return pos instanceof StarPos star ? AnHooks.starItems(level, star) : found;
    }

    @ModifyReturnValue(method = "getSlottedStorage", at = @At("RETURN"))
    private SlottedItemStorageHandle advancedNodes$starSlots(SlottedItemStorageHandle found, ServerLevel level, BlockPos pos, Direction face) {
        return pos instanceof StarPos star ? AnHooks.starSlots(level, star) : found;
    }

    @ModifyReturnValue(method = "getFluidStorage", at = @At("RETURN"))
    private FluidStorageHandle advancedNodes$starFluids(FluidStorageHandle found, ServerLevel level, BlockPos pos, Direction face) {
        return pos instanceof StarPos star ? AnHooks.starFluids(level, star) : found;
    }
}
