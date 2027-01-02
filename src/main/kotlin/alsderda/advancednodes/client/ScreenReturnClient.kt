package alsderda.advancednodes.client

import alsderda.advancednodes.network.ReturnsPayload
import net.minecraft.client.Minecraft
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket
import net.minecraft.world.inventory.AbstractContainerMenu

/** The client's side of [alsderda.advancednodes.screen.ScreenReturn]. */
object ScreenReturnClient {
    private var returning: AbstractContainerMenu? = null
    /** The server was told that [returning] closed. */
    private var closing = false

    fun receive(payload: ReturnsPayload) {
        returning = Minecraft.getInstance().player?.containerMenu?.takeIf { it.containerId == payload.containerId } ?: return
        closing = false
    }

    /** Keeps the screen until the server shows the one before it. Closing it again doesn't wait any longer. False for any other screen. */
    @JvmStatic
    fun close(menu: AbstractContainerMenu): Boolean {
        val player = Minecraft.getInstance().player ?: return false
        if (menu !== returning || menu !== player.containerMenu) return false
        if (closing) {
            // Another packet could close the menu that is on its way.
            player.clientSideCloseContainer()
            return true
        }
        closing = true
        player.connection.send(ServerboundContainerClosePacket(menu.containerId))
        return true
    }

    fun leftWorld() {
        returning = null
        closing = false
    }
}
