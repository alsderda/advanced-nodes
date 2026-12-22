package alsderda.advancednodes.craft

import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentSerialization
import net.minecraft.network.codec.StreamCodec

/** What keeps something from working: a short [title], and in [details] what to do about it. */
data class Problem(val title: Component, val details: Component? = null) {

    /** The title and the details for a tooltip, see [wrap]. */
    fun lines(): List<String> = (listOf(title) + listOfNotNull(details)).flatMap { wrap(it.string) }

    companion object {
        /** [text] in lines of at most [width] characters, broken between words. */
        fun wrap(text: String, width: Int = 50): List<String> = text.lines().flatMap { line ->
            val out = ArrayList<String>()
            for (word in line.split(' ')) {
                if (out.isNotEmpty() && out.last().length + 1 + word.length <= width) out[out.lastIndex] += " $word" else out += word
            }
            out
        }

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, Problem> = StreamCodec.of(
            { buf, p ->
                ComponentSerialization.STREAM_CODEC.encode(buf, p.title)
                buf.writeBoolean(p.details != null)
                p.details?.let { ComponentSerialization.STREAM_CODEC.encode(buf, it) }
            },
            { buf ->
                val title = ComponentSerialization.STREAM_CODEC.decode(buf)
                Problem(title, if (buf.readBoolean()) ComponentSerialization.STREAM_CODEC.decode(buf) else null)
            },
        )

        fun writeOptional(buf: RegistryFriendlyByteBuf, problem: Problem?) {
            buf.writeBoolean(problem != null)
            problem?.let { STREAM_CODEC.encode(buf, it) }
        }

        fun readOptional(buf: RegistryFriendlyByteBuf): Problem? = if (buf.readBoolean()) STREAM_CODEC.decode(buf) else null
    }
}
