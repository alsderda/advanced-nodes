package alsderda.advancednodes.item

import alsderda.advancednodes.antenna.AdvancedAntenna
import alsderda.advancednodes.upgrade.BlockUpgrade
import alsderda.advancednodes.upgrade.UpgradeTarget
import damien.nodeworks.platform.PlatformServices
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import net.minecraft.world.item.context.UseOnContext
import java.util.function.Consumer

/**
 * Use on a Nodeworks block that has an Advanced version (see [UpgradeTarget]) to
 * turn it into that version in place, keeping its links, settings and sets. One Upgrade per block,
 * none in creative. Never happens to a block on its own.
 */
class AdvancedUpgradeItem(properties: Properties) : Item(properties) {

    override fun useOn(context: UseOnContext): InteractionResult {
        val level = context.level
        val pos = AdvancedAntenna.base(level, context.clickedPos)
        if (UpgradeTarget.of(level.getBlockState(pos).block) == null) return InteractionResult.PASS
        if (level !is ServerLevel) return InteractionResult.SUCCESS
        val player = context.player
        val upgraded = BlockUpgrade.upgraded(level.getBlockState(pos)) ?: return InteractionResult.PASS
        var outcome: BlockUpgrade.Result = BlockUpgrade.Result.NotUpgradable
        val allowed = PlatformServices.fakePlayer.tryReplace(level, pos, context.clickedFace, player, upgraded) { outcome = BlockUpgrade.upgrade(level, pos) }
        if (!allowed) return InteractionResult.FAIL
        when (val result = outcome) {
            is BlockUpgrade.Result.Upgraded -> {
                if (player?.abilities?.instabuild != true) context.itemInHand.shrink(1)
                level.playSound(null, pos, SoundEvents.SMITHING_TABLE_USE, SoundSource.BLOCKS, 0.8f, 1.2f)
                player?.sendSystemMessage(Component.translatable(result.target.message))
            }
            BlockUpgrade.Result.Failed ->
                player?.sendSystemMessage(Component.translatable("message.advanced_nodes.upgrade_failed").withStyle(ChatFormatting.RED))
            BlockUpgrade.Result.NotUpgradable -> return InteractionResult.PASS
        }
        return InteractionResult.SUCCESS_SERVER
    }

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, display: TooltipDisplay, tooltip: Consumer<Component>, flag: TooltipFlag) {
        super.appendHoverText(stack, context, display, tooltip, flag)
        tooltip.accept(Component.translatable("tooltip.advanced_nodes.upgrade.1").withStyle(ChatFormatting.GRAY))
        tooltip.accept(Component.translatable("tooltip.advanced_nodes.upgrade.2").withStyle(ChatFormatting.DARK_GRAY))
    }
}
