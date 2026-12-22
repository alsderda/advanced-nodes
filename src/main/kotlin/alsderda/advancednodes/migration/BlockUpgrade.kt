package alsderda.advancednodes.migration

import alsderda.advancednodes.antenna.AdvancedAntenna
import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.script.cpu.BlockHandlerRegistry
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.ProblemReporter
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.Property
import net.minecraft.world.level.storage.TagValueInput
import org.slf4j.LoggerFactory

/**
 * Swaps one Nodeworks block for its Advanced counterpart in place, keeping everything it saved: links, network ids, bound sets,
 * channels, Parallel, the old fork's Tags-mode and Distributed settings, and a storage's
 * sets. Sets carrying a tag from an earlier fork build become Advanced Processing Sets
 * (same data), see [MigrationRules.upgradesSet].
 */
object BlockUpgrade {
    private val logger = LoggerFactory.getLogger("advanced_nodes-upgrade")

    sealed interface Result {
        data class Upgraded(val target: MigrationRules.Target, val setsUpgraded: Int) : Result
        data object NotUpgradable : Result
        data object Failed : Result
    }

    /** The block [state] becomes, null if it has no Advanced version. */
    fun upgraded(state: BlockState): BlockState? =
        MigrationRules.targetFor(BuiltInRegistries.BLOCK.getKey(state.block).toString())?.let { upgraded(state, it) }

    private fun upgraded(state: BlockState, target: MigrationRules.Target): BlockState {
        val block: Block = when (target) {
            MigrationRules.Target.MULTI_PROCESSING_HANDLER -> AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER
            MigrationRules.Target.PROCESSING_STORAGE -> AnBlocks.ADVANCED_PROCESSING_STORAGE
            MigrationRules.Target.INSTRUCTION_STORAGE -> AnBlocks.ADVANCED_INSTRUCTION_STORAGE
            MigrationRules.Target.INVENTORY_TERMINAL -> AnBlocks.ADVANCED_TERMINAL
            MigrationRules.Target.NODE -> AnBlocks.ADVANCED_NODE
            MigrationRules.Target.BROADCAST_ANTENNA -> AnBlocks.ADVANCED_BROADCAST_ANTENNA
        }
        return copyProperties(state, block.defaultBlockState())
    }

    fun upgrade(level: ServerLevel, pos: BlockPos): Result =
        replace(level, pos) { state ->
            if (AnBlocks.isAdvancedAntenna(state.block)) AdvancedAntenna.replaceBase(level, pos, state)
            else level.setBlock(pos, state, Block.UPDATE_ALL)
        }

    internal fun replace(level: ServerLevel, pos: BlockPos, place: (BlockState) -> Boolean): Result {
        val oldState = level.getBlockState(pos)
        val id = BuiltInRegistries.BLOCK.getKey(oldState.block).toString()
        val target = MigrationRules.targetFor(id) ?: return Result.NotUpgradable
        val oldEntity = level.getBlockEntity(pos) ?: return Result.NotUpgradable
        val registries = level.registryAccess()
        closeMenus(level, pos)
        val saved = oldEntity.saveWithoutMetadata(registries)
        // The contents move with the saved data. Emptied first, or removing the old block
        // would drop them too.
        (oldEntity as? net.minecraft.world.Clearable)?.clearContent()
        val newState = upgraded(oldState, target)
        val newEntity = if (place(newState)) level.getBlockEntity(pos) else null
        if (newEntity == null) {
            // A rejected placement leaves the emptied original in the world. If
            // placement succeeded without creating its entity, put the original back.
            if (level.getBlockState(pos) == newState) level.setBlock(pos, oldState, Block.UPDATE_ALL)
            val original = level.getBlockEntity(pos)
            if (original != null && original.type === oldEntity.type) {
                ProblemReporter.ScopedCollector(original.problemPath(), logger).use { reporter ->
                    original.loadWithComponents(TagValueInput.create(reporter, registries, saved))
                }
                original.setChanged()
            } else {
                logger.error("Could not restore failed upgrade at {}, saved data: {}", pos, saved)
            }
            return Result.Failed
        }
        ProblemReporter.ScopedCollector(newEntity.problemPath(), logger).use { reporter ->
            newEntity.loadWithComponents(TagValueInput.create(reporter, registries, saved))
        }

        var setsUpgraded = 0
        if (newEntity is ProcessingStorageBlockEntity) {
            val slots = (0 until newEntity.containerSize).map { slot ->
                val stack = newEntity.getItem(slot)
                val ordinary = !stack.isEmpty && stack.item is ProcessingSet && !AdvancedProcessingSet.isAdvanced(stack)
                ordinary to (if (ordinary) AdvancedProcessingSet.getRecipeTag(stack) else "")
            }
            for (slot in MigrationRules.setsToUpgrade(slots)) {
                val stack = newEntity.getItem(slot)
                newEntity.setItem(slot, stack.transmuteCopy(AnItems.ADVANCED_PROCESSING_SET, stack.count))
                setsUpgraded++
            }
        }

        // Removing the old block entity took its laser links off the far ends. The new
        // one loaded them back, so put them back on the far ends too.
        val connectable = NodeConnectionHelper.getConnectable(level, pos)
        if (connectable != null) {
            for (other in connectable.getConnections().toList()) {
                if (!level.isLoaded(other)) continue
                val far = NodeConnectionHelper.getConnectable(level, other)
                if (far == null) connectable.removeConnection(other) else far.addConnection(pos)
            }
        }
        newEntity.setChanged()
        NodeConnectionHelper.propagateNetworkId(level, pos)
        if (newEntity is ProcessingHandlerBlockEntity) {
            NodeConnectionHelper.propagateNetworkId(level, pos.relative(newEntity.frontFace))
            BlockHandlerRegistry.syncFromBE(newEntity)
        }
        level.sendBlockUpdated(pos, newState, newState, Block.UPDATE_ALL)
        logger.info("Advanced Upgrade at {}: {} -> {}, {} sets upgraded", pos, id, BuiltInRegistries.BLOCK.getKey(newState.block), setsUpgraded)
        return Result.Upgraded(target, setsUpgraded)
    }

    /** An open screen would go on with the old block entity, and what is put in there is lost. Nodeworks'
     *  menus don't all tell which block they are for, so every player near enough to use it is asked to look again. */
    private fun closeMenus(level: ServerLevel, pos: BlockPos) {
        for (player in level.players().toList())
            if (player.containerMenu !== player.inventoryMenu && player.distanceToSqr(pos.center) < 16.0 * 16.0) player.closeContainer()
    }

    /** [to] with every property [from] shares with it (facing, waterlogged). */
    private fun copyProperties(from: BlockState, to: BlockState): BlockState {
        var state = to
        for (property in from.properties) {
            if (state.hasProperty(property)) state = copy(from, state, property)
        }
        return state
    }

    private fun <T : Comparable<T>> copy(from: BlockState, to: BlockState, property: Property<T>): BlockState =
        to.setValue(property, from.getValue(property))
}
