package alsderda.advancednodes.compat.ae2

import alsderda.advancednodes.antenna.AdvancedAntenna
import appeng.api.config.Actionable
import appeng.api.config.PowerMultiplier
import appeng.api.networking.GridFlags
import appeng.api.networking.IGrid
import appeng.api.networking.IGridConnection
import appeng.api.networking.IGridNode
import appeng.api.networking.IGridNodeService
import appeng.api.networking.IGridService
import appeng.api.networking.IGridVisitor
import appeng.api.networking.crafting.ICraftingService
import appeng.api.networking.energy.IEnergyService
import appeng.api.networking.events.GridEvent
import appeng.api.networking.pathing.ChannelMode
import appeng.api.networking.pathing.ControllerState
import appeng.api.networking.pathing.IPathingService
import appeng.api.networking.security.IActionSource
import appeng.api.networking.storage.IStorageService
import appeng.api.stacks.AEItemKey
import appeng.api.util.AEColor
import com.google.gson.stream.JsonWriter
import damien.nodeworks.block.entity.BroadcastAntennaBlockEntity
import damien.nodeworks.network.NetworkSnapshot
import net.minecraft.CrashReportCategory
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import java.util.UUID

/**
 * What an Advanced Broadcast Antenna shows other mods in place of an ME network: the Nodeworks
 * network beside it, through AE2's public interfaces. It is no part of AE2's own grids: no
 * cable connects to it and it needs no power or channels. One per antenna, so that others can
 * hold on to it and see it go inactive.
 */
class AntennaGrid(val antenna: BroadcastAntennaBlockEntity) : IGrid {
    val node: IGridNode = Node()
    private val storage = AntennaStorage(this)
    private val crafting = AntennaCrafting(this)

    /** Asked often, so it may be up to a second behind. */
    val isActive: Boolean get() = network() != null

    internal fun network(): Pair<ServerLevel, NetworkSnapshot>? = AdvancedAntenna.network(antenna)

    /** The network for [source] to use, null when it can't now. AE2 leaves the range to the item, and few check
     *  it, so it is checked here for every player asking. A machine waits while the network is paused. */
    internal fun network(source: IActionSource): Pair<ServerLevel, NetworkSnapshot>? {
        val player = source.player().orElse(null)
        if (player != null && !AdvancedAntenna.reaches(antenna, player)) return null
        val (level, network) = network() ?: return null
        if (player != null) network.usedByPlayer(level) else if (network.isPaused(level)) return null
        return level to network
    }

    @Suppress("UNCHECKED_CAST")
    override fun <C : IGridService> getService(type: Class<C>): C = when (type) {
        IStorageService::class.java -> storage
        ICraftingService::class.java -> crafting
        IEnergyService::class.java -> Energy
        IPathingService::class.java -> Pathing
        else -> throw IllegalArgumentException("A Nodeworks network has no ${type.simpleName}")
    } as C

    override fun <T : GridEvent> postEvent(event: T): T = event
    override fun getMachineClasses(): Iterable<Class<*>> = emptyList()
    override fun getMachineNodes(type: Class<*>): Iterable<IGridNode> = emptyList()
    override fun <T : Any> getMachines(type: Class<T>): Set<T> = emptySet()
    override fun <T : Any> getActiveMachines(type: Class<T>): Set<T> = emptySet()
    override fun getNodes(): Iterable<IGridNode> = listOf(node)
    override fun isEmpty(): Boolean = false
    override fun getPivot(): IGridNode = node
    override fun size(): Int = 1
    override fun export(writer: JsonWriter) {
        writer.beginObject().endObject()
    }

    private inner class Node : IGridNode {
        override fun <T : IGridNodeService> getService(type: Class<T>): T? = null
        override fun getOwner(): Any = antenna
        override fun beginVisit(visitor: IGridVisitor) {
            visitor.visitNode(this)
        }
        override fun getGrid(): IGrid = this@AntennaGrid
        override fun getLevel(): ServerLevel = antenna.level as ServerLevel
        override fun getConnectedSides(): Set<Direction> = emptySet()
        override fun getInWorldConnections(): Map<Direction, IGridConnection> = emptyMap()
        override fun getConnections(): List<IGridConnection> = emptyList()
        override fun isActive(): Boolean = this@AntennaGrid.isActive
        override fun isOnline(): Boolean = isActive
        override fun hasGridBooted(): Boolean = true
        override fun isPowered(): Boolean = true
        override fun meetsChannelRequirements(): Boolean = true
        override fun hasFlag(flag: GridFlags): Boolean = false
        override fun getOwningPlayerId(): Int = -1
        override fun getOwningPlayerProfileId(): UUID? = null
        override fun getIdlePowerUsage(): Double = 0.0
        override fun getVisualRepresentation(): AEItemKey? = AEItemKey.of(antenna.blockState.block)
        override fun getGridColor(): AEColor = AEColor.TRANSPARENT
        override fun fillCrashReportCategory(category: CrashReportCategory) {
            category.setDetail("Advanced Broadcast Antenna", antenna.blockPos)
        }
        override fun getMaxChannels(): Int = 0
        override fun getUsedChannels(): Int = 0
    }

    /** Nothing here costs AE power, so whatever is asked for is there. */
    private object Energy : IEnergyService {
        override fun getIdlePowerUsage(): Double = 0.0
        override fun getChannelPowerUsage(): Double = 0.0
        override fun getAvgPowerUsage(): Double = 0.0
        override fun getAvgPowerInjection(): Double = 0.0
        override fun isNetworkPowered(): Boolean = true
        override fun injectPower(amount: Double, mode: Actionable): Double = amount
        override fun getStoredPower(): Double = 1_000_000.0
        override fun getMaxStoredPower(): Double = 1_000_000.0
        override fun getEnergyDemand(max: Double): Double = 0.0
        override fun extractAEPower(amount: Double, mode: Actionable, multiplier: PowerMultiplier): Double = amount
    }

    private object Pathing : IPathingService {
        override fun isNetworkBooting(): Boolean = false
        override fun getControllerState(): ControllerState = ControllerState.CONTROLLER_ONLINE
        override fun repath() = Unit
        override fun getChannelMode(): ChannelMode = ChannelMode.INFINITE
        override fun getUsedChannels(): Int = 0
    }
}
