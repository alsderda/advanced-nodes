package alsderda.advancednodes.tool

import alsderda.advancednodes.antenna.AdvancedAntenna
import damien.nodeworks.block.entity.BroadcastAntennaBlockEntity
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkStorageHelper
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate

/** The network a tool is linked to, while its player can reach it. [pos] is its controller. */
class ToolNetwork private constructor(val level: ServerLevel, val pos: BlockPos) {
    /** As it is now: a block just placed can be a part of it. */
    val snapshot: NetworkSnapshot get() = NetworkDiscovery.discoverNetwork(level, pos)

    val cache: NetworkInventoryCache get() = NetworkInventoryCache.getOrCreate(level, pos)

    fun stored(block: ItemStackTemplate): Long = cache.variantCount(ChannelFilter.All, idOf(block), block.components())

    fun take(item: ItemStackTemplate): ItemStack? =
        NetworkStorageHelper.extractVariantAcrossNetwork(level, snapshot, idOf(item), item.components(), 1L).firstOrNull { !it.isEmpty }

    /** How many of [stack] found room. */
    fun store(stack: ItemStack): Int = NetworkStorageHelper.insertItemStack(level, snapshot, stack)

    companion object {
        private fun idOf(item: ItemStackTemplate) = BuiltInRegistries.ITEM.getKey(item.item().value()).toString()

        /** The network, or the end of the key `tool.problem.*` that says why there is none. */
        fun find(player: ServerPlayer, tool: ItemStack): Pair<ToolNetwork?, String> {
            val antenna = ToolSettings.of(tool).antenna ?: return null to "unlinked"
            val level = player.level().server.getLevel(antenna.dimension) ?: return null to "unloaded"
            if (!level.isLoaded(antenna.pos)) return null to "unloaded"
            val entity = (level.getBlockEntity(antenna.pos) as? BroadcastAntennaBlockEntity)?.takeIf(AdvancedAntenna::isAdvanced)
                ?: return null to "gone"
            if (!AdvancedAntenna.reaches(entity, player)) return null to "too_far"
            val controller = AdvancedAntenna.network(entity)?.second?.controller ?: return null to "no_network"
            return ToolNetwork(level, controller.pos) to ""
        }
    }
}
