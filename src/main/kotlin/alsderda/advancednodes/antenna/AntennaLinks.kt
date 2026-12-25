package alsderda.advancednodes.antenna

import alsderda.advancednodes.compat.ae2.Ae2Links
import alsderda.advancednodes.tool.BuildTool
import alsderda.advancednodes.tool.ToolBuilding
import net.minecraft.core.GlobalPos
import net.minecraft.world.item.ItemStack
import net.neoforged.fml.ModList

/** Items that link to an Advanced Broadcast Antenna: the add-on's tools, and with AE2 those that link to a
 *  Wireless Access Point. Safe to call without AE2. */
object AntennaLinks {
    /** Whether AE2 is there. */
    val available: Boolean by lazy { ModList.get().isLoaded("ae2") }

    fun canLink(stack: ItemStack): Boolean = stack.item is BuildTool || (available && !stack.isEmpty && Ae2Links.canLink(stack))

    fun link(stack: ItemStack, antenna: GlobalPos) {
        if (stack.item is BuildTool) ToolBuilding.link(stack, antenna)
        else if (canLink(stack)) Ae2Links.link(stack, antenna)
    }
}
