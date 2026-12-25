package alsderda.advancednodes.tool

import alsderda.advancednodes.registry.AnMenus
import damien.nodeworks.platform.PlatformServices
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack

/** What the tool's settings start from. [problem] ends the key `tool.problem.*`, empty when its network is in reach.
 *  [slots] is how many blocks fit. */
data class ToolOpenData(val tool: Item, val settings: ToolSettings, val slots: Int, val problem: String) {
    companion object {
        /** Menu data always travels in a registry-aware buffer, the Nodeworks menu service just doesn't say so. */
        val STREAM_CODEC: StreamCodec<FriendlyByteBuf, ToolOpenData> = StreamCodec.of(
            { buf, d ->
                Item.STREAM_CODEC.encode(buf as RegistryFriendlyByteBuf, d.tool.builtInRegistryHolder())
                ToolSettings.STREAM_CODEC.encode(buf, d.settings)
                buf.writeVarInt(d.slots)
                buf.writeUtf(d.problem)
            },
            { buf -> ToolOpenData(Item.STREAM_CODEC.decode(buf as RegistryFriendlyByteBuf).value(), ToolSettings.STREAM_CODEC.decode(buf), buf.readVarInt(), buf.readUtf()) },
        )
    }
}

/** The settings of the tool in the main hand. */
class ToolMenu(id: Int, private val inventory: Inventory, val data: ToolOpenData) : AbstractContainerMenu(AnMenus.TOOL, id) {

    /** The one these settings are for, not another that gets into the hand meanwhile. */
    private val tool = inventory.player.mainHandItem

    /** The client changed something, it sends all settings each time. */
    fun apply(player: Player, settings: ToolSettings) {
        if (stillValid(player)) ToolSettings.set(tool, settings.sane(ToolSettings.of(tool), data.tool as BuildTool, ToolEnchantments.slots(tool), player.registryAccess()))
    }

    /** The list of the Advanced Building Tool shows the inventory, which Minecraft only keeps up to date through the open menu. */
    override fun broadcastChanges() {
        super.broadcastChanges()
        inventory.player.inventoryMenu.broadcastChanges()
    }

    override fun quickMoveStack(player: Player, slot: Int): ItemStack = ItemStack.EMPTY

    override fun stillValid(player: Player): Boolean = player.mainHandItem === tool && tool.item === data.tool

    companion object {
        fun open(player: ServerPlayer) {
            val stack = player.mainHandItem
            val tool = stack.item as? BuildTool ?: return
            if (player.isSpectator || player.containerMenu !== player.inventoryMenu) return
            val data = ToolOpenData(tool, ToolSettings.of(stack), ToolEnchantments.slots(stack), ToolNetwork.find(player, stack).second)
            PlatformServices.menu.openExtendedMenu(player, stack.hoverName, data, ToolOpenData.STREAM_CODEC, { id, inv, _ -> ToolMenu(id, inv, data) })
        }
    }
}
