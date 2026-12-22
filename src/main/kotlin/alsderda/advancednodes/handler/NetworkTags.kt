package alsderda.advancednodes.handler

import alsderda.advancednodes.storage.AdvancedStorage
import alsderda.advancednodes.tag.TagResolution
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.network.ProcessingApiSnapshot
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel

/**
 * The recipe tags on a network, read from the tag index of every Advanced Processing
 * Storage in the network's own storage clusters. Sets a Receiver Antenna brings in are
 * left out: they are handled on their provider network, which a tag here can't reach,
 * and the provider's own Advanced Handlers see them there.
 */
object NetworkTags {

    /** Is [storage] one of the network's own, not a wireless import? */
    fun isLocal(storage: ProcessingApiSnapshot): Boolean =
        storage.remoteNetworkId == null && storage.remoteDimension == null && storage.remoteTerminalPositions == null

    /** Recipe id -> tag for the network's own tagged sets, see [TagResolution.unify]. Only
     *  recipes Nodeworks discovered on the network count, so a set it rejects (no
     *  guaranteed output) never resolves. */
    fun tagByName(level: ServerLevel, snapshot: NetworkSnapshot): Map<String, String> {
        val local = snapshot.processingApis.filter(::isLocal)
        if (local.isEmpty()) return emptyMap()
        val known = local.flatMapTo(HashSet()) { s -> s.apis.map { it.name } }
        val copies = ArrayList<TagResolution.Copy>()
        val seen = HashSet<BlockPos>()
        for (storage in local) {
            if (!level.isLoaded(storage.pos)) continue
            val entry = level.getBlockEntity(storage.pos) as? ProcessingStorageBlockEntity ?: continue
            for (member in entry.clusterMembers()) {
                if (!seen.add(member) || !level.isLoaded(member)) continue
                val advanced = AdvancedStorage.of(level.getBlockEntity(member)) ?: continue
                copies.addAll(advanced.tagIndex())
            }
        }
        return TagResolution.unify(copies).filterKeys { it in known }
    }
}
