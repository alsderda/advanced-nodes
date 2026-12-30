package alsderda.advancednodes.star

import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.network.StarListPayload
import alsderda.advancednodes.network.StarSuggestionsPayload
import alsderda.advancednodes.network.StarViewPayload
import alsderda.advancednodes.registry.AnMenus
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.BlockBackedMenu
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.StreamCodec
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.SimpleContainer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.transfer.fluid.FluidResource
import net.neoforged.neoforge.transfer.item.ItemResource
import net.neoforged.neoforge.transfer.resource.Resource

/** What the screen shows of a Micro Star Storage. It has slots for [used] kinds of items or fluids, the most of [item] or [fluid], and [count] of it. */
data class StarView(
    val stars: Int, val used: Int, val item: ItemResource, val fluid: FluidResource, val count: Long,
    val energy: Long, val capacity: Long, val cost: Long, val running: Boolean,
) {
    companion object {
        fun of(star: MicroStar): StarView {
            val contents = star.contents
            val largest = contents.largest
            return StarView(
                star.stars, contents.used, largest?.resource as? ItemResource ?: ItemResource.EMPTY,
                largest?.resource as? FluidResource ?: FluidResource.EMPTY, largest?.count ?: 0L,
                star.energy.stored, star.capacity, star.cost, star.running,
            )
        }

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, StarView> = StreamCodec.of(
            { buf, v ->
                for (number in intArrayOf(v.stars, v.used)) buf.writeVarInt(number)
                ItemResource.STREAM_CODEC.encode(buf, v.item)
                FluidResource.STREAM_CODEC.encode(buf, v.fluid)
                for (number in longArrayOf(v.count, v.energy, v.capacity, v.cost)) buf.writeVarLong(number)
                buf.writeBoolean(v.running)
            },
            { buf ->
                StarView(
                    buf.readVarInt(), buf.readVarInt(), ItemResource.STREAM_CODEC.decode(buf), FluidResource.STREAM_CODEC.decode(buf),
                    buf.readVarLong(), buf.readVarLong(), buf.readVarLong(), buf.readVarLong(), buf.readBoolean(),
                )
            },
        )
    }
}

/** One slot on the screen's list: what it is for and how much of it is inside. [missing] is the id of something that
 *  can't be read now, mostly because its mod is missing. */
data class StarEntry(
    val item: ItemResource = ItemResource.EMPTY, val fluid: FluidResource = FluidResource.EMPTY, val count: Long = 0L, val missing: String = "",
) {
    val resource: Resource get() = if (item.isEmpty) fluid else item
    val isFree: Boolean get() = resource.isEmpty && missing.isEmpty()

    companion object {
        val FREE = StarEntry()

        fun of(slot: StarSlots<*>.Slot): StarEntry {
            val unknown = slot.unknown
            val resource = slot.resource
            return when {
                unknown != null -> StarEntry(count = slot.held, missing = idOf(unknown))
                resource.isEmpty -> FREE
                resource is ItemResource -> StarEntry(item = resource, count = slot.count)
                else -> StarEntry(fluid = resource as FluidResource, count = slot.count)
            }
        }

        /** Something without data can be saved as only its id. */
        private fun idOf(unknown: CompoundTag): String = listOf("item", "fluid").firstNotNullOfOrNull { key ->
            unknown.getString(key).orElse(null) ?: unknown.getCompound(key).flatMap { it.getString("id") }.orElse(null)
        }?.take(MAX_ID) ?: "?"

        private const val MAX_ID = 256

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, StarEntry> = StreamCodec.of(
            { buf, e ->
                ItemResource.STREAM_CODEC.encode(buf, e.item)
                FluidResource.STREAM_CODEC.encode(buf, e.fluid)
                buf.writeVarLong(e.count)
                buf.writeUtf(e.missing, MAX_ID)
            },
            { buf -> StarEntry(ItemResource.STREAM_CODEC.decode(buf), FluidResource.STREAM_CODEC.decode(buf), buf.readVarLong(), buf.readUtf(MAX_ID)) },
        )
    }
}

/** What the screen starts from, without the list, which comes in parts right after. Menu data always travels in a registry-aware buffer, the Nodeworks menu
 *  service just doesn't say so. */
data class StarOpenData(val pos: BlockPos, val view: StarView, val settings: StarSettings) {
    companion object {
        val STREAM_CODEC: StreamCodec<FriendlyByteBuf, StarOpenData> = StreamCodec.of(
            { buf, d ->
                buf.writeBlockPos(d.pos)
                StarView.STREAM_CODEC.encode(buf as RegistryFriendlyByteBuf, d.view)
                StarSettings.STREAM_CODEC.encode(buf, d.settings)
            },
            { buf -> StarOpenData(buf.readBlockPos(), StarView.STREAM_CODEC.decode(buf as RegistryFriendlyByteBuf), StarSettings.STREAM_CODEC.decode(buf)) },
        )
    }
}

/** The Micro Star Storage's screen: a slot that turns Nether Stars into storage slots, and everything else in
 *  [view], [settings] and [entries], which the server keeps up to date. [star] is only there on the server. */
class MicroStarMenu(syncId: Int, private val inventory: Inventory, data: StarOpenData, private val star: MicroStar? = null) :
    AbstractContainerMenu(AnMenus.MICRO_STAR_STORAGE, syncId), BlockBackedMenu {

    private val pos = data.pos
    var view = data.view
    var settings = data.settings

    /** Its slots, in their order. On the server these are the ones the player was sent. */
    var entries: List<StarEntry> = emptyList()
        private set
    private var listAt = 0L

    /** What the client got for its last question about the network, null until all of it is there. */
    var suggestions: List<StarSuggestion>? = null
    private val arriving = ArrayList<StarSuggestion>()
    private var suggestAt = 0L

    override val blockBackingPos: BlockPos get() = pos

    private val input = object : SimpleContainer(1) {
        override fun setChanged() {
            super.setChanged()
            consume()
        }
    }

    init {
        addSlot(object : Slot(input, 0, STAR_X, STAR_Y) {
            override fun mayPlace(stack: ItemStack) = stack.`is`(AnServerConfig.microStar.slotItem) && StarRules.starsLeft(view.stars) > 0
        })
        addStandardInventorySlots(inventory, INVENTORY_X, INVENTORY_Y)
    }

    private fun consume() {
        val used = star?.addStars(input.getItem(0).count) ?: return
        if (used > 0) input.removeItem(0, used)
    }

    private fun mayChange(player: ServerPlayer) = !player.isSpectator && stillValid(player)

    /** The client changed something from what it had [shown]. */
    fun apply(player: ServerPlayer, shown: StarSettings, settings: StarSettings) {
        if (star == null || !mayChange(player)) return
        star.settings = star.settings.changed(shown, settings).sane()
        changed(player, star)
    }

    /** The client wants the slot at [index] to be for what [entry] is, or to be free of it when not [listed]. */
    fun list(player: ServerPlayer, index: Int, entry: StarEntry, listed: Boolean) {
        if (star == null || !mayChange(player)) return
        fun <R : Resource> change(slots: StarSlots<R>, resource: R) = if (listed) slots.list(resource, index) else slots.free(index, resource)
        if (if (star.settings.fluids) change(star.fluids, entry.fluid) else change(star.items, entry.item)) changed(player, star)
    }

    private fun changed(player: ServerPlayer, star: MicroStar) {
        listAt = 0L
        MicroStars.changed(player.level(), star)
    }

    /** The client asks what could go on the list. */
    fun suggest(player: ServerPlayer) {
        val now = player.level().gameTime
        if (star == null || now < suggestAt || !mayChange(player)) return
        suggestAt = now + SUGGEST_TICKS
        val parts = StarSuggestion.of(player.level(), star).chunked(LIST_PART).ifEmpty { listOf(emptyList()) }
        parts.forEachIndexed { i, part -> player.connection.send(StarSuggestionsPayload(containerId, i == 0, i == parts.lastIndex, part)) }
    }

    fun receive(part: List<StarSuggestion>, isFirst: Boolean, isLast: Boolean) {
        if (isFirst) arriving.clear()
        arriving += part
        if (isLast) suggestions = arriving.toList()
    }

    /** The client is told what changed on the list, which has [size] slots now. */
    fun show(size: Int, changed: Map<Int, StarEntry>) {
        entries = List(size) { changed[it] ?: entries.getOrNull(it) ?: StarEntry.FREE }
    }

    private fun sendList(star: MicroStar, player: ServerPlayer) {
        val now = player.level().gameTime
        if (now < listAt) return
        listAt = now + LIST_TICKS
        val next = star.contents.slots.map(StarEntry::of)
        val changed = next.indices.filter { next[it] != entries.getOrNull(it) }
        if (changed.isEmpty() && next.size == entries.size) return
        for (part in changed.chunked(LIST_PART).ifEmpty { listOf(emptyList()) }) player.connection.send(StarListPayload(containerId, next.size, part.associateWith(next::get)))
        entries = next
    }

    override fun broadcastChanges() {
        super.broadcastChanges()
        if (star == null) return
        val player = inventory.player as ServerPlayer
        sendList(star, player)
        val now = StarView.of(star)
        val changed = star.settings.takeIf { it != settings }
        if (now == view && changed == null) return
        view = now
        settings = star.settings
        player.connection.send(StarViewPayload(containerId, now, changed))
    }

    override fun quickMoveStack(player: Player, index: Int): ItemStack {
        val slot = slots.getOrNull(index)?.takeIf { it.hasItem() } ?: return ItemStack.EMPTY
        val stack = slot.item
        val before = stack.copy()
        if (!(if (index == 0) moveItemStackTo(stack, 1, slots.size, true) else moveItemStackTo(stack, 0, 1, false))) return ItemStack.EMPTY
        if (stack.isEmpty) slot.set(ItemStack.EMPTY) else slot.setChanged()
        return before
    }

    override fun removed(player: Player) {
        super.removed(player)
        if (star != null) clearContainer(player, input)
    }

    override fun stillValid(player: Player): Boolean {
        val level = player.level() as? ServerLevel ?: return true
        return star?.corner != null && MicroStars.of(level).at(pos) === star && player.blockPosition().closerThan(pos, 8.0)
    }

    companion object {
        const val STAR_X = 150
        const val STAR_Y = 27
        const val INVENTORY_X = 9
        const val INVENTORY_Y = 150

        /** A busy network changes many counts every tick, and nobody can read them that fast. */
        private const val LIST_TICKS = 5L
        /** How many slots go into one packet, some items have a lot of data. */
        private const val LIST_PART = 32
        /** The least time between two questions about the network. */
        private const val SUGGEST_TICKS = 10L

        fun open(player: ServerPlayer, pos: BlockPos, star: MicroStar) {
            val data = StarOpenData(pos, StarView.of(star), star.settings)
            PlatformServices.menu.openExtendedMenu(
                player, Component.translatable("block.advanced_nodes.micro_star_storage"), data, StarOpenData.STREAM_CODEC,
                { syncId, inventory, _ -> MicroStarMenu(syncId, inventory, data, star) },
            )
        }
    }
}
