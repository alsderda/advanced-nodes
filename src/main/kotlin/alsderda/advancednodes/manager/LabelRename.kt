package alsderda.advancednodes.manager

import alsderda.advancednodes.card.CraftingCard
import alsderda.advancednodes.card.CraftingCardSettings
import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.handler.AdvancedHandlerTracker
import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.network.NetworkWalk
import alsderda.advancednodes.node.AdvancedNodeBlockEntity
import alsderda.advancednodes.tag.RecipeTags
import damien.nodeworks.block.entity.NodeBlockEntity
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel

/** Gives every set on a network that has one label another one, and the machines that handle it too. */
object LabelRename {
    /** [owner] has the new label already. Only one may, so [kept] machines stay on the old one. */
    data class Result(val sets: Int, val machines: Int, val kept: Int, val owner: String?)

    fun run(level: ServerLevel, manager: RecipeManagerBlockEntity, rawFrom: String, rawTo: String): Result? {
        val from = RecipeTags.normalize(rawFrom)
        val to = RecipeTags.normalize(rawTo)
        if (from.isEmpty() || to.isEmpty() || from == to) return null
        val network = NetworkWalk.members(level, manager.blockPos)
        val labeled = StoredSets.find(network).filterValues { AdvancedProcessingSet.isAdvanced(it) && AdvancedProcessingSet.getRecipeTag(it) == from }
        if (labeled.isEmpty()) return null
        val owner = AdvancedHandlerTracker.tagOwners(manager.networkId, to).firstOrNull()?.ownerLabel()

        // The sets go first: a machine looks its recipes up as soon as it has the new label, so none is without a machine in between.
        for ((place, set) in labeled) {
            StoredSets.storageWith(level, place, set)?.setItem(place.slot, set.copy().also { AdvancedProcessingSet.setRecipeTag(it, to) })
        }
        var machines = 0
        var kept = 0
        /** One that isn't in use only remembers its label, and can have one that is taken. */
        fun follows(inUse: Boolean): Boolean = (!inUse || owner == null).also { if (it) machines++ else kept++ }
        for (entity in network) {
            AdvancedHandler.of(entity)?.let {
                if (it.boundTag == from && it.ownNetwork == manager.networkId && follows(it.tagMode)) it.setBoundTag(to)
            }
            if (entity is AdvancedNodeBlockEntity) renameCards(entity, from, to, ::follows)
        }
        // Those left on the old label let go of its recipes now, or the owner of the new one would find them taken.
        for (machine in AdvancedHandlerTracker.tagOwners(manager.networkId, from)) machine.refreshDerived()
        return Result(labeled.size, machines, kept, owner)
    }

    private fun renameCards(node: AdvancedNodeBlockEntity, from: String, to: String, follows: (Boolean) -> Boolean) {
        for (index in 0 until NodeBlockEntity.TOTAL_SLOTS) {
            val card = node.getItem(index)
            val settings = CraftingCardSettings.of(card)
            if (card.item !is CraftingCard || settings.tag != from || !follows(settings.tagMode)) continue
            val side = Direction.entries[index / NodeBlockEntity.SLOTS_PER_SIDE]
            val slot = index % NodeBlockEntity.SLOTS_PER_SIDE
            val renamed = card.copy().also { CraftingCardSettings.set(it, settings.copy(tag = to)) }
            node.setStack(side, slot, renamed)
            // The node itself only looks at its cards on its next tick.
            node.runtime(side, slot)?.configure(renamed)
        }
    }
}
