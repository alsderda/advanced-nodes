package alsderda.advancednodes.screen

import alsderda.advancednodes.handler.NetworkTags
import damien.nodeworks.item.PortableInventoryTerminalItem
import damien.nodeworks.item.PortableTerminalOpener
import damien.nodeworks.network.Connectable
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.screen.CrystalBackedSource
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ChunkPos
import org.slf4j.LoggerFactory

/** Which network a player means who sets something up in the hand, away from any network. */
object PlayerNetwork {
    /** How far from the player's chunk to look for a network. */
    private const val CHUNKS = 2
    private val logger = LoggerFactory.getLogger("advanced_nodes-network")

    /** The one of the player's Portable Inventory Terminal, or the closest one around. */
    fun find(player: ServerPlayer): Pair<ServerLevel, NetworkSnapshot>? = try {
        linked(player) ?: near(player)
    } catch (e: Exception) {
        // The list is a convenience, a lookup that fails must not stop the settings opening.
        logger.warn("Could not look up a network for {}", player.scoreboardName, e)
        null
    }

    /** The network of the first Portable Inventory Terminal carried, found the way the
     *  open-terminal hotkey finds it, linked and reachable by the same rules as opening it. */
    fun linked(player: ServerPlayer): Pair<ServerLevel, NetworkSnapshot>? {
        val holder = findPortable(player) ?: return null
        val crystal = PortableInventoryTerminalItem.getInstalledCrystal(holder())
        if (crystal.isEmpty) return null
        val server = player.level().server
        val source = (CrystalBackedSource.resolve(server, crystal, player, holder) as? CrystalBackedSource.Resolution.Success)?.source ?: return null
        val level = server.getLevel(source.dimension) ?: return null
        return level to NetworkDiscovery.discoverNetwork(level, source.entryPoint)
    }

    /** The closest network with Processing Sets. A Processing Handler's machines are on one of their
     *  own without any, which may well be closer. */
    private fun near(player: ServerPlayer): Pair<ServerLevel, NetworkSnapshot>? {
        val level = player.level()
        val networks = ChunkPos.rangeClosed(player.chunkPosition(), CHUNKS).toList()
            .flatMap { level.chunkSource.getChunkNow(it.x(), it.z())?.blockEntities?.values.orEmpty() }
            .filter { (it as? Connectable)?.networkId != null }
            .sortedBy { it.blockPos.distSqr(player.blockPosition()) }
            .distinctBy { (it as Connectable).networkId }
            .map { NetworkDiscovery.discoverNetwork(level, it.blockPos) }
        return (networks.firstOrNull { it.processingApis.any(NetworkTags::isLocal) } ?: networks.firstOrNull())?.let { level to it }
    }

    /** Hotbar, main inventory, offhand, then other carry slots such as Curios. */
    private fun findPortable(player: ServerPlayer): (() -> ItemStack)? {
        val inv = player.inventory
        val slots = (0 until 36) + Inventory.SLOT_OFFHAND
        val slot = slots.firstOrNull { inv.getItem(it).item is PortableInventoryTerminalItem }
        if (slot != null) return { inv.getItem(slot) }
        for (find in PortableTerminalOpener.extraHolders) {
            find(player)?.let { return it }
        }
        return null
    }
}
