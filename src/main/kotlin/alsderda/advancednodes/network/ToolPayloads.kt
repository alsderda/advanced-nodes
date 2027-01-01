package alsderda.advancednodes.network

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.tool.CardPanel
import alsderda.advancednodes.tool.HoldColumn
import alsderda.advancednodes.tool.ToolSettings
import net.minecraft.core.BlockPos
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStackTemplate

private fun <T : CustomPacketPayload> type(path: String): CustomPacketPayload.Type<T> =
    CustomPacketPayload.Type(Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, path))

/** C2S: open the settings of the tool in the main hand. */
object OpenToolPayload : CustomPacketPayload {
    val TYPE: CustomPacketPayload.Type<OpenToolPayload> = type("tool_open")
    val CODEC: StreamCodec<FriendlyByteBuf, OpenToolPayload> = StreamCodec.unit(OpenToolPayload)
    override fun type() = TYPE
}

/** C2S: all settings of the tool whose screen is open. */
data class SetToolPayload(val containerId: Int, val settings: ToolSettings) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<SetToolPayload> = type("tool_settings")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, SetToolPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); ToolSettings.STREAM_CODEC.encode(buf, p.settings) },
            { buf -> SetToolPayload(buf.readVarInt(), ToolSettings.STREAM_CODEC.decode(buf)) },
        )
    }
    override fun type() = TYPE
}

/** C2S: the block to place with the tool in the main hand. */
data class SelectBlockPayload(val block: ItemStackTemplate) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<SelectBlockPayload> = type("tool_select")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, SelectBlockPayload> = CustomPacketPayload.codec(
            { p, buf -> ItemStackTemplate.STREAM_CODEC.encode(buf, p.block) },
            { buf -> SelectBlockPayload(ItemStackTemplate.STREAM_CODEC.decode(buf)) },
        )
    }
    override fun type() = TYPE
}

/** C2S: put the block at [pos] in a slot of the tool in the main hand. */
data class PickBlockPayload(val pos: BlockPos) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<PickBlockPayload> = type("tool_pick")
        val CODEC: StreamCodec<FriendlyByteBuf, PickBlockPayload> =
            StreamCodec.composite(BlockPos.STREAM_CODEC, PickBlockPayload::pos, ::PickBlockPayload)
    }
    override fun type() = TYPE
}

/** C2S: the click that placed [first] is still held and reached [cells], see [HoldColumn]. */
data class InstantPlacePayload(val first: BlockPos, val cells: List<BlockPos>) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<InstantPlacePayload> = type("tool_instant")
        val CODEC: StreamCodec<FriendlyByteBuf, InstantPlacePayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, InstantPlacePayload::first,
            BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list(HoldColumn.MAX_CELLS)), InstantPlacePayload::cells,
            ::InstantPlacePayload,
        )
    }
    override fun type() = TYPE
}

/** S2C: the click that should have placed [first] with instant placing on didn't. */
data class InstantMissedPayload(val first: BlockPos) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<InstantMissedPayload> = type("tool_instant_missed")
        val CODEC: StreamCodec<FriendlyByteBuf, InstantMissedPayload> =
            StreamCodec.composite(BlockPos.STREAM_CODEC, InstantMissedPayload::first, ::InstantMissedPayload)
    }
    override fun type() = TYPE
}

/** S2C: how many of [block] the network of the held tool has. */
data class ToolStatusPayload(val block: ItemStackTemplate, val connected: Boolean, val stored: Long, val crafting: Boolean) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<ToolStatusPayload> = type("tool_status")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, ToolStatusPayload> = CustomPacketPayload.codec(
            { p, buf ->
                ItemStackTemplate.STREAM_CODEC.encode(buf, p.block)
                buf.writeBoolean(p.connected)
                buf.writeVarLong(p.stored)
                buf.writeBoolean(p.crafting)
            },
            { buf -> ToolStatusPayload(ItemStackTemplate.STREAM_CODEC.decode(buf), buf.readBoolean(), buf.readVarLong(), buf.readBoolean()) },
        )
    }
    override fun type() = TYPE
}

/** S2C: the card panel of an open node screen, null for none. */
data class CardPanelPayload(val containerId: Int, val view: CardPanel.View?) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<CardPanelPayload> = type("card_panel")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, CardPanelPayload> = CustomPacketPayload.codec(
            { p, buf ->
                buf.writeVarInt(p.containerId)
                buf.writeBoolean(p.view != null)
                p.view?.let { CardPanel.View.STREAM_CODEC.encode(buf, it) }
            },
            { buf -> CardPanelPayload(buf.readVarInt(), if (buf.readBoolean()) CardPanel.View.STREAM_CODEC.decode(buf) else null) },
        )
    }
    override fun type() = TYPE
}

/** C2S: put a card from the card panel in the side of the node that is shown. */
data class TakeCardPayload(val containerId: Int, val card: ItemStackTemplate) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<TakeCardPayload> = type("card_panel_take")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, TakeCardPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); ItemStackTemplate.STREAM_CODEC.encode(buf, p.card) },
            { buf -> TakeCardPayload(buf.readVarInt(), ItemStackTemplate.STREAM_CODEC.decode(buf)) },
        )
    }
    override fun type() = TYPE
}

/** C2S: put the cards on the cursor, or [one] of them, in the network's storage. */
data class StoreCardPayload(val containerId: Int, val one: Boolean) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<StoreCardPayload> = type("card_panel_store")
        val CODEC: StreamCodec<FriendlyByteBuf, StoreCardPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); buf.writeBoolean(p.one) },
            { buf -> StoreCardPayload(buf.readVarInt(), buf.readBoolean()) },
        )
    }
    override fun type() = TYPE
}
