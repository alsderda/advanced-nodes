package alsderda.advancednodes.craft

import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.script.CraftTreeBuilder
import damien.nodeworks.script.NetworkStorageHelper
import damien.nodeworks.script.cpu.Operation
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack

/**
 * A craft is planned with what storage holds, but a slow CPU takes it only many ticks later.
 * Another craft planned in between counts on the same items and fails, though more of them
 * could be crafted.
 */
object IngredientWait {
    /** How long until an order that has to wait is looked at again. */
    const val TICKS = 10L

    /** Whether [count] of [item] needs stored items that a running craft has yet to take. */
    fun mustWait(level: ServerLevel, snapshot: NetworkSnapshot, item: ItemStack, count: Int): Boolean {
        val claimed = HashMap<String, Long>()
        for (info in snapshot.cpus) {
            if (!level.isLoaded(info.pos) || !level.shouldTickBlocksAt(info.pos)) continue
            val cpu = level.getBlockEntity(info.pos) as? CraftingCoreBlockEntity ?: continue
            if (!cpu.isFormed) continue
            for (op in cpu.scheduler.currentPlan?.ops.orEmpty()) {
                if (op is Operation.Pull && op.id !in cpu.scheduler.completedOpIds) claimed.merge(op.itemId, op.amount, Long::plus)
            }
        }
        if (claimed.isEmpty()) return false
        val needed = HashMap<String, Long>()
        fun add(node: CraftTreeBuilder.CraftTreeNode) {
            if (node.source == "storage") needed.merge(node.itemId, node.count.toLong(), Long::plus)
            node.children.forEach(::add)
        }
        add(CraftTreeBuilder.buildCraftTree(BuiltInRegistries.ITEM.getKey(item.item).toString(), count, level, snapshot, componentsPatch = item.componentsPatch))
        return needed.any { (id, amount) -> claimed[id]?.let { it + amount > NetworkStorageHelper.countItems(level, snapshot, id) } == true }
    }
}
