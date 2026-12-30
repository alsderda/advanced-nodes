package alsderda.advancednodes.stock

import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.network.StockActionPayload
import alsderda.advancednodes.network.StockViewPayload
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.screen.InventoryTerminalMenu
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player

/** The groups as the screen shows them, with how each item is doing. */
data class StockView(val groups: List<Group>, val maxCpus: Int, val running: Int, val cpus: Int, val channel: ChannelFilter = ChannelFilter.All) {
    data class Group(val group: StockGroup, val items: List<Item>)
    data class Item(val item: CraftTarget, val state: StockState, val stored: Long, val problem: Problem?)

    companion object {
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, StockView> = StreamCodec.of(
            { buf, v ->
                buf.writeVarInt(v.maxCpus)
                buf.writeVarInt(v.running)
                buf.writeVarInt(v.cpus)
                buf.writeVarInt(v.channel.toNbtInt() + 1)
                buf.writeVarInt(v.groups.size)
                for ((g, items) in v.groups) {
                    buf.writeVarInt(g.id)
                    buf.writeUtf(g.name)
                    buf.writeBoolean(g.enabled)
                    buf.writeVarInt(g.stock)
                    buf.writeVarInt(g.batch)
                    buf.writeVarInt(items.size)
                    for (i in items) {
                        CraftTarget.STREAM_CODEC.encode(buf, i.item)
                        buf.writeEnum(i.state)
                        buf.writeVarLong(i.stored)
                        Problem.writeOptional(buf, i.problem)
                    }
                }
            },
            { buf ->
                val maxCpus = buf.readVarInt()
                val running = buf.readVarInt()
                val cpus = buf.readVarInt()
                val channel = ChannelFilter.fromNbtInt(buf.readVarInt() - 1)
                val groups = List(buf.readVarInt()) {
                    val g = StockGroup(buf.readVarInt(), buf.readUtf(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt())
                    val items = List(buf.readVarInt()) {
                        Item(CraftTarget.STREAM_CODEC.decode(buf), buf.readEnum(StockState::class.java), buf.readVarLong(), Problem.readOptional(buf))
                    }
                    Group(g.copy(items = items.map { it.item }), items)
                }
                StockView(groups, maxCpus, running, cpus, channel)
            },
        )

        fun of(entity: StockManagerBlockEntity, cpus: Int) = StockView(
            entity.settings.groups.map { g ->
                Group(g, g.items.map { item ->
                    val s = entity.status(item)
                    val state = s?.state ?: StockState.UNKNOWN
                    Item(item, state, s?.stored ?: 0L, if (state == StockState.PROBLEM) s?.problem else null)
                })
            },
            entity.settings.maxCpus, entity.running, cpus, entity.settings.channel,
        )
    }
}

/** What a player can do in the screen. [group] and the other fields matter where noted. */
enum class StockAction {
    /** Name. */
    NEW,
    /** [StockActionPayload.group]. */
    DELETE,
    /** One field of the group each, so two players with it open don't undo each other. */
    NAME,
    STOCK,
    BATCH,
    TOGGLE,
    /** Items and group. */
    ADD,
    REMOVE,
    /** [StockActionPayload.number] CPUs. */
    CPUS,
    /** [StockActionPayload.number] as a [ChannelFilter.toNbtInt]. */
    CHANNEL,
}

/**
 * Someone with a Stock Manager open. The menu is Nodeworks' own Inventory Terminal menu, which
 * sends what is stored on the Stock Manager's channel and what can be crafted. This sends the groups along with it.
 */
class StockViewer(private val entity: StockManagerBlockEntity, private val player: ServerPlayer, private val menu: InventoryTerminalMenu) {
    private var ticks = 0
    private var sentRevision = -1
    private var sentView: StockView? = null

    /** False once the screen is closed. */
    fun tick(level: ServerLevel): Boolean {
        if (player.containerMenu !== menu) return false
        if (!entity.stillValid(player)) {
            player.closeContainer()
            return false
        }
        if (menu.channel != entity.settings.channel) menu.selectChannel(entity.settings.channel)
        val second = ticks++ % REFRESH_TICKS == 0
        if (!second && sentRevision == entity.revision) return true
        sentRevision = entity.revision
        val view = StockView.of(entity, NetworkDiscovery.discoverNetwork(level, entity.blockPos).cpus.size)
        if (view != sentView) {
            sentView = view
            player.connection.send(ClientboundCustomPayloadPacket(StockViewPayload(menu.containerId, view)))
        }
        return true
    }

    companion object {
        private const val REFRESH_TICKS = 20

        private val WITHOUT_GROUP = setOf(StockAction.NEW, StockAction.CPUS, StockAction.CHANNEL)

        /** The Stock Manager [menu] was opened from, null for a terminal's own. */
        @JvmStatic
        fun managerOf(menu: InventoryTerminalMenu): StockManagerBlockEntity? =
            if (menu.hasCrystalSlot) null else menu.terminalPos?.let { menu.playerInventory.player.level().getBlockEntity(it) } as? StockManagerBlockEntity

        /** Do what [player] did on the Stock Manager they have open. */
        fun act(player: Player, action: StockActionPayload) {
            val menu = player.containerMenu as? InventoryTerminalMenu ?: return
            if (menu.containerId != action.containerId) return
            val entity = managerOf(menu) ?: return
            if (!entity.stillValid(player) || player.isSpectator) return
            val now = entity.settings
            val group = now.group(action.group)
            if (group == null && action.action !in WITHOUT_GROUP) return
            val items = action.items
            entity.change(when (action.action) {
                StockAction.NEW -> now.withNewGroup(action.name)
                StockAction.DELETE -> now.without(action.group)
                StockAction.NAME -> now.edit(action.group) { it.copy(name = action.name) }
                StockAction.STOCK -> now.edit(action.group) { it.copy(stock = action.number) }
                StockAction.BATCH -> now.edit(action.group) { it.copy(batch = action.number) }
                StockAction.TOGGLE -> now.edit(action.group) { it.copy(enabled = !it.enabled) }
                StockAction.ADD -> craftable(entity, items).fold(now) { to, item -> to.withItem(action.group, item) }
                StockAction.REMOVE -> now.edit(action.group) { it.copy(items = it.items - items.toSet()) }
                StockAction.CPUS -> now.copy(maxCpus = action.number.coerceIn(1, AnServerConfig.stockManager.maxCpus))
                StockAction.CHANNEL -> now.copy(channel = ChannelFilter.fromNbtInt(action.number))
            })
        }

        private fun craftable(entity: StockManagerBlockEntity, items: List<CraftTarget>): List<CraftTarget> {
            val level = entity.level as? ServerLevel ?: return emptyList()
            val all = Craftables.on(level, NetworkDiscovery.discoverNetwork(level, entity.blockPos))
            return items.filter { it in all }
        }
    }
}
