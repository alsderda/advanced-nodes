package alsderda.advancednodes.handler

import alsderda.advancednodes.mixin.BlockHandlerRegistryAccessor
import damien.nodeworks.script.cpu.BlockHandlerRegistry
import net.minecraft.core.BlockPos
import java.util.UUID
import net.minecraft.core.GlobalPos

/**
 * Sets an Advanced Handler claims by its tag rather than by name, beside Nodeworks'
 * [BlockHandlerRegistry]. Advanced Nodes' Mixin on that registry consults this one only
 * when no Handler binds the set by name, so a name binding always wins, and keeps it in
 * step: `syncFromBE` re-registers a Handler's claims, `unregisterByPos` and `reset`
 * drop them.
 *
 * Among tag claims the first Handler to pick a set keeps it, so two tags matching one set
 * never trade it back and forth. Called with the Nodeworks registry's lock held, or
 * holding it, so the two never disagree.
 */
object AnTagRegistry {
    /** networkId -> (apiName -> handler position). */
    private val byNetwork: MutableMap<UUID, MutableMap<String, GlobalPos>> = HashMap()

    /** After Nodeworks re-registered [handler]'s name bindings. */
    fun sync(handler: TagHandler): Unit = synchronized(BlockHandlerRegistry) {
        val netId = handler.ownNetwork ?: return
        val dimension = handler.dimension ?: return
        register(netId, handler.derivedSetNames(), GlobalPos.of(dimension, handler.registeredAt))
    }

    /** Record [names] for the Handler at [pos]. A name another Handler picked stays with it. */
    fun register(networkId: UUID, names: Collection<String>, pos: GlobalPos): Unit = synchronized(BlockHandlerRegistry) {
        if (names.isEmpty()) return
        val inner = byNetwork.getOrPut(networkId) { HashMap() }
        for (name in names) if (name.isNotEmpty()) inner.putIfAbsent(name, pos)
        if (inner.isEmpty()) byNetwork.remove(networkId)
    }

    fun unregisterByPos(pos: GlobalPos): Unit = synchronized(BlockHandlerRegistry) {
        val emptied = ArrayList<UUID>()
        for ((netId, inner) in byNetwork) {
            inner.entries.removeIf { it.value == pos }
            if (inner.isEmpty()) emptied += netId
        }
        for (netId in emptied) byNetwork.remove(netId)
    }

    fun reset() = synchronized(BlockHandlerRegistry) { byNetwork.clear() }

    /** The Handler whose tag picked [apiName] on [networkId], or null. */
    fun findDerived(networkId: UUID?, apiName: String): BlockPos? = synchronized(BlockHandlerRegistry) {
        if (networkId == null) return null
        byNetwork[networkId]?.get(apiName)?.pos()
    }

    /** The Handler bound to [apiName] by name, ignoring tag claims. */
    fun findBound(networkId: UUID?, apiName: String): BlockPos? = synchronized(BlockHandlerRegistry) {
        if (networkId == null) return null
        BlockHandlerRegistryAccessor.advancedNodesByNetwork()[networkId]?.get(apiName)?.pos()
    }

    /** Whether a Handler other than the one at [pos] has [apiName], by name or by its tag. */
    fun heldElsewhere(networkId: UUID?, apiName: String, pos: BlockPos): Boolean = synchronized(BlockHandlerRegistry) {
        (findBound(networkId, apiName) ?: findDerived(networkId, apiName)).let { it != null && it != pos }
    }

    /** [bound] (Nodeworks' entries for [networkId]) with the tag claims under them. */
    fun merged(networkId: UUID?, bound: Map<String, BlockPos>): Map<String, BlockPos> = synchronized(BlockHandlerRegistry) {
        val derived = networkId?.let { byNetwork[it] } ?: return bound
        val out = HashMap<String, BlockPos>()
        derived.mapValuesTo(out) { it.value.pos() }
        out.putAll(bound)
        out
    }
}
