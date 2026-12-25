package alsderda.advancednodes.tool

import alsderda.advancednodes.network.ToolStatusPayload
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import java.util.UUID

/** Tells whoever holds a tool how many of the selected block their network has. */
object ToolStatus {
    private const val REFRESH_TICKS = 10L
    private val sent = HashMap<UUID, ToolStatusPayload>()

    fun reset() = sent.clear()

    fun tick(server: MinecraftServer, tick: Long) {
        if (tick % REFRESH_TICKS != 0L) return
        for (player in server.playerList.players) update(player)
        if (sent.isNotEmpty()) sent.keys.removeIf { server.playerList.getPlayer(it) == null }
    }

    fun update(player: ServerPlayer) {
        val stack = player.mainHandItem
        val tool = stack.item as? BuildTool
        val block = tool?.selected(ToolSettings.of(stack))
        if (block == null) {
            sent.remove(player.uuid)
            return
        }
        val network = ToolNetwork.find(player, stack).first
        val status = ToolStatusPayload(block, network != null, network?.stored(block) ?: 0L, network != null && ToolOrders.isCrafting(network, block))
        if (sent.put(player.uuid, status) != status) player.connection.send(status)
    }
}
