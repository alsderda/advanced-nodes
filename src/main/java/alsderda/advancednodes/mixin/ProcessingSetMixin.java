package alsderda.advancednodes.mixin;

import alsderda.advancednodes.item.AdvancedProcessingSet;
import damien.nodeworks.card.ProcessingSet;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.function.Consumer;

/** The Advanced Processing Set (a Nodeworks Processing Set item registered by Advanced
 *  Nodes): sneak + use opens the tag editor, and the tooltip shows the tag. */
@Mixin(value = ProcessingSet.class, remap = false)
public abstract class ProcessingSetMixin {

    @Inject(method = "use", at = @At("HEAD"), cancellable = true)
    private void advancedNodes$use(Level level, Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        InteractionResult result = AdvancedProcessingSet.use(level, player, hand);
        if (result != null) cir.setReturnValue(result);
    }

    @Inject(method = "appendHoverText", at = @At("TAIL"))
    private void advancedNodes$tooltip(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag, CallbackInfo ci) {
        AdvancedProcessingSet.appendTooltip(stack, tooltip);
    }
}
