package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import damien.nodeworks.block.MultiProcessingHandlerBlock;
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The Advanced Handler block (a Nodeworks Multi-Processing Handler block registered by
 *  Advanced Nodes) opens the Advanced screen. */
@Mixin(value = MultiProcessingHandlerBlock.class, remap = false)
public abstract class MultiProcessingHandlerBlockMixin {

    @Inject(method = "openMenu", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$openMenu(ServerLevel level, ServerPlayer player, ProcessingHandlerBlockEntity entity, CallbackInfo ci) {
        if (AnHooks.openHandlerMenu((Block) (Object) this, level, player, entity)) ci.cancel();
    }
}
