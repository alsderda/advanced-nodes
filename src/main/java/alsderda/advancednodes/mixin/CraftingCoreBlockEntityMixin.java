package alsderda.advancednodes.mixin;

import alsderda.advancednodes.bridge.CardClaimsHolder;
import alsderda.advancednodes.policy.CardClaims;
import damien.nodeworks.block.entity.CraftingCoreBlockEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The input cards a Crafting CPU's jobs are on ({@link CardClaims.OfCpu}) follow Nodeworks'
 * resume record of each job: saved with it, taken again on load and gone with it.
 */
@Mixin(value = CraftingCoreBlockEntity.class, remap = false)
public abstract class CraftingCoreBlockEntityMixin implements CardClaimsHolder {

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

    @Unique
    private CraftingCoreBlockEntity advancedNodes$self() {
        return (CraftingCoreBlockEntity) (Object) this;
    }

    @Inject(method = "clearOpResume", at = @At("HEAD"))
    private void advancedNodes$clear(int opId, CallbackInfo ci) {
        CardClaims.of(advancedNodes$self()).clear(opId);
    }

    @Inject(method = "clearOpState", at = @At("HEAD"))
    private void advancedNodes$clearAll(CallbackInfo ci) {
        CardClaims.of(advancedNodes$self()).clearAll();
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"))
    private void advancedNodes$save(ValueOutput output, CallbackInfo ci) {
        CardClaims.of(advancedNodes$self()).save(advancedNodes$self(), output);
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void advancedNodes$load(ValueInput input, CallbackInfo ci) {
        CardClaims.of(advancedNodes$self()).load(advancedNodes$self(), input);
    }

    @Inject(method = "setLevel", at = @At("TAIL"))
    private void advancedNodes$restore(Level level, CallbackInfo ci) {
        CardClaims.of(advancedNodes$self()).restore(advancedNodes$self());
    }
}
