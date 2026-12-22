package alsderda.advancednodes.stock

import alsderda.advancednodes.network.StockActionPayload
import alsderda.advancednodes.network.StockCraftablesPayload
import alsderda.advancednodes.network.StockViewPayload
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.script.BufferKey
import damien.nodeworks.script.NetworkInventoryCache
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate

/** The groups as the screen shows them, with how each item is doing. */
data class StockView(val groups: List<Group>, val maxCpus: Int, val running: Int, val cpus: Int) {
    data class Group(val group: StockGroup, val items: List<Item>)
    data class Item(val item: ItemStackTemplate, val state: StockState, val stored: Long, val problem: String)

    companion object {
        private const val MAX_PROBLEM = 200

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, StockView> = StreamCodec.of(
            { buf, v ->
                buf.writeVarInt(v.maxCpus)
                buf.writeVarInt(v.running)
                buf.writeVarInt(v.cpus)
                buf.writeVarInt(v.groups.size)
                for ((g, items) in v.groups) {
                    buf.writeVarInt(g.id)
                    buf.writeUtf(g.name)
                    buf.writeBoolean(g.enabled)
                    buf.writeVarInt(g.stock)
                    buf.writeVarInt(g.batch)
                    buf.writeVarInt(items.size)
                    for (i in items) {
                        ItemStackTemplate.STREAM_CODEC.encode(buf, i.item)
                        buf.writeEnum(i.state)
                        buf.writeVarLong(i.stored)
                        buf.writeUtf(i.problem.take(MAX_PROBLEM))
                    }
                }
            },
            { buf ->
                val maxCpus = buf.readVarInt()
                val running = buf.readVarInt()
                val cpus = buf.readVarInt()
                val groups = List(buf.readVarInt()) {
                    val g = StockGroup(buf.readVarInt(), buf.readUtf(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt())
                    val items = List(buf.readVarInt()) {
                        Item(ItemStackTemplate.STREAM_CODEC.decode(buf), buf.readEnum(StockState::class.java), buf.readVarLong(), buf.readUtf())
                    }
                    Group(g.copy(items = items.map { it.item }), items)
                }
                StockView(groups, maxCpus, running, cpus)
            },
        )

        fun of(entity: StockManagerBlockEntity, cpus: Int) = StockView(
            entity.settings.groups.map { g ->
                Group(g, g.items.map { item ->
                    val s = entity.status(item)
                    val state = s?.state ?: StockState.UNKNOWN
                    Item(item, state, s?.stored ?: 0L, if (state == StockState.PROBLEM) s?.problem.orEmpty() else "")
                })
            },
            entity.settings.maxCpus, entity.running, cpus,
        )
    }
}

/** An item the network can craft and how many it has. */
data class Craftable(val item: ItemStackTemplate, val stored: Long)

/** What a player can do in the screen. [group] and the other fields matter where noted. */
enum class StockAction {
    NEW,
    /** [StockActionPayload.group]. */
    DELETE,
    /** Name, stock and batch of the group. */
    EDIT,
    TOGGLE,
    /** Item and group. */
    ADD,
    REMOVE,
    /** [StockActionPayload.number] CPUs. */
    CPUS,
}

class StockManagerMenu(type: MenuType<*>, id: Int, private val inventory: Inventory, private val entity: StockManagerBlockEntity?) :
    AbstractContainerMenu(type, id) {

    // ---- Client: what the server sent last, with a count to notice news by.
    var view = StockView(emptyList(), 1, 0, 0)
        private set
    /** Whether [view] is the server's. It arrives after the screen opened. */
    var loaded = false
        private set
    var craftables: List<Craftable> = emptyList()
        private set
    var news = 0
        private set

    fun receive(view: StockView) {
        this.view = view
        loaded = true
        news++
    }

    fun receive(craftables: List<Craftable>) {
        this.craftables = craftables
        news++
    }

    // ---- Server
    private var ticks = 0
    private var sentRevision = -1
    private var sentView: StockView? = null
    private var sentCraftables: List<Craftable>? = null

    override fun stillValid(player: Player): Boolean = entity == null || entity.stillValid(player)
    override fun quickMoveStack(player: Player, index: Int): ItemStack = ItemStack.EMPTY

    override fun broadcastChanges() {
        super.broadcastChanges()
        val entity = entity ?: return
        val player = inventory.player as? ServerPlayer ?: return
        val level = entity.level as? ServerLevel ?: return
        val second = ticks++ % REFRESH_TICKS == 0
        if (!second && sentRevision == entity.revision) return
        sentRevision = entity.revision
        val snapshot = NetworkDiscovery.discoverNetwork(level, entity.blockPos)
        val view = StockView.of(entity, snapshot.cpus.size)
        if (view != sentView) {
            sentView = view
            send(player, StockViewPayload(containerId, view))
        }
        if (!second) return
        // The cache every open terminal uses, so the counts are the terminal's.
        val cache = NetworkInventoryCache.getOrCreate(level, entity.blockPos)
        val craftables = Craftables.on(level, snapshot).take(MAX_CRAFTABLES).map { Craftable(it, cache.variantCount(BufferKey.of(it.create()))) }
        if (craftables != sentCraftables) {
            sentCraftables = craftables
            send(player, StockCraftablesPayload(containerId, craftables))
        }
    }

    private fun send(player: ServerPlayer, payload: CustomPacketPayload) = player.connection.send(ClientboundCustomPayloadPacket(payload))

    fun act(player: Player, action: StockActionPayload) {
        val entity = entity ?: return
        if (!stillValid(player) || player.isSpectator) return
        val now = entity.settings
        val group = now.group(action.group)
        if (group == null && action.action != StockAction.NEW && action.action != StockAction.CPUS) return
        val item = action.item.takeIf { !it.isEmpty }?.let { StockSettings.key(it) }
        entity.change(when (action.action) {
            StockAction.NEW -> now.withNewGroup()
            StockAction.DELETE -> now.without(action.group)
            StockAction.EDIT -> now.edit(action.group) { it.copy(name = action.name, stock = action.number, batch = action.batch) }
            StockAction.TOGGLE -> now.edit(action.group) { it.copy(enabled = !it.enabled) }
            StockAction.ADD -> if (item == null || !craftable(entity, item)) now else now.withItem(action.group, item)
            StockAction.REMOVE -> now.edit(action.group) { it.copy(items = it.items - setOfNotNull(item)) }
            StockAction.CPUS -> now.copy(maxCpus = action.number.coerceIn(1, StockRules.MAX_CPUS))
        })
    }

    private fun craftable(entity: StockManagerBlockEntity, item: ItemStackTemplate): Boolean {
        val level = entity.level as? ServerLevel ?: return false
        return item in Craftables.on(level, NetworkDiscovery.discoverNetwork(level, entity.blockPos))
    }

    companion object {
        const val MAX_CRAFTABLES = 8192
        private const val REFRESH_TICKS = 20
    }
}
