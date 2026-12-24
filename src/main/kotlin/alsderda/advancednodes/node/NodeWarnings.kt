package alsderda.advancednodes.node

import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.network.NodeWarningsPayload
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.screen.NodeSideScreenHandler
import net.minecraft.core.Direction
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import java.util.WeakHashMap

/** Tells whoever has an Advanced Node's menu open which of its cards don't work, by slot. */
object NodeWarnings {
    private const val REFRESH_TICKS = 10L

    /** What each open menu was last told. */
    private val sent = WeakHashMap<NodeSideScreenHandler, Map<Int, Problem>>()

    fun tick(server: MinecraftServer, tick: Long) {
        for (player in server.playerList.players) {
            val menu = player.containerMenu as? NodeSideScreenHandler ?: continue
            if (menu !in sent || tick % REFRESH_TICKS == 0L) update(player, menu)
        }
    }

    private fun update(player: ServerPlayer, menu: NodeSideScreenHandler) {
        val node = player.level().getBlockEntity(menu.getNodePos()) as? AdvancedNodeBlockEntity
        val now = node?.let(::of).orEmpty()
        val before = sent.put(menu, now)
        // An empty list too at first: menu ids repeat, and the client still knows the last list for this one.
        if (now != before) player.connection.send(NodeWarningsPayload(menu.containerId, now))
    }

    fun of(node: AdvancedNodeBlockEntity): Map<Int, Problem> = buildMap {
        for (side in Direction.entries) for (slot in 0 until NodeBlockEntity.SLOTS_PER_SIDE) {
            node.runtime(side, slot)?.warning()?.let { put(side.ordinal * NodeBlockEntity.SLOTS_PER_SIDE + slot, it) }
        }
    }
}
