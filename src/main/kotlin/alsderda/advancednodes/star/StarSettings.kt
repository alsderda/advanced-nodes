package alsderda.advancednodes.star

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import damien.nodeworks.card.StorageCard.Companion.FilterMode
import damien.nodeworks.card.StorageCard.Companion.NbtFilter
import damien.nodeworks.card.StorageCard.Companion.StackabilityFilter
import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.network.SetStorageCardFilterRulesPayload
import damien.nodeworks.script.RuleOptions
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.item.DyeColor

/** What a player sets on a Micro Star Storage: what it is for and its limit, and what a Storage Card would say
 *  about it. Unlike on a card, a whitelist without rules lets nothing in. */
data class StarSettings(
    val fluids: Boolean = false,
    val limit: StarLimit = StarLimit.BITS_32,
    val priority: Int = 0,
    val channel: DyeColor = DyeColor.WHITE,
    val mode: FilterMode = FilterMode.ALLOW,
    val data: NbtFilter = NbtFilter.ANY,
    val rules: List<String> = emptyList(),
    val pull: StarPull = StarPull.OFF,
) {
    /** The settings with everything a client could have made up brought into range. */
    fun sane() = copy(
        priority = priority.coerceIn(0, MAX_PRIORITY),
        rules = rules.map { it.trim() }.filter { it.isNotEmpty() && it.length <= MAX_RULE_LENGTH }.take(MAX_RULES),
    )

    /** These with only what a player changed from [shown] to [edited]. The rest may be someone else's newer change. */
    fun changed(shown: StarSettings, edited: StarSettings): StarSettings {
        fun <T> pick(of: (StarSettings) -> T) = of(if (of(shown) == of(edited)) this else edited)
        return StarSettings(
            pick { it.fluids }, pick { it.limit }, pick { it.priority }, pick { it.channel }, pick { it.mode }, pick { it.data },
            StarRules.merge(rules, shown.rules, edited.rules), pick { it.pull },
        )
    }

    /** A whitelist that names nothing. */
    val takesNothing: Boolean get() = mode == FilterMode.ALLOW && rules.all(RuleOptions::isExcept)

    /** The storage as the network sees it, with its [corner]. */
    fun card(corner: BlockPos) = StorageSideCapability(
        StarPos(corner), FACE, priority, if (takesNothing) FilterMode.DENY else mode, if (takesNothing) EVERYTHING else rules, StackabilityFilter.STACKABLE, data,
    )

    /** The filter for what [pull] brings because a rule names it, null when that is nothing. */
    fun pullsListed(): StorageSideCapability? = if (pull.listed && mode == FilterMode.ALLOW && !takesNothing) card(BlockPos.ZERO) else null

    /** The filter for more of what is inside. That needs no rule, but a rule can still keep it out. */
    fun pullsMore(): StorageSideCapability? = if (!pull.more) null
        else card(BlockPos.ZERO).copy(filterMode = mode, filterRules = if (mode == FilterMode.ALLOW) rules.filter(RuleOptions::isExcept) else rules)

    companion object {
        /** It is the same from every side. */
        val FACE = Direction.UP

        private val EVERYTHING = listOf("*")

        /** As a Storage Card's. */
        const val MAX_PRIORITY = 999
        const val MAX_RULES = SetStorageCardFilterRulesPayload.MAX_RULES
        const val MAX_RULE_LENGTH = SetStorageCardFilterRulesPayload.MAX_RULE_LENGTH

        private inline fun <reified T : Enum<T>> byName(): Codec<T> = Codec.STRING.xmap({ name -> enumValues<T>().firstOrNull { it.name == name } ?: enumValues<T>()[0] }, { it.name })

        val CODEC: Codec<StarSettings> = RecordCodecBuilder.create { i ->
            i.group(
                Codec.BOOL.optionalFieldOf("fluids", false).forGetter(StarSettings::fluids),
                byName<StarLimit>().optionalFieldOf("limit", StarLimit.BITS_32).forGetter(StarSettings::limit),
                Codec.INT.optionalFieldOf("priority", 0).forGetter(StarSettings::priority),
                DyeColor.CODEC.optionalFieldOf("channel", DyeColor.WHITE).forGetter(StarSettings::channel),
                byName<FilterMode>().optionalFieldOf("filterMode", FilterMode.ALLOW).forGetter(StarSettings::mode),
                byName<NbtFilter>().optionalFieldOf("filterNbt", NbtFilter.ANY).forGetter(StarSettings::data),
                Codec.STRING.listOf().optionalFieldOf("filterRules", emptyList()).forGetter(StarSettings::rules),
                byName<StarPull>().optionalFieldOf("pull", StarPull.OFF).forGetter(StarSettings::pull),
            ).apply(i, ::StarSettings)
        }

        val STREAM_CODEC: StreamCodec<FriendlyByteBuf, StarSettings> = StreamCodec.of(
            { buf, s ->
                buf.writeBoolean(s.fluids)
                buf.writeEnum(s.limit)
                buf.writeVarInt(s.priority)
                buf.writeEnum(s.channel)
                buf.writeEnum(s.mode)
                buf.writeEnum(s.data)
                buf.writeCollection(s.rules) { b, rule -> b.writeUtf(rule, MAX_RULE_LENGTH) }
                buf.writeEnum(s.pull)
            },
            { buf ->
                StarSettings(
                    buf.readBoolean(), buf.readEnum(StarLimit::class.java), buf.readVarInt(), buf.readEnum(DyeColor::class.java),
                    buf.readEnum(FilterMode::class.java), buf.readEnum(NbtFilter::class.java),
                    buf.readCollection(FriendlyByteBuf.limitValue({ ArrayList<String>(it) }, MAX_RULES)) { it.readUtf(MAX_RULE_LENGTH) },
                    buf.readEnum(StarPull::class.java),
                )
            },
        )
    }
}
