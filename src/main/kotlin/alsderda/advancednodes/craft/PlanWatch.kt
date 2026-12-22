package alsderda.advancednodes.craft

import damien.nodeworks.script.cpu.CraftPlan
import java.lang.ref.WeakReference

/** Whether a craft found on a CPU after a reload finishes. The CPU has nobody to tell by then. */
class PlanWatch private constructor(plan: CraftPlan) {
    private val watched = WeakReference(plan)
    val plan: CraftPlan? get() = watched.get()
    val makes: Long = plan.rootCount
    var succeeded = false
        private set

    companion object {
        private val watches = ArrayList<PlanWatch>()

        fun on(plan: CraftPlan): PlanWatch = PlanWatch(plan).also { watches += it }

        fun isWatched(plan: CraftPlan): Boolean = watches.any { it.plan === plan }

        /** From the CPU, once it made all of [plan]. */
        @JvmStatic
        fun completed(plan: CraftPlan) {
            watches.removeIf {
                val watched = it.plan
                if (watched === plan) it.succeeded = true
                watched == null || watched === plan
            }
        }
    }
}
