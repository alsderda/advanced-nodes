package alsderda.advancednodes.node

import damien.nodeworks.compat.getBlockPosList
import damien.nodeworks.compat.getStringOrNull
import damien.nodeworks.compat.putBlockPosList
import damien.nodeworks.network.Connectable
import damien.nodeworks.network.NetworkSettingsRegistry
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.render.NodeConnectionRenderer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import java.util.UUID

/** A block of the add-on's own that joins a Nodeworks network through the pipes and blocks next to it. */
abstract class NetworkBlockEntity(type: BlockEntityType<*>, pos: BlockPos, state: BlockState) : BlockEntity(type, pos, state), Connectable {

    private val connections = LinkedHashSet<BlockPos>()
    override var blockDestroyed: Boolean = false
    override var networkId: UUID? = null
    /** One bit per direction, set where a wrench cut the pipe connection. */
    private var blockedPipes = 0

    private fun sync() {
        setChanged()
        level?.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    override fun getConnections(): Collection<BlockPos> = connections
    override fun hasConnection(pos: BlockPos): Boolean = pos in connections
    override fun addConnection(pos: BlockPos): Boolean = connections.add(pos).also { if (it) sync() }
    override fun removeConnection(pos: BlockPos): Boolean = connections.remove(pos).also { if (it) sync() }
    override fun forcedPipeBlocked(side: Direction): Boolean = blockedPipes shr side.ordinal and 1 != 0
    override fun toggleForcedPipeBlock(side: Direction) {
        blockedPipes = blockedPipes xor (1 shl side.ordinal)
        sync()
    }

    override fun setLevel(level: Level) {
        super.setLevel(level)
        if (level is ServerLevel) {
            NodeConnectionHelper.trackNode(level, worldPosition)
            NodeConnectionHelper.queueRevalidation(level, worldPosition)
        }
        NodeConnectionRenderer.trackConnectable(level, worldPosition, true)
    }

    override fun preRemoveSideEffects(pos: BlockPos, state: BlockState) {
        super.preRemoveSideEffects(pos, state)
        blockDestroyed = true
    }

    override fun setRemoved() {
        NodeConnectionRenderer.trackConnectable(level, worldPosition, false)
        (level as? ServerLevel)?.let {
            NodeConnectionHelper.removeAllConnections(it, this)
            NodeConnectionHelper.untrackNode(it, worldPosition)
        }
        super.setRemoved()
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        output.putBlockPosList("connections", connections)
        networkId?.let { output.putString("networkId", it.toString()) }
        if (blockedPipes != 0) output.putInt("forcedPipeBlocked", blockedPipes)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        connections.clear()
        connections.addAll(input.getBlockPosList("connections"))
        networkId = input.getStringOrNull("networkId")?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        blockedPipes = input.getIntOr("forcedPipeBlocked", 0) and 0x3F
        if (level != null) NetworkSettingsRegistry.notifyBlockSynced(worldPosition)
    }

    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = saveWithoutMetadata(registries)
    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)
}
