package alsderda.advancednodes.screen

import alsderda.advancednodes.tag.RecipeTags
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.InteractionHand

/** Open payload of the tag editor: which hand holds the set, its tag and the suggestions. */
data class TagEditorOpenData(
    val hand: InteractionHand,
    val recipeTag: String,
    val suggestions: RecipeTagSuggestions,
) {
    companion object {
        val STREAM_CODEC: StreamCodec<FriendlyByteBuf, TagEditorOpenData> =
            object : StreamCodec<FriendlyByteBuf, TagEditorOpenData> {
                override fun decode(buf: FriendlyByteBuf): TagEditorOpenData {
                    val hand = if (buf.readBoolean()) InteractionHand.OFF_HAND else InteractionHand.MAIN_HAND
                    val tag = RecipeTags.normalize(buf.readUtf(RecipeTags.MAX_LENGTH))
                    return TagEditorOpenData(hand, tag, RecipeTagSuggestions.decode(buf))
                }

                override fun encode(buf: FriendlyByteBuf, data: TagEditorOpenData) {
                    buf.writeBoolean(data.hand == InteractionHand.OFF_HAND)
                    buf.writeUtf(data.recipeTag, RecipeTags.MAX_LENGTH)
                    RecipeTagSuggestions.encode(buf, data.suggestions)
                }
            }
    }
}
