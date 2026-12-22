package alsderda.advancednodes.mixin;

import alsderda.advancednodes.client.StockRepo;
import damien.nodeworks.screen.InventoryRepo;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.function.Predicate;

/** Lets the Stock Manager limit what a terminal's grid lists. The terminal searches and sorts what is left. */
@Mixin(value = InventoryRepo.class, remap = false)
public abstract class InventoryRepoMixin implements StockRepo {
    @Shadow @Final
    private LinkedHashMap<Long, InventoryRepo.RepoEntry> entries;
    @Shadow
    private boolean viewDirty;
    @Unique @Nullable
    private Predicate<InventoryRepo.RepoEntry> advancedNodes$only;

    @Shadow
    private boolean matchesSearch(InventoryRepo.RepoEntry entry, String search) {
        throw new AssertionError();
    }

    @Override
    public void advancedNodesOnly(Predicate<InventoryRepo.RepoEntry> only) {
        advancedNodes$only = only;
        viewDirty = true;
    }

    @Override
    public Collection<InventoryRepo.RepoEntry> advancedNodesEntries() {
        return entries.values();
    }

    @Override
    public boolean advancedNodesMatches(InventoryRepo.RepoEntry entry, String search) {
        return matchesSearch(entry, search);
    }

    @Inject(method = "matchesKindMode", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$limit(InventoryRepo.RepoEntry entry, CallbackInfoReturnable<Boolean> cir) {
        if (advancedNodes$only != null) cir.setReturnValue(advancedNodes$only.test(entry));
    }
}
