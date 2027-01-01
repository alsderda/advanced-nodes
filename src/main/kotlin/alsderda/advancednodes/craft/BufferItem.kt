package alsderda.advancednodes.craft

import alsderda.advancednodes.text
import damien.nodeworks.script.cpu.CpuRules
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import net.minecraft.world.level.block.Block
import java.util.Locale
import java.util.function.Consumer

/** Says how much a [BufferTier] holds and its heat, which depend on the tiers that are turned on. */
class BufferItem(block: Block, properties: Properties) : BlockItem(block, properties) {
    @Deprecated("Deprecated in Java")
    override fun appendHoverText(stack: ItemStack, context: TooltipContext, display: TooltipDisplay, tooltip: Consumer<Component>, flag: TooltipFlag) {
        super.appendHoverText(stack, context, display, tooltip, flag)
        val tier = BufferTier.of(block) ?: return
        val items = tier.capacity(CpuRules.BUFFER_COUNT_CAPACITY)
        tooltip.accept(text("buffer.capacity", String.format(Locale.ROOT, "%,d", items), CpuRules.BUFFER_TYPES_CAPACITY.toString()).withStyle(ChatFormatting.GRAY))
        tooltip.accept(text("buffer.heat", (CpuRules.BUFFER_HEAT + tier.extraHeat).toString()).withStyle(ChatFormatting.GRAY))
    }
}
