package alsderda.advancednodes.handler

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Keeps every loaded [TagHandler]'s tag resolution current. A change
 * to an Advanced Processing Storage (a set added, removed, edited or retagged) marks the
 * tracker dirty and every Handler re-resolves on the next server tick.
 * A slower timer catches the rest: name bindings made elsewhere, chunks loading, storage
 * reached through pipes being rebuilt.
 */
object AdvancedHandlerTracker {
    /** How often, in ticks, a Handler re-resolves without being told to. */
    const val REFRESH_INTERVAL = 40L

    private val loaded: MutableSet<TagHandler> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var dirty = true

    /** Goes up with every [markDirty], for scripts, which look tags up when they need them. */
    val version: Int get() = changes.get()
    private val changes = AtomicInteger()

    fun add(handler: TagHandler) {
        if (loaded.add(handler)) dirty = true
    }

    fun remove(handler: TagHandler) {
        loaded.remove(handler)
    }

    /** A tagged set may have come, gone or changed its tag. */
    fun markDirty() {
        dirty = true
        changes.incrementAndGet()
    }

    fun tick(tick: Long) {
        if (!dirty && tick % REFRESH_INTERVAL != 0L) return
        dirty = false
        for (handler in loaded.toList()) {
            if (handler.gone) {
                loaded.remove(handler)
                continue
            }
            handler.refreshDerived()
        }
    }

    /** The loaded handlers in Tags mode on [networkId] holding [tag], for the claim rule. */
    fun tagOwners(networkId: UUID?, tag: String): List<TagHandler> {
        if (networkId == null || tag.isEmpty()) return emptyList()
        return loaded.filter { !it.gone && it.activeTag == tag && it.ownNetwork == networkId }
    }

    fun reset() {
        loaded.clear()
        dirty = true
    }
}
