package alsderda.advancednodes.mixin;

import alsderda.advancednodes.AnHooks;
import com.llamalad7.mixinextras.sugar.Local;
import kotlin.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

/** A job knows where it waits for its results only by position, from a script's card or from before a restart. */
@Mixin(targets = "damien.nodeworks.script.ProcessingJob$Companion", remap = false)
public abstract class ProcessingJobCompanionMixin {

    @ModifyVariable(method = "targetGetters", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private List<Pair<BlockPos, Direction>> advancedNodes$stars(List<Pair<BlockPos, Direction>> targets,
                                                                @Local(argsOnly = true) ServerLevel level,
                                                                @Local(argsOnly = true) ResourceKey<Level> dimension) {
        return AnHooks.starTargets(level, dimension, targets);
    }
}
