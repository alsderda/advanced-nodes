package alsderda.advancednodes.client

import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.network.EditorCraftablesPayload
import net.minecraft.client.Minecraft
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.item.ItemStack

/** What the network can craft, while the editor of one of its stored sets is open. */
object StoredSetClient {
    private var editor: AbstractContainerMenu? = null
    private var craftable: Set<CraftTarget> = emptySet()
    /** The server was told that [editor] closed. */
    private var closing = false

    fun receive(payload: EditorCraftablesPayload) {
        editor = Minecraft.getInstance().player?.containerMenu?.takeIf { it.containerId == payload.containerId } ?: return
        craftable = payload.items.toHashSet()
        closing = false
    }

    /**
     * Keeps the editor on screen until the server shows the Recipe Manager again. With no screen in between the game would
     * take the mouse and put it in the middle. Closing it again doesn't wait any longer. False for any other screen.
     */
    @JvmStatic
    fun close(menu: AbstractContainerMenu): Boolean {
        val player = Minecraft.getInstance().player ?: return false
        if (menu !== editor || menu !== player.containerMenu) return false
        if (closing) {
            // Another packet could close the Recipe Manager that is on its way.
            player.clientSideCloseContainer()
            return true
        }
        closing = true
        player.connection.send(ServerboundContainerClosePacket(menu.containerId))
        return true
    }

    /** Null for an editor that wasn't opened from a Recipe Manager. */
    fun craftableIn(menu: AbstractContainerMenu): ((ItemStack) -> Boolean)? {
        if (menu !== editor) return null
        return { stack -> CraftTarget.of(stack)?.let { it in craftable } == true }
    }

    fun leftWorld() {
        editor = null
        craftable = emptySet()
        closing = false
    }
}
