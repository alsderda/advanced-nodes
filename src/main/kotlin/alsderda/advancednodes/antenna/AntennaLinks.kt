package alsderda.advancednodes.antenna

import alsderda.advancednodes.compat.ae2.Ae2Links
import net.minecraft.core.GlobalPos
import net.minecraft.world.item.ItemStack
import net.neoforged.fml.ModList

/** Items that link to an AE2 Wireless Access Point. Safe to call without AE2, nothing links then. */
object AntennaLinks {
    val available: Boolean by lazy { ModList.get().isLoaded("ae2") }

    fun canLink(stack: ItemStack): Boolean = available && !stack.isEmpty && Ae2Links.canLink(stack)

    fun link(stack: ItemStack, antenna: GlobalPos) {
        if (canLink(stack)) Ae2Links.link(stack, antenna)
    }
}
