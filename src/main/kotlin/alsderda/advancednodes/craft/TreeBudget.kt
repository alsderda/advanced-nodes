package alsderda.advancednodes.craft

import damien.nodeworks.script.CraftTreeBuilder
import net.minecraft.core.component.DataComponentPatch
import org.slf4j.LoggerFactory

/**
 * Nodeworks plans every input slot of a Processing Set on its own, each with all that it needs in
 * turn. A few steps with many slots each make millions, the server stands still over it, and a
 * Stock Manager asks again after the restart. Past [MAX] the rest counts as missing, so the craft
 * is refused.
 */
object TreeBudget {
    const val MAX = 20_000
    private val logger = LoggerFactory.getLogger("advanced_nodes-craft")
    private var used = 0

    @JvmStatic
    fun start() {
        used = 0
    }

    /** What stands in for the next item to plan, null while there is room. */
    @JvmStatic
    fun next(itemId: String, count: Int, components: DataComponentPatch): CraftTreeBuilder.CraftTreeNode? {
        if (++used <= MAX) return null
        if (used == MAX + 1) logger.warn("A craft that needs {} takes more than {} steps to plan and is refused", itemId, MAX)
        return CraftTreeBuilder.CraftTreeNode(itemId, CraftOrder.nameOf(itemId).string, count, "missing", "", "recursion limit", 0, emptyList(), componentsPatch = components)
    }
}
