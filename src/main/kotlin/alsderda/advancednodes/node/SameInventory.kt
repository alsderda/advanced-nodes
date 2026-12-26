package alsderda.advancednodes.node

import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.network.CardSnapshot
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.platform.ItemStorageHandle
import damien.nodeworks.script.NetworkStorageHelper
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.ChestBlock
import net.minecraft.world.level.block.state.properties.ChestType

/** The blocks whose inventory the one at [pos] is: itself, and the other half of a double chest. */
internal fun sameInventory(level: ServerLevel, pos: BlockPos): Set<BlockPos> {
    val state = level.getBlockState(pos)
    val double = state.block is ChestBlock && state.hasProperty(ChestBlock.TYPE) && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
    return if (double) setOf(pos, pos.relative(ChestBlock.getConnectedDirection(state))) else setOf(pos)
}

/** The network's Storage Cards with an inventory in front, each view of one once: the sides of a
 *  block may show other items, but both halves of a double chest and every way into one ME network
 *  show the same. */
internal fun distinctStorages(level: ServerLevel, network: NetworkSnapshot): List<Pair<CardSnapshot, ItemStorageHandle>> {
    val seen = HashSet<Any>()
    return NetworkStorageHelper.getStorageCards(network).mapNotNull { card ->
        val storage = NetworkStorageHelper.getStorage(level, card) ?: return@mapNotNull null
        val side = card.capability as? StorageSideCapability ?: return@mapNotNull null
        val inventory = NetworkStorageHelper.inventoryOf(level, card, storage)
        val view = if (NetworkStorageHelper.differsBySide(level, side.adjacentPos, storage)) inventory to side.defaultFace else inventory
        if (seen.add(view)) card to storage else null
    }
}
