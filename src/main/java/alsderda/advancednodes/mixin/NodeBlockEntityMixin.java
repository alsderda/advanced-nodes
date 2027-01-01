package alsderda.advancednodes.mixin;

import alsderda.advancednodes.interfaces.InterfaceHandlers;
import alsderda.advancednodes.interfaces.TransferLine;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import damien.nodeworks.block.entity.NodeBlockEntity;
import damien.nodeworks.card.TransferCard;
import damien.nodeworks.network.NetworkDiscovery;
import damien.nodeworks.network.NetworkSnapshot;
import damien.nodeworks.platform.MoveSpill;
import kotlin.jvm.functions.Function0;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** A Nodeworks Transfer Card set to Extract in front of an Interface Handler puts things into the handler. */
@Mixin(value = NodeBlockEntity.class, remap = false)
public abstract class NodeBlockEntityMixin {

    @Unique
    private ItemStack advancedNodes$card(int slot) {
        return ((Container) this).getItem(slot);
    }

    @WrapOperation(
        method = "transfer",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/network/NetworkDiscovery;discoverNetwork(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;)Ldamien/nodeworks/network/NetworkSnapshot;")
    )
    private NetworkSnapshot advancedNodes$intoInterface(NetworkDiscovery self, ServerLevel level, BlockPos start, Operation<NetworkSnapshot> original,
                                                        @Local(argsOnly = true) int slot) {
        NetworkSnapshot network = original.call(self, level, start);
        ItemStack card = advancedNodes$card(slot);
        if (!TransferCard.Companion.getMode(card).name().equals("IMPORT")) return network;
        return InterfaceHandlers.extractingInto(level, network, TransferCard.Companion.getChannelFilter(card));
    }

    @WrapOperation(
        method = "runTransferCard",
        at = @At(value = "INVOKE", target = "Ldamien/nodeworks/platform/MoveSpill;onTopOf(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lkotlin/jvm/functions/Function0;)Ljava/lang/Object;")
    )
    private Object advancedNodes$named(MoveSpill self, Level level, BlockPos pos, Function0<Object> move, Operation<Object> original,
                                       @Local(argsOnly = true) int slot) {
        Component name = advancedNodes$card(slot).get(DataComponents.CUSTOM_NAME);
        if (name != null) TransferLine.set(name.getString());
        try {
            return original.call(self, level, pos, move);
        } finally {
            TransferLine.clear();
        }
    }
}
