package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity;
import damien.nodeworks.network.NetworkSnapshot;
import damien.nodeworks.screen.ProcessingHandlerServerLogic;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A set an Advanced Handler holds by its tag shows the tag in the claim label. */
@Mixin(value = ProcessingHandlerServerLogic.class, remap = false)
public abstract class ProcessingHandlerServerLogicMixin {

    @ModifyReturnValue(method = "claimedBy", at = @At("RETURN"))
    private String advancedNodes$claimNote(String label, ServerLevel level, ProcessingHandlerBlockEntity self, String apiName, NetworkSnapshot snapshot) {
        return AnHooks.claimLabel(level, snapshot.getNetworkId(), apiName, label);
    }
}
