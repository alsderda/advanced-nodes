package alsderda.advancednodes.star

import alsderda.advancednodes.network.StarViewPayload
import alsderda.advancednodes.registry.AnMenus
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.BlockBackedMenu
import net.minecraft.core.BlockPos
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
import net.minecraft.world.item.Items
import net.neoforged.neoforge.transfer.fluid.FluidResource
import net.neoforged.neoforge.transfer.item.ItemResource

/** What the screen shows of a Micro Star Storage. It has the most of [item] or [fluid], and [count] of it. */
data class StarView(
    val stars: Int, val slots: Int, val used: Int, val item: ItemResource, val fluid: FluidResource, val count: Long,
    val energy: Long, val capacity: Long, val cost: Long, val running: Boolean,
) {
    companion object {
        fun of(star: MicroStar): StarView {
            val contents = star.contents
            val largest = contents.largest
            return StarView(
                star.stars, contents.size(), contents.used, largest?.resource as? ItemResource ?: ItemResource.EMPTY,
                largest?.resource as? FluidResource ?: FluidResource.EMPTY, largest?.count ?: 0L,
                star.energy.stored, star.capacity, star.cost, star.running,
            )
        }

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, StarView> = StreamCodec.of(
            { buf, v ->
                for (number in intArrayOf(v.stars, v.slots, v.used)) buf.writeVarInt(number)
                ItemResource.STREAM_CODEC.encode(buf, v.item)
                FluidResource.STREAM_CODEC.encode(buf, v.fluid)
                for (number in longArrayOf(v.count, v.energy, v.capacity, v.cost)) buf.writeVarLong(number)
                buf.writeBoolean(v.running)
            },
            { buf ->
                StarView(
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), ItemResource.STREAM_CODEC.decode(buf), FluidResource.STREAM_CODEC.decode(buf),
                    buf.readVarLong(), buf.readVarLong(), buf.readVarLong(), buf.readVarLong(), buf.readBoolean(),
                )
            },
        )
    }
}

/** What the screen starts from. Menu data always travels in a registry-aware buffer, the Nodeworks menu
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
 *  [view] and [settings], which the server keeps up to date. [star] is only there on the server. */
class MicroStarMenu(syncId: Int, private val inventory: Inventory, data: StarOpenData, private val star: MicroStar? = null) :
    AbstractContainerMenu(AnMenus.MICRO_STAR_STORAGE, syncId), BlockBackedMenu {

    private val pos = data.pos
    var view = data.view
    var settings = data.settings

    override val blockBackingPos: BlockPos get() = pos

    private val input = object : SimpleContainer(1) {
        override fun setChanged() {
            super.setChanged()
            consume()
        }
    }

    init {
        addSlot(object : Slot(input, 0, STAR_X, STAR_Y) {
            override fun mayPlace(stack: ItemStack) = stack.`is`(Items.NETHER_STAR) && view.stars < StarRules.MAX_STARS
        })
        addStandardInventorySlots(inventory, INVENTORY_X, INVENTORY_Y)
    }

    private fun consume() {
        val used = star?.addStars(input.getItem(0).count) ?: return
        if (used > 0) input.removeItem(0, used)
    }

    /** The client changed something from what it had [shown]. */
    fun apply(player: ServerPlayer, shown: StarSettings, settings: StarSettings) {
        if (star == null || player.isSpectator || !stillValid(player)) return
        star.settings = star.settings.changed(shown, settings).sane()
        // What is in the slot can make a slot of the other kind.
        consume()
        MicroStars.changed(player.level(), star)
    }

    override fun broadcastChanges() {
        super.broadcastChanges()
        if (star == null) return
        val now = StarView.of(star)
        val changed = star.settings.takeIf { it != settings }
        if (now == view && changed == null) return
        view = now
        settings = star.settings
        (inventory.player as ServerPlayer).connection.send(StarViewPayload(containerId, now, changed))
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
        const val INVENTORY_Y = 129

        fun open(player: ServerPlayer, pos: BlockPos, star: MicroStar) {
            val data = StarOpenData(pos, StarView.of(star), star.settings)
            PlatformServices.menu.openExtendedMenu(
                player, Component.translatable("block.advanced_nodes.micro_star_storage"), data, StarOpenData.STREAM_CODEC,
                { syncId, inventory, _ -> MicroStarMenu(syncId, inventory, data, star) },
            )
        }
    }
}
