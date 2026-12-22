package alsderda.advancednodes.upgrade

import alsderda.advancednodes.antenna.AdvancedAntenna
import alsderda.advancednodes.registry.AnBlocks
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.script.cpu.BlockHandlerRegistry
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.ProblemReporter
import net.minecraft.world.Clearable
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.Property
import net.minecraft.world.level.storage.TagValueInput
import org.slf4j.LoggerFactory

/**
 * Swaps one Nodeworks block for its Advanced counterpart in place, keeping everything it saved: links, network ids, bound sets,
 * channels, settings and contents.
 */
object BlockUpgrade {
    private val logger = LoggerFactory.getLogger("advanced_nodes-upgrade")

    sealed interface Result {
        data class Upgraded(val target: UpgradeTarget) : Result
        data object NotUpgradable : Result
        data object Failed : Result
    }

    /** The block [state] becomes, null if it has no Advanced version. */
    fun upgraded(state: BlockState): BlockState? =
        UpgradeTarget.of(state.block)?.let { copyProperties(state, it.to.defaultBlockState()) }

    fun upgrade(level: ServerLevel, pos: BlockPos): Result =
        replace(level, pos) { state ->
            if (AnBlocks.isAdvancedAntenna(state.block)) AdvancedAntenna.replaceBase(level, pos, state)
            else level.setBlock(pos, state, Block.UPDATE_ALL)
        }

    internal fun replace(level: ServerLevel, pos: BlockPos, place: (BlockState) -> Boolean): Result {
        val oldState = level.getBlockState(pos)
        val target = UpgradeTarget.of(oldState.block) ?: return Result.NotUpgradable
        val oldEntity = level.getBlockEntity(pos) ?: return Result.NotUpgradable
        val registries = level.registryAccess()
        closeMenus(level, pos)
        val saved = oldEntity.saveWithoutMetadata(registries)
        // The contents move with the saved data. Emptied first, or removing the old block
        // would drop them too.
        (oldEntity as? Clearable)?.clearContent()
        val newState = copyProperties(oldState, target.to.defaultBlockState())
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
        logger.info("Advanced Upgrade at {}: {} -> {}", pos, BuiltInRegistries.BLOCK.getKey(oldState.block), BuiltInRegistries.BLOCK.getKey(newState.block))
        return Result.Upgraded(target)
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
