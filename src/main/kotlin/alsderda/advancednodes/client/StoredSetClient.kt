package alsderda.advancednodes.client

import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.network.EditorCraftablesPayload
import net.minecraft.client.Minecraft
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.item.ItemStack

/** What the network can craft, while the editor of one of its stored sets is open. */
object StoredSetClient {
    private var editor: AbstractContainerMenu? = null
    private var craftable: Set<CraftTarget> = emptySet()

    fun receive(payload: EditorCraftablesPayload) {
        editor = Minecraft.getInstance().player?.containerMenu?.takeIf { it.containerId == payload.containerId } ?: return
        craftable = payload.items.toHashSet()
    }

    /** Null for an editor that wasn't opened from a Recipe Manager. */
    fun craftableIn(menu: AbstractContainerMenu): ((ItemStack) -> Boolean)? {
        if (menu !== editor) return null
        return { stack -> CraftTarget.of(stack)?.let { it in craftable } == true }
    }

    fun leftWorld() {
        editor = null
        craftable = emptySet()
    }
}
