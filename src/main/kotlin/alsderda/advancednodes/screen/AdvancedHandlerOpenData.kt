package alsderda.advancednodes.screen

import alsderda.advancednodes.tag.RecipeTags
import damien.nodeworks.screen.MultiProcessingHandlerOpenData
import damien.nodeworks.screen.ProcessingHandlerOpenData
import net.minecraft.core.BlockPos
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.item.ItemStack

/**
 * Open payload of the Advanced Multi-Processing Handler screen: Nodeworks' Multi-Processing
 * Handler data (sets, claims, bound list, cap, channels) plus each set's tag, the tags on
 * the parent network and the Handler's Tags mode, tag and Distributed settings.
 */
data class AdvancedHandlerOpenData(
    val base: MultiProcessingHandlerOpenData,
    /** The tag of each of [base]'s sets, in order, empty for an untagged set and for one
     *  an antenna brings in, which no tag here can reach. */
    val setTags: List<String>,
    val tagMode: Boolean,
    val boundTag: String,
    val tags: List<TagEntry>,
) {
    val pos: BlockPos get() = base.pos

    /** One set with its claim and tag, as the screen lists it. */
    data class SetEntry(
        val set: ProcessingHandlerOpenData.AvailableSet,
        val claimedBy: String,
        val recipeTag: String,
    )

    /** One recipe tag on the parent network: how many sets carry it, the first few of
     *  their outputs to draw, and who else owns the tag, empty when nobody does. */
    data class TagEntry(
        val tag: String,
        val setCount: Int,
        val icons: List<ItemStack>,
        val claimedBy: String,
    )

    val sets: List<SetEntry>
        get() = base.sets.mapIndexed { i, e -> SetEntry(e.set, e.claimedBy, setTags.getOrElse(i) { "" }) }

    companion object {
        const val MAX_TAGS_ON_WIRE = 128
        const val MAX_TAG_ICONS = 6

        val STREAM_CODEC: StreamCodec<FriendlyByteBuf, AdvancedHandlerOpenData> =
            object : StreamCodec<FriendlyByteBuf, AdvancedHandlerOpenData> {
                override fun decode(buf: FriendlyByteBuf): AdvancedHandlerOpenData {
                    val base = MultiProcessingHandlerOpenData.STREAM_CODEC.decode(buf)
                    val setTagCount = buf.readVarInt().coerceIn(0, MultiProcessingHandlerOpenData.MAX_SETS_ON_WIRE)
                    val setTags = List(setTagCount) { buf.readUtf(RecipeTags.MAX_LENGTH) }
                    val tagMode = buf.readBoolean()
                    val boundTag = buf.readUtf(RecipeTags.MAX_LENGTH)
                    val tagCount = buf.readVarInt().coerceIn(0, MAX_TAGS_ON_WIRE)
                    val regBuf = buf as RegistryFriendlyByteBuf
                    val tags = List(tagCount) {
                        val tag = buf.readUtf(RecipeTags.MAX_LENGTH)
                        val setCount = buf.readVarInt()
                        val iconCount = buf.readVarInt().coerceIn(0, MAX_TAG_ICONS)
                        val icons = List(iconCount) { ItemStack.OPTIONAL_STREAM_CODEC.decode(regBuf) }
                        TagEntry(tag, setCount, icons, buf.readUtf(MultiProcessingHandlerOpenData.MAX_CLAIM))
                    }
                    return AdvancedHandlerOpenData(base, setTags, tagMode, boundTag, tags)
                }

                override fun encode(buf: FriendlyByteBuf, data: AdvancedHandlerOpenData) {
                    MultiProcessingHandlerOpenData.STREAM_CODEC.encode(buf, data.base)
                    val shown = minOf(data.base.sets.size, MultiProcessingHandlerOpenData.MAX_SETS_ON_WIRE)
                    buf.writeVarInt(shown)
                    for (i in 0 until shown) buf.writeUtf(data.setTags.getOrElse(i) { "" }, RecipeTags.MAX_LENGTH)
                    buf.writeBoolean(data.tagMode)
                    buf.writeUtf(data.boundTag, RecipeTags.MAX_LENGTH)
                    val tags = data.tags.take(MAX_TAGS_ON_WIRE)
                    buf.writeVarInt(tags.size)
                    val regBuf = buf as RegistryFriendlyByteBuf
                    for (entry in tags) {
                        buf.writeUtf(entry.tag, RecipeTags.MAX_LENGTH)
                        buf.writeVarInt(entry.setCount)
                        val icons = entry.icons.take(MAX_TAG_ICONS)
                        buf.writeVarInt(icons.size)
                        for (icon in icons) ItemStack.OPTIONAL_STREAM_CODEC.encode(regBuf, icon)
                        buf.writeUtf(entry.claimedBy.take(MultiProcessingHandlerOpenData.MAX_CLAIM), MultiProcessingHandlerOpenData.MAX_CLAIM)
                    }
                }
            }
    }
}
