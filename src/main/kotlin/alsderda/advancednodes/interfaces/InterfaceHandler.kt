package alsderda.advancednodes.interfaces

import alsderda.advancednodes.handler.AdvancedHandler
import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.network.CardSnapshot
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.network.NodeSnapshot
import damien.nodeworks.platform.FluidStacks
import damien.nodeworks.resource.FluidResourceType
import damien.nodeworks.resource.Resource
import damien.nodeworks.screen.ProcessingHandlerServerLogic
import damien.nodeworks.script.BufferKey
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkStorageHelper
import java.util.UUID
import java.util.WeakHashMap
import net.minecraft.core.Direction
import net.minecraft.core.GlobalPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Containers
import net.minecraft.world.item.DyeColor
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.neoforged.neoforge.transfer.fluid.FluidResource
import net.neoforged.neoforge.transfer.item.ItemResource

/**
 * What an Advanced Interface Handler has on top of an [AdvancedHandler]: an inventory of its own, where the outputs of the
 * machines go. It passes them on right away, see [InterfaceHandlers.tick], and only holds what has nowhere to go.
 */
class InterfaceHandler(val handler: AdvancedHandler) {
    val entity get() = handler.entity
    val level get() = entity.level as? ServerLevel
    val subnet: UUID? get() = entity.microNetworkId

    val items = InterfaceBuffer(ItemResource.EMPTY, ITEM_SLOTS, "interfaceItems", ItemResource.CODEC, { if (it.isEmpty) 64 else it.maxStackSize }, ::keyOf, ::wants, entity::setChanged)
    val fluids = InterfaceBuffer(FluidResource.EMPTY, TANKS, "interfaceFluids", FluidResource.CODEC, { TANK_SIZE }, ::keyOf, ::wants, entity::setChanged)

    val isEmpty get() = items.used == 0 && fluids.used == 0

    /** Storage took nothing, so it isn't asked again before this game time. */
    private var retryAt = 0L

    val globalPos: GlobalPos? get() = entity.level?.let { GlobalPos.of(it.dimension(), entity.blockPos) }

    fun held(key: BufferKey.Key) = items.held(key) + fluids.held(key)

    private fun wants(key: BufferKey.Key, line: String): Boolean {
        val level = level ?: return false
        return WaitingCrafts.of(level.server).wants(this, key, line)
    }

    /** The names of the Storage Cards in front, for [CraftLines]. */
    private fun lineNames(): Set<String> {
        val level = level ?: return emptySet()
        return NetworkDiscovery.discoverNetwork(level, entity.blockPos.relative(entity.frontFace)).storageCards
            .mapNotNullTo(HashSet()) { card -> CraftLines.normalize(card.alias).takeIf { it != CraftLines.NONE } }
    }

    /** A name that no input card has is as good as none. */
    fun lineOf(name: String): String = if (name == CraftLines.NONE || name in lineNames()) name else CraftLines.NONE

    /** Passes on [count] of a slot to main storage, as much as fits. */
    private fun store(level: ServerLevel, network: NetworkSnapshot, slot: InterfaceBuffer<*>.Slot, count: Int): Int =
        when (val resource = slot.resource) {
            is ItemResource -> NetworkStorageHelper.insertItemStack(level, network, resource.toStack(count), NetworkInventoryCache.existing(network))
            is FluidResource -> NetworkStorageHelper.insertResource(level, network, resourceOf(resource), count.toLong()).toInt()
            else -> 0
        }

    /** Sends [surplus], what no craft waits for, to the storage of the main network. */
    fun storeAll(surplus: Map<InterfaceBuffer<*>.Slot, Int>) {
        val level = level ?: return
        if (surplus.isEmpty() || level.gameTime < retryAt) return
        val network = ProcessingHandlerServerLogic.parentSnapshot(level, entity)
        var moved = false
        if (!network.isCutOff) {
            items.closed = true
            fluids.closed = true
            try {
                for ((slot, count) in surplus) {
                    val stored = store(level, network, slot, count)
                    if (stored > 0) {
                        slot.take(stored)
                        moved = true
                    }
                }
            } finally {
                items.closed = false
                fluids.closed = false
            }
        }
        if (!moved) retryAt = level.gameTime + RETRY_TICKS
    }

    /** Ids of every ingredient of the recipes it handles, as in [BufferKey.Key.itemId] without data. */
    fun ingredients(): Set<String> {
        val level = level ?: return emptySet()
        val network = ProcessingHandlerServerLogic.parentSnapshot(level, entity)
        val names = handler.boundSetNames() + handler.derivedSetNames()
        ingredients?.let { if (it.network === network && it.names == names) return it.ids }
        val handled = names.toHashSet()
        val ids = HashSet<String>()
        for (api in network.processingApis.flatMap { it.apis }) {
            if (api.name !in handled) continue
            for (input in api.inputs) {
                ids += input.resource?.bare?.key ?: input.itemId
                if (api.fuzzy) ids += input.tagMembers()
            }
        }
        ingredients = Ingredients(network, names, ids)
        return ids
    }

    private class Ingredients(val network: NetworkSnapshot, val names: List<String>, val ids: Set<String>)
    private var ingredients: Ingredients? = null

    fun save(output: ValueOutput) {
        items.save(output)
        fluids.save(output)
    }

    fun load(input: ValueInput) {
        items.load(input)
        fluids.load(input)
    }

    /** The block is gone. Fluids have nowhere to go and are lost. */
    fun drop() {
        val level = level ?: return
        val pos = entity.blockPos
        for (slot in items.slots) {
            if (slot.isEmpty) continue
            Containers.dropItemStack(level, pos.x.toDouble(), pos.y.toDouble(), pos.z.toDouble(), slot.resource.toStack(slot.amount))
            slot.take(slot.amount)
        }
    }

    companion object {
        const val ITEM_SLOTS = 18
        const val TANKS = 8
        const val TANK_SIZE = 64_000
        private const val RETRY_TICKS = 20L

        fun keyOf(item: ItemResource): BufferKey.Key =
            BufferKey.Key(BuiltInRegistries.ITEM.getKey(item.item).toString(), BufferKey.componentsHash(item.toStack(1)))

        fun resourceOf(fluid: FluidResource) = Resource(FluidResourceType, FluidStacks.idOf(fluid.toStack(1)))

        fun keyOf(fluid: FluidResource): BufferKey.Key = BufferKey.Key(resourceOf(fluid).key, "")
    }
}

/** The loaded Interface Handlers. Those with the same network in front share their crafts. Server thread only. */
object InterfaceHandlers {
    private val loaded = LinkedHashMap<GlobalPos, InterfaceHandler>()

    fun add(handler: InterfaceHandler) {
        loaded[handler.globalPos ?: return] = handler
    }

    fun at(pos: GlobalPos): InterfaceHandler? = loaded[pos]?.takeIf { !it.entity.isRemoved }

    /** In the same order every time. */
    fun on(level: ServerLevel, subnet: UUID?): List<InterfaceHandler> =
        if (subnet == null || loaded.isEmpty()) emptyList()
        else loaded.values.filter { it.subnet == subnet && it.level === level && !it.entity.isRemoved }.sortedBy { it.entity.blockPos }

    /** [handler] and the others its crafts are shared with. */
    fun sharing(handler: InterfaceHandler): List<InterfaceHandler> {
        val level = handler.level ?: return listOf(handler)
        return on(level, handler.subnet).ifEmpty { listOf(handler) }
    }

    fun tick(server: net.minecraft.server.MinecraftServer) {
        loaded.values.removeIf { it.entity.isRemoved }
        val crafts = WaitingCrafts.of(server)
        crafts.update(server)
        for ((_, sharing) in loaded.values.filter { !it.isEmpty && it.level != null }.groupBy { it.subnet ?: it.globalPos!! }) crafts.deliver(sharing)
    }

    fun reset() {
        loaded.clear()
        views.clear()
    }

    private class View(val handlers: List<InterfaceHandler>, val color: DyeColor, val network: NetworkSnapshot)
    private val views = WeakHashMap<NetworkSnapshot, MutableMap<DyeColor, View>>()

    /**
     * Where a Transfer Card on [network] that extracts puts things. In front of an Interface Handler that is the handler,
     * not the Storage Cards that lead into the machines. Without an id, so nobody takes it for the storage of a network.
     */
    @JvmStatic
    fun extractingInto(level: ServerLevel, network: NetworkSnapshot, channel: ChannelFilter): NetworkSnapshot {
        val handlers = on(level, network.networkId)
        if (handlers.isEmpty()) return network
        val color = (channel as? ChannelFilter.Color)?.color ?: DyeColor.WHITE
        val byColor = views.getOrPut(network) { HashMap() }
        byColor[color]?.let { if (it.handlers == handlers) return it.network }
        val nodes = handlers.map { NodeSnapshot(it.entity.blockPos, mapOf(Direction.UP to listOf(card(it, color)))) }
        return NetworkSnapshot(nodes).also { byColor[color] = View(handlers, color, it) }
    }

    /** Stands for the inventory of [handler]. */
    fun card(handler: InterfaceHandler, color: DyeColor) =
        CardSnapshot(StorageSideCapability(handler.entity.blockPos, Direction.UP), null, 0, color)
}
