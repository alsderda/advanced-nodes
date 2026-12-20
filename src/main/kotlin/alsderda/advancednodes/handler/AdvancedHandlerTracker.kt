package alsderda.advancednodes.handler

import alsderda.advancednodes.block.AdvancedMultiProcessingHandlerBlockEntity
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps every loaded Advanced Multi-Processing Handler's tag resolution current. A change
 * to an Advanced Processing Storage (a set added, removed, edited or retagged) marks the
 * tracker dirty and every Handler re-resolves on the next server tick with a fresh walk.
 * A slower timer catches the rest: name bindings made elsewhere, chunks loading, storage
 * reached through pipes being rebuilt.
 */
object AdvancedHandlerTracker {
    /** How often, in ticks, a Handler re-resolves without being told to. */
    const val REFRESH_INTERVAL = 40L

    private val loaded: MutableSet<AdvancedMultiProcessingHandlerBlockEntity> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var dirty = true

    fun add(handler: AdvancedMultiProcessingHandlerBlockEntity) {
        loaded.add(handler)
        dirty = true
    }

    fun remove(handler: AdvancedMultiProcessingHandlerBlockEntity) {
        loaded.remove(handler)
    }

    /** A tagged set may have come, gone or changed its tag. */
    fun markDirty() {
        dirty = true
    }

    fun tick(tick: Long) {
        val fresh = dirty
        if (!fresh && tick % REFRESH_INTERVAL != 0L) return
        dirty = false
        for (handler in loaded.toList()) {
            if (handler.isRemoved) {
                loaded.remove(handler)
                continue
            }
            handler.refreshDerived(fresh)
        }
    }

    /** The loaded Handlers in Tags mode on [networkId] holding [tag], for the claim rule. */
    fun tagOwners(networkId: java.util.UUID?, tag: String): List<AdvancedMultiProcessingHandlerBlockEntity> {
        if (networkId == null || tag.isEmpty()) return emptyList()
        return loaded.filter { !it.isRemoved && it.tagMode && it.boundTag == tag && it.networkId == networkId }
    }

    fun reset() {
        loaded.clear()
        dirty = true
    }
}
