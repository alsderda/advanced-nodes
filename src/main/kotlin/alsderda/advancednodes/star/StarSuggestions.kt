package alsderda.advancednodes.star

import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.platform.FluidStacks
import damien.nodeworks.script.BufferKey
import damien.nodeworks.script.NetworkInventoryCache
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.transfer.fluid.FluidResource
import net.neoforged.neoforge.transfer.item.ItemResource

/** Something a player could list in a Micro Star Storage, with how much of it the network has. It is [taken] when
 *  another one on the network has a slot for it. */
data class StarSuggestion(val entry: StarEntry, val taken: Boolean) {
    companion object {
        /** More than anyone scrolls through. The search on the screen knows all items anyway. */
        const val MOST = 1024

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, StarSuggestion> = StreamCodec.of(
            { buf, s ->
                StarEntry.STREAM_CODEC.encode(buf, s.entry)
                buf.writeBoolean(s.taken)
            },
            { buf -> StarSuggestion(StarEntry.STREAM_CODEC.decode(buf), buf.readBoolean()) },
        )

        /** For [star], what its network has the most of first, and behind that what is taken. */
        fun of(level: ServerLevel, star: MicroStar): List<StarSuggestion> {
            val corner = star.corner ?: return emptyList()
            val others = NetworkDiscovery.discoverNetwork(level, corner).storageCards.mapNotNull { (it.capability.adjacentPos as? StarPos)?.star }.filter { it !== star }
            val cache = NetworkInventoryCache.getOrCreate(level, corner)
            return if (star.settings.fluids) fluids(star, others, cache) else items(star, others, cache)
        }

        private fun items(star: MicroStar, others: List<MicroStar>, cache: NetworkInventoryCache): List<StarSuggestion> {
            fun listed(of: MicroStar) = of.items.slots.map { it.resource }.filter { !it.isEmpty }.associateBy { BufferKey.of(it.toStack(1)) }
            val own = listed(star).keys
            val taken = others.flatMap { listed(it).entries }.associate { it.key to it.value } - own
            val best = ArrayList<NetworkInventoryCache.SerialEntry>()
            cache.forEachEntry { key, entry -> if (entry.info.count > 0L && entry.info.stackable && key !in own && key !in taken) best += entry }
            best.sortByDescending { it.info.count }
            val found = best.take(MOST).mapNotNull { (_, info) ->
                val item = Identifier.tryParse(info.itemId)?.let(BuiltInRegistries.ITEM::getValue) ?: return@mapNotNull null
                StarEntry(item = ItemResource.of(ItemStack(item).also { it.applyComponents(info.componentsPatch) })) to info.count
            }
            return suggest(found, taken.map { (key, resource) -> StarEntry(item = resource) to cache.variantCount(key) })
        }

        private fun fluids(star: MicroStar, others: List<MicroStar>, cache: NetworkInventoryCache): List<StarSuggestion> {
            fun listed(of: MicroStar) = of.fluids.slots.map { it.resource }.filter { !it.isEmpty }.associateBy { FluidStacks.idOf(it.toStack(1)) }
            val own = listed(star).keys
            val taken = others.flatMap { listed(it).entries }.associate { it.key to it.value } - own
            val best = cache.getAllFluidEntries().map { it.info }.filter { it.amount > 0L && it.fluidId !in own && it.fluidId !in taken }.sortedByDescending { it.amount }.take(MOST)
            val found = best.mapNotNull { info -> FluidStacks.of(info.fluidId, 1)?.let { StarEntry(fluid = FluidResource.of(it)) to info.amount } }
            return suggest(found, taken.map { (id, resource) -> StarEntry(fluid = resource) to cache.fluidAmount(id) })
        }

        private fun suggest(found: List<Pair<StarEntry, Long>>, taken: List<Pair<StarEntry, Long>>): List<StarSuggestion> =
            found.map { (entry, count) -> StarSuggestion(entry.copy(count = count), false) } + taken.take(MOST).map { (entry, count) -> StarSuggestion(entry.copy(count = count), true) }
    }
}
