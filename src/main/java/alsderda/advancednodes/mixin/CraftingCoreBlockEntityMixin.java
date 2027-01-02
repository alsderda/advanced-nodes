package alsderda.advancednodes.mixin;

import alsderda.advancednodes.bridge.CardClaimsHolder;
import alsderda.advancednodes.bridge.SharedTimeoutHolder;
import alsderda.advancednodes.policy.CardClaims;
import alsderda.advancednodes.policy.SharedTimeout;
import damien.nodeworks.block.entity.CraftingCoreBlockEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashSet;
import java.util.Set;

/**
 * The input cards a Crafting CPU's jobs are on ({@link CardClaims.OfCpu}) and which of them have a
 * {@link SharedTimeout} follow Nodeworks'
 * resume record of each job: saved with it, taken again on load and gone with it.
 */
@Mixin(value = CraftingCoreBlockEntity.class, remap = false)
public abstract class CraftingCoreBlockEntityMixin implements CardClaimsHolder, SharedTimeoutHolder {

    @Unique
    private static final String ADVANCED_NODES$SHARED_TIMEOUT = "advancedNodesSharedTimeout";

    @Unique
    private final Set<Integer> advancedNodes$sharedTimeouts = new HashSet<>();

    @Unique
    private Object advancedNodes$cardClaims;

    @Override
    public Object getAdvancedNodesCardClaims() {
        return advancedNodes$cardClaims;
    }

    @Override
    public void setAdvancedNodesCardClaims(Object claims) {
        advancedNodes$cardClaims = claims;
    }

    @Override
    public boolean advancedNodesHasSharedTimeout(int opId) {
        return advancedNodes$sharedTimeouts.contains(opId);
    }

    @Override
    public void advancedNodesSetSharedTimeout(int opId, boolean shared) {
        if (shared ? advancedNodes$sharedTimeouts.add(opId) : advancedNodes$sharedTimeouts.remove(opId)) advancedNodes$self().setChanged();
    }

    @Unique
    private CraftingCoreBlockEntity advancedNodes$self() {
        return (CraftingCoreBlockEntity) (Object) this;
    }

    @Inject(method = "clearOpResume", at = @At("HEAD"))
    private void advancedNodes$clear(int opId, CallbackInfo ci) {
        CardClaims.of(advancedNodes$self()).clear(opId);
        advancedNodes$sharedTimeouts.remove(opId);
    }

    @Inject(method = "clearOpState", at = @At("HEAD"))
    private void advancedNodes$clearAll(CallbackInfo ci) {
        CardClaims.of(advancedNodes$self()).clearAll();
        advancedNodes$sharedTimeouts.clear();
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"))
    private void advancedNodes$save(ValueOutput output, CallbackInfo ci) {
        CardClaims.of(advancedNodes$self()).save(advancedNodes$self(), output);
        Set<Integer> waiting = advancedNodes$self().getOpResumeInfo().keySet();
        int[] shared = advancedNodes$sharedTimeouts.stream().filter(waiting::contains).mapToInt(Integer::intValue).toArray();
        if (shared.length > 0) output.putIntArray(ADVANCED_NODES$SHARED_TIMEOUT, shared);
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void advancedNodes$load(ValueInput input, CallbackInfo ci) {
        CardClaims.of(advancedNodes$self()).load(advancedNodes$self(), input);
        advancedNodes$sharedTimeouts.clear();
        for (int opId : input.getIntArray(ADVANCED_NODES$SHARED_TIMEOUT).orElse(new int[0])) advancedNodes$sharedTimeouts.add(opId);
    }

    @Inject(method = "setLevel", at = @At("TAIL"))
    private void advancedNodes$restore(Level level, CallbackInfo ci) {
        CardClaims.of(advancedNodes$self()).restore(advancedNodes$self());
    }
}
