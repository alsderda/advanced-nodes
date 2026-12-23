package alsderda.advancednodes.antenna

import alsderda.advancednodes.registry.AnBlocks
import damien.nodeworks.block.AntennaSegmentBlock
import damien.nodeworks.block.BroadcastAntennaBlock
import damien.nodeworks.block.entity.BroadcastAntennaBlockEntity
import damien.nodeworks.network.Connectable
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.screen.BroadcastAntennaOpenData
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState

/**
 * The Advanced Broadcast Antenna: Nodeworks' Broadcast Antenna under Advanced Nodes' id, which
 * other mods' AE2 support also takes for a Wireless Access Point (see the `compat.ae2` package).
 */
object AdvancedAntenna {
    fun isAdvanced(antenna: BroadcastAntennaBlockEntity): Boolean = AnBlocks.isAdvancedAntenna(antenna.blockState.block)

    /** The network next to [antenna]. Null without one that has a controller. */
    fun network(antenna: BroadcastAntennaBlockEntity): Pair<ServerLevel, NetworkSnapshot>? {
        val level = antenna.level as? ServerLevel ?: return null
        if (antenna.isRemoved) return null
        for (side in Direction.entries) {
            val pos = antenna.blockPos.relative(side)
            if (!level.isLoaded(pos) || level.getBlockEntity(pos) !is Connectable) continue
            val network = NetworkDiscovery.discoverNetwork(level, pos)
            if (network.hasController) return level to network
        }
        return null
    }

    /** What the [network] found next to [antenna] has in storage. */
    fun inventory(antenna: BroadcastAntennaBlockEntity, level: ServerLevel, network: NetworkSnapshot): NetworkInventoryCache? =
        NetworkInventoryCache.existing(network)?.takeIf { it.touch() }
            ?: Direction.entries.map(antenna.blockPos::relative)
                .firstOrNull { level.isLoaded(it) && (level.getBlockEntity(it) as? Connectable)?.networkId == network.networkId }
                ?.let { NetworkInventoryCache.getOrCreate(level, it) }

    /** The rule of Nodeworks' own handheld terminal, range upgrades included. */
    fun reaches(antenna: BroadcastAntennaBlockEntity, player: Player): Boolean {
        if (player.level().dimension() != antenna.level?.dimension()) return antenna.allowsCrossDimension
        val range = antenna.effectiveRange
        return range == Double.MAX_VALUE || player.position().distanceToSqr(antenna.blockPos.center) <= range * range
    }

    fun openMenu(player: ServerPlayer, antenna: BroadcastAntennaBlockEntity) = PlatformServices.menu.openExtendedMenu(
        player,
        Component.translatable("block.advanced_nodes.advanced_broadcast_antenna"),
        BroadcastAntennaOpenData(antenna.blockPos),
        BroadcastAntennaOpenData.STREAM_CODEC,
        { syncId, inventory, _ -> AdvancedAntennaMenu.createServer(syncId, inventory, antenna) },
    )

    /** The block an antenna's upper parts belong to, [pos] itself for any other block. */
    fun base(level: BlockGetter, pos: BlockPos): BlockPos =
        if (level.getBlockState(pos).block is AntennaSegmentBlock) AntennaSegmentBlock.findBase(level, pos) ?: pos else pos

    /** Swaps the base for [state]'s block and leaves the parts above it standing. */
    fun replaceBase(level: ServerLevel, pos: BlockPos, state: BlockState): Boolean {
        // With neighbour updates the old base would take its upper parts down, and they the new base.
        if (!level.setBlock(pos, state, Block.UPDATE_CLIENTS)) return false
        level.updateNeighborsAt(pos, state.block)
        return true
    }

    /** What picking an antenna's upper part gives, null to leave it to Nodeworks. */
    fun pickedFrom(level: BlockGetter, pos: BlockPos): Block? =
        level.getBlockState(base(level, pos)).block.takeIf { it is BroadcastAntennaBlock && it !== ModBlocks.BROADCAST_ANTENNA }
}
