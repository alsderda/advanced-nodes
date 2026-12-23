package alsderda.advancednodes.meter

import alsderda.advancednodes.card.FluidRules
import damien.nodeworks.resource.FluidResourceType
import damien.nodeworks.resource.ResourceTypes
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.item.ItemStack

/** What an Advanced Storage Meter watches, an [item] or a [fluid] by its id, and how. The [threshold] is in
 *  millibuckets for a fluid. [channel] is a [damien.nodeworks.network.ChannelFilter.toNbtInt]. */
data class MeterSettings(val item: ItemStack, val fluid: String?, val threshold: Int, val channel: Int, val autocraft: Boolean) {

    val isFluid: Boolean get() = fluid != null

    fun of(item: ItemStack) = copy(item = item.copyWithCount(1), fluid = null, threshold = if (isFluid) convert(threshold, toFluid = false) else threshold)

    fun of(fluid: String) = copy(item = ItemStack.EMPTY, fluid = fluid, threshold = if (isFluid) threshold else convert(threshold, toFluid = true))

    /** The settings for the fluid in the bucket it watches, or for the bucket of the fluid. Null when there is no other. */
    fun counterpart(): MeterSettings? =
        if (fluid != null) FluidRules.bucketOf(fluid)?.let { of(it) } else FluidRules.fluidIn(item)?.let { of(it) }

    /** The settings with everything a client could have made up brought into range. */
    fun sane(): MeterSettings {
        val fluid = fluid?.takeIf(FluidResourceType::exists)
        return copy(
            item = if (fluid != null || item.isEmpty) ItemStack.EMPTY else item.copyWithCount(1), fluid = fluid,
            threshold = threshold.coerceIn(0, maxThreshold(fluid != null)),
        )
    }

    companion object {
        /** Nodeworks' own limit. */
        const val MAX_ITEMS = 1_000_000
        const val MAX_MILLIBUCKETS = 999_999_999

        fun maxThreshold(fluid: Boolean) = if (fluid) MAX_MILLIBUCKETS else MAX_ITEMS

        /** A [threshold] in buckets as one of the fluid in them, or back. */
        fun convert(threshold: Int, toFluid: Boolean): Int = FluidRules.convert(threshold, toFluid).coerceIn(0L, maxThreshold(toFluid).toLong()).toInt()

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, MeterSettings> = StreamCodec.of(
            { buf, s ->
                ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, s.item)
                buf.writeUtf(s.fluid ?: "", ResourceTypes.MAX_KEY)
                buf.writeVarInt(s.threshold)
                buf.writeVarInt(s.channel + 1)
                buf.writeBoolean(s.autocraft)
            },
            { buf ->
                MeterSettings(
                    ItemStack.OPTIONAL_STREAM_CODEC.decode(buf), buf.readUtf(ResourceTypes.MAX_KEY).ifEmpty { null },
                    buf.readVarInt(), buf.readVarInt() - 1, buf.readBoolean(),
                )
            },
        )
    }
}
