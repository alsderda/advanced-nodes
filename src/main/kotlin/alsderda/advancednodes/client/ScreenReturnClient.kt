package alsderda.advancednodes.client

import alsderda.advancednodes.network.ReturnsPayload
import net.minecraft.client.Minecraft
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket
import net.minecraft.util.Util
import net.minecraft.world.inventory.AbstractContainerMenu

/** The client's side of [alsderda.advancednodes.screen.ScreenReturn]. */
object ScreenReturnClient {
    private var returning: AbstractContainerMenu? = null
    private var closeRequestedAt: Long? = null

    fun receive(payload: ReturnsPayload) {
        returning = Minecraft.getInstance().player?.containerMenu?.takeIf { it.containerId == payload.containerId } ?: return
        closeRequestedAt = null
    }

    /** Keeps the screen until the server shows the one before it. False for any other screen. */
    @JvmStatic
    fun close(menu: AbstractContainerMenu): Boolean {
        val player = Minecraft.getInstance().player ?: return false
        if (menu !== returning || menu !== player.containerMenu) return false
        val now = Util.getMillis()
        closeRequestedAt?.let { requested ->
            // Another packet could close the menu that is on its way.
            // Ignore quick repeats, but let the player leave if the server stalls.
            if (now - requested >= 2_000L) player.clientSideCloseContainer()
            return true
        }
        closeRequestedAt = now
        player.connection.send(ServerboundContainerClosePacket(menu.containerId))
        return true
    }

    fun leftWorld() {
        returning = null
        closeRequestedAt = null
    }
}
