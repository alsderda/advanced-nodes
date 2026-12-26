package alsderda.advancednodes.mixin;

import alsderda.advancednodes.config.AnServerConfig;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import damien.nodeworks.config.NodeworksServerConfig;
import damien.nodeworks.script.ServerSafetySettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Nodeworks replaces all its limits when its config is loaded or reloaded. The ones in our own config are kept. */
@Mixin(value = NodeworksServerConfig.class, remap = false)
public abstract class NodeworksServerConfigMixin {

    @ModifyReturnValue(method = "snapshot", at = @At("RETURN"))
    private ServerSafetySettings advancedNodes$limits(ServerSafetySettings settings) {
        return AnServerConfig.applyTo(settings);
    }
}
