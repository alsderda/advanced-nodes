package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import damien.nodeworks.block.entity.BroadcastAntennaBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** As {@link InstructionStorageBlockEntityMixin}, for the Advanced Broadcast Antenna, which also
 *  links other mods' items where Nodeworks pairs a Link Crystal. */
@Mixin(value = BroadcastAntennaBlockEntity.class, remap = false)
public abstract class BroadcastAntennaBlockEntityMixin {

    @ModifyArg(
        method = "<init>",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/entity/BlockEntity;<init>(Lnet/minecraft/world/level/block/entity/BlockEntityType;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"),
        index = 0
    )
    private static BlockEntityType<?> advancedNodes$type(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        return AnHooks.antennaType(type, state);
    }

    @Inject(method = "setItem", at = @At("HEAD"))
    private void advancedNodes$link(int slot, ItemStack stack, CallbackInfo ci) {
        AnHooks.linkToAntenna((BroadcastAntennaBlockEntity) (Object) this, slot, stack);
    }
}
