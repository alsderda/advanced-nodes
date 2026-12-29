package alsderda.advancednodes.star

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import damien.nodeworks.card.StorageCard
import net.minecraft.core.Direction
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.item.DyeColor

/** What a player sets on a Micro Star Storage. What may go in is up to its slots, see [StarSlots]: with [autoAccept]
 *  anything new takes a free one, without it only what already has one goes in. */
data class StarSettings(
    val fluids: Boolean = false,
    val limit: StarLimit = StarLimit.BITS_32,
    val priority: Int = 0,
    val channel: DyeColor = DyeColor.WHITE,
    val autoAccept: Boolean = false,
    /** Whether it brings what its slots are for from the other storages of its network. */
    val pull: Boolean = false,
) {
    /** The settings with everything a client could have made up brought into range. */
    fun sane() = copy(priority = priority.coerceIn(0, MAX_PRIORITY))

    /** These with only what a player changed from [shown] to [edited]. The rest may be someone else's newer change. */
    fun changed(shown: StarSettings, edited: StarSettings): StarSettings {
        fun <T> pick(of: (StarSettings) -> T) = of(if (of(shown) == of(edited)) this else edited)
        return StarSettings(pick { it.fluids }, pick { it.limit }, pick { it.priority }, pick { it.channel }, pick { it.autoAccept }, pick { it.pull })
    }

    /** The settings as they are saved. A storage from an older version can have a filter as a Storage Card has. Without
     *  any rules a blacklist takes everything, as [autoAccept] does. One with rules lets nothing new in, so what a
     *  player kept out stays out. [rules] is what its whitelist names, which gets slots. */
    class Saved(val settings: StarSettings, val rules: List<String> = emptyList()) {
        companion object {
            private const val PULL_ON = "BOTH"
            private const val PULL_OFF = "OFF"
            /** An old pull mode that did nothing for a blacklist. */
            private const val PULL_WHITELIST = "WHITELIST"

            private val WHITELIST = StorageCard.Companion.FilterMode.ALLOW.name
            private val BLACKLIST = StorageCard.Companion.FilterMode.DENY.name
            private val ANY_DATA = StorageCard.Companion.NbtFilter.ANY.name
            private val WITH_DATA = StorageCard.Companion.NbtFilter.HAS_DATA.name

            val CODEC: Codec<Saved> = RecordCodecBuilder.create { i ->
                i.group(
                    Codec.BOOL.optionalFieldOf("fluids", false).forGetter { it.settings.fluids },
                    Codec.STRING.xmap({ name -> StarLimit.entries.firstOrNull { it.name == name } ?: StarLimit.BITS_32 }, StarLimit::name)
                        .optionalFieldOf("limit", StarLimit.BITS_32).forGetter { it.settings.limit },
                    Codec.INT.optionalFieldOf("priority", 0).forGetter { it.settings.priority },
                    DyeColor.CODEC.optionalFieldOf("channel", DyeColor.WHITE).forGetter { it.settings.channel },
                    Codec.STRING.optionalFieldOf("filterMode", WHITELIST).forGetter { if (it.settings.autoAccept) BLACKLIST else WHITELIST },
                    Codec.STRING.optionalFieldOf("filterNbt", ANY_DATA).forGetter { ANY_DATA },
                    Codec.STRING.listOf().optionalFieldOf("filterRules", emptyList()).forGetter { it.rules },
                    Codec.STRING.optionalFieldOf("pull", PULL_OFF).forGetter { if (it.settings.pull) PULL_ON else PULL_OFF },
                ).apply(i) { fluids, limit, priority, channel, mode, data, rules, pull ->
                    val blacklist = mode == BLACKLIST
                    val settings = StarSettings(
                        fluids, limit, priority, channel, blacklist && rules.isEmpty() && data == ANY_DATA,
                        pull != PULL_OFF && !(blacklist && pull == PULL_WHITELIST),
                    )
                    Saved(settings, if (blacklist || data == WITH_DATA) emptyList() else rules)
                }
            }
        }
    }

    companion object {
        /** It is the same from every side. */
        val FACE = Direction.UP

        /** As a Storage Card's. */
        const val MAX_PRIORITY = 999

        val STREAM_CODEC: StreamCodec<FriendlyByteBuf, StarSettings> = StreamCodec.of(
            { buf, s ->
                buf.writeBoolean(s.fluids)
                buf.writeEnum(s.limit)
                buf.writeVarInt(s.priority)
                buf.writeEnum(s.channel)
                buf.writeBoolean(s.autoAccept)
                buf.writeBoolean(s.pull)
            },
            { buf ->
                StarSettings(buf.readBoolean(), buf.readEnum(StarLimit::class.java), buf.readVarInt(), buf.readEnum(DyeColor::class.java), buf.readBoolean(), buf.readBoolean())
            },
        )
    }
}
