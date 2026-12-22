package alsderda.advancednodes.node

import alsderda.advancednodes.compat.ae2.MeStorages
import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.network.CardSnapshot
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.platform.ItemStorageHandle
import damien.nodeworks.script.NetworkStorageHelper
import java.util.Collections
import java.util.IdentityHashMap
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.ChestBlock
import net.minecraft.world.level.block.state.properties.ChestType
import net.neoforged.fml.ModList

/** The blocks whose inventory the one at [pos] is: itself, and the other half of a double chest. */
internal fun sameInventory(level: ServerLevel, pos: BlockPos): Set<BlockPos> {
    val state = level.getBlockState(pos)
    val double = state.block is ChestBlock && state.hasProperty(ChestBlock.TYPE) && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
    return if (double) setOf(pos, pos.relative(ChestBlock.getConnectedDirection(state))) else setOf(pos)
}

/** [cards] less those whose inventory an earlier one has already: the same block, the other half
 *  of a double chest, or another block of the same ME network. */
internal fun distinctInventories(level: ServerLevel, cards: List<Pair<CardSnapshot, ItemStorageHandle>>): List<Pair<CardSnapshot, ItemStorageHandle>> {
    val seen = HashSet<BlockPos>()
    val networks = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
    return cards.filter { (card, storage) ->
        val pos = (card.capability as? StorageSideCapability)?.adjacentPos ?: return@filter false
        if (!seen.add(pos)) return@filter false
        seen += sameInventory(level, pos)
        val me = if (AE2) MeStorages.of(storage) else null
        me == null || networks.add(me)
    }
}

/** The network's Storage Cards with an inventory in front, each inventory once. */
internal fun distinctStorages(level: ServerLevel, network: NetworkSnapshot): List<Pair<CardSnapshot, ItemStorageHandle>> =
    distinctInventories(level, NetworkStorageHelper.getStorageCards(network).mapNotNull { card -> NetworkStorageHelper.getStorage(level, card)?.let { card to it } })

private val AE2 = ModList.get().isLoaded("ae2")
