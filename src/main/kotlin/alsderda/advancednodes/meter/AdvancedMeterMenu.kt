package alsderda.advancednodes.meter

import alsderda.advancednodes.registry.AnMenus
import damien.nodeworks.screen.BlockBackedMenu
import net.minecraft.core.BlockPos
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.item.ItemStack

/** What the Advanced Storage Meter's screen starts from. Menu data always travels in a
 *  registry-aware buffer, the Nodeworks menu service just doesn't say so. */
data class MeterOpenData(val pos: BlockPos, val settings: MeterSettings) {
    companion object {
        val STREAM_CODEC: StreamCodec<FriendlyByteBuf, MeterOpenData> = StreamCodec.of(
            { buf, d ->
                buf.writeBlockPos(d.pos)
                MeterSettings.STREAM_CODEC.encode(buf as RegistryFriendlyByteBuf, d.settings)
            },
            { buf -> MeterOpenData(buf.readBlockPos(), MeterSettings.STREAM_CODEC.decode(buf as RegistryFriendlyByteBuf)) },
        )
    }
}

/** Nodeworks' Storage Meter menu can't be extended, and only takes items. The screen sends its settings itself. */
class AdvancedMeterMenu(syncId: Int, inventory: Inventory, val data: MeterOpenData) :
    AbstractContainerMenu(AnMenus.ADVANCED_STORAGE_METER, syncId), BlockBackedMenu {

    override val blockBackingPos: BlockPos get() = data.pos

    init {
        addStandardInventorySlots(inventory, INVENTORY_X, INVENTORY_Y)
    }

    /** The client changed something, it sends all settings each time. */
    fun apply(player: Player, settings: MeterSettings) {
        if (stillValid(player)) AdvancedMeter.of(player.level().getBlockEntity(data.pos))?.settings = settings
    }

    override fun quickMoveStack(player: Player, index: Int): ItemStack = ItemStack.EMPTY

    override fun stillValid(player: Player): Boolean =
        player.blockPosition().closerThan(data.pos, 8.0) && AdvancedMeter.of(player.level().getBlockEntity(data.pos)) != null

    companion object {
        const val INVENTORY_X = 9
        const val INVENTORY_Y = 109
    }
}
