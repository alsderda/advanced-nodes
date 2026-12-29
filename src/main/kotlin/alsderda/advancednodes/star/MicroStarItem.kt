package alsderda.advancednodes.star

import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import net.minecraft.world.level.block.Block
import java.util.function.Consumer

class MicroStarItem(block: Block, properties: Properties) : BlockItem(block, properties) {
    @Deprecated("Deprecated in Java")
    override fun appendHoverText(stack: ItemStack, context: TooltipContext, display: TooltipDisplay, tooltip: Consumer<Component>, flag: TooltipFlag) {
        super.appendHoverText(stack, context, display, tooltip, flag)
        tooltip.accept(Component.translatable("tooltip.advanced_nodes.micro_star.1").withStyle(ChatFormatting.GRAY))
        tooltip.accept(Component.translatable("tooltip.advanced_nodes.micro_star.2").withStyle(ChatFormatting.GRAY))
        tooltip.accept(Component.translatable("tooltip.advanced_nodes.micro_star.3").withStyle(ChatFormatting.DARK_GRAY))
    }
}
