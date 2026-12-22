package alsderda.advancednodes.item

import alsderda.advancednodes.antenna.AdvancedAntenna
import alsderda.advancednodes.migration.BlockUpgrade
import alsderda.advancednodes.migration.MigrationRules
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
import net.neoforged.neoforge.common.util.BlockSnapshot
import net.neoforged.neoforge.event.EventHooks

/**
 * Use on a Nodeworks block that has an Advanced version (see [MigrationRules.targetFor]) to
 * turn it into that version in place, keeping its links, settings and sets. One Upgrade per block,
 * none in creative. Never happens to a block on its own.
 */
class AdvancedUpgradeItem(properties: Properties) : Item(properties) {

    override fun useOn(context: UseOnContext): InteractionResult {
        val level = context.level
        val pos = AdvancedAntenna.base(level, context.clickedPos)
        val id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).block).toString()
        if (MigrationRules.targetFor(id) == null) return InteractionResult.PASS
        if (level !is ServerLevel) return InteractionResult.SUCCESS
        val player = context.player
        // Asked before anything changes. NeoForge would ask afterwards and put back the block as it
        // was when it was replaced, which is already emptied.
        if (EventHooks.onBlockPlace(player, BlockSnapshot.create(level.dimension(), level, pos), context.clickedFace)) return InteractionResult.FAIL
        val capturing = level.captureBlockSnapshots
        level.captureBlockSnapshots = false
        val result = try {
            BlockUpgrade.upgrade(level, pos)
        } finally {
            level.captureBlockSnapshots = capturing
        }
        when (result) {
            is BlockUpgrade.Result.Upgraded -> {
                if (player?.abilities?.instabuild != true) context.itemInHand.shrink(1)
                level.playSound(null, pos, SoundEvents.SMITHING_TABLE_USE, SoundSource.BLOCKS, 0.8f, 1.2f)
                val key = when (result.target) {
                    MigrationRules.Target.MULTI_PROCESSING_HANDLER -> "message.advanced_nodes.upgraded_handler"
                    MigrationRules.Target.PROCESSING_STORAGE -> "message.advanced_nodes.upgraded_storage"
                    MigrationRules.Target.INSTRUCTION_STORAGE -> "message.advanced_nodes.upgraded_instruction_storage"
                    MigrationRules.Target.INVENTORY_TERMINAL -> "message.advanced_nodes.upgraded_terminal"
                    MigrationRules.Target.NODE -> "message.advanced_nodes.upgraded_node"
                    MigrationRules.Target.BROADCAST_ANTENNA -> "message.advanced_nodes.upgraded_antenna"
                }
                player?.sendSystemMessage(Component.translatable(key, result.setsUpgraded))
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
