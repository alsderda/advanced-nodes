package alsderda.advancednodes.screen

import alsderda.advancednodes.network.ReturnsPayload
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket
import net.minecraft.server.level.ServerPlayer

/**
 * Screens that open from another one and go back to it when they close, without the mouse moving. With no screen in
 * between, the game would take the mouse and put it in the middle. So the client shows each until the next one opens.
 */
object ScreenReturn {
    /** Runs [open] in place of the menu [player] has open. False if it opened nothing, the client then still shows the old screen. */
    fun replace(player: ServerPlayer, open: () -> Unit): Boolean {
        // Otherwise opening a menu over another makes the client close its screen first.
        player.doCloseContainer()
        open()
        if (player.containerMenu === player.inventoryMenu) return false
        player.connection.send(ClientboundCustomPayloadPacket(ReturnsPayload(player.containerMenu.containerId)))
        return true
    }

    /** For when no screen follows the one the client still shows. */
    fun closeIfNothingOpen(player: ServerPlayer) {
        if (player.containerMenu === player.inventoryMenu) player.connection.send(ClientboundContainerClosePacket(player.containerMenu.containerId))
    }
}
