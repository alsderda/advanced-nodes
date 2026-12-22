package alsderda.advancednodes.compat.ae2

import appeng.api.features.GridLinkables
import appeng.items.tools.powered.WirelessTerminalItem
import net.minecraft.core.GlobalPos
import net.minecraft.world.item.ItemStack

/** Only used while AE2 is installed, see [alsderda.advancednodes.antenna.AntennaLinks]. */
internal object Ae2Links {
    /** AE2's own terminals need a real ME network, Nodeworks has its own for this one. */
    fun canLink(stack: ItemStack): Boolean =
        stack.item !is WirelessTerminalItem && GridLinkables.get(stack.item)?.canLink(stack) == true

    fun link(stack: ItemStack, antenna: GlobalPos) {
        val handler = GridLinkables.get(stack.item) ?: return
        // Some items keep an older link unless it is taken off first.
        handler.unlink(stack)
        handler.link(stack, antenna)
    }
}
