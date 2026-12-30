package alsderda.advancednodes.card

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.text
import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.craft.CraftTarget
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import damien.nodeworks.platform.Refusals
import damien.nodeworks.screen.widget.RelDir
import damien.nodeworks.script.FilterRule
import damien.nodeworks.script.RuleOptions
import damien.nodeworks.script.matches
import net.minecraft.core.HolderLookup
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.Registry
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.Items
import java.util.Optional

enum class TransferMode {
    /** Network to block, as much as fits. */
    INSERT,
    /** Block to network. */
    EXTRACT,
    /** Network to block, up to an amount per item. */
    STOCK;

    val title: Component get() = text("transfer_card.mode.${name.lowercase()}")
}

/** Insert and Stock: whether listed items are crafted. */
enum class CraftMode {
    NEVER,
    /** What the network's storage lacks. */
    MISSING,
    /** All of it, what is in storage already stays there. */
    ALWAYS;

    val title: Component get() = text("transfer_card.craft.${name.lowercase()}")
}

/** What a card can move, each on or off. The names are saved. */
enum class TransferType {
    ITEM,
    FLUID;

    val title: Component get() = text("transfer_card.type.${name.lowercase()}")

    companion object {
        fun of(rule: String): TransferType = if (FluidRules.isFluid(rule)) FLUID else ITEM
    }
}

/** What an Advanced Transfer Card does. Its channel is stored as every card's is. */
data class TransferSettings(
    val mode: TransferMode = TransferMode.INSERT,
    val craft: CraftMode = CraftMode.NEVER,
    val interval: Int = DEFAULT_INTERVAL,
    /** The side of the block to use, null for the one the card touches. */
    val face: RelDir? = null,
    /** 0 ignored, 1 only without a signal, 2 only with one, as on Nodeworks' chests. */
    val redstone: Int = 0,
    /** Extract: spread each stack over the Storage Cards. */
    val roundRobin: Boolean = false,
    val entries: List<Entry> = emptyList(),
    /** Rules for other types stay on the list and do nothing. */
    val types: Set<TransferType> = DEFAULT_TYPES,
) {
    /** One line of the list, and the amount to stock or to craft at a time. Either one [item],
     *  or a [rule] as Nodeworks' chests take them, such as `#minecraft:logs`. The amount of a
     *  rule counts everything it matches together. A rule for fluids, see [FluidRules], has its
     *  amount in millibuckets. The [options] are what Nodeworks writes in front of a rule. */
    data class Entry(val item: ItemStackTemplate?, val amount: Int, val rule: String = "", val options: RuleOptions = RuleOptions.NONE) {
        constructor(rule: String, amount: Int, options: RuleOptions = RuleOptions.NONE) : this(null, amount, rule, options)

        val type: TransferType get() = if (item != null) TransferType.ITEM else TransferType.of(rule)
        val isFluid: Boolean get() = type == TransferType.FLUID
        /** Whether it is a rule for items that can match many. */
        val isBroad: Boolean = item == null && !FluidRules.isFluid(rule) && Refusals.isBroad(rule)

        /** The one item it names. An [item] without data stands for any variant, so a rule for only the plain one,
         *  with empty brackets, is no [item]. */
        val single: ItemStackTemplate? = item ?: rule.takeIf { it.endsWith(NO_DATA) && !FluidRules.isFluid(it) }
            ?.let { Identifier.tryParse(it.removeSuffix(NO_DATA)) }?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) }
            ?.takeIf { it !== Items.AIR }?.let { ItemStackTemplate(it) }

        /** The one item or fluid it names, null for a tag or pattern and for one that only leaves something out. */
        val target: CraftTarget? get() = if (options.except) null
            else single?.let { CraftTarget(it) } ?: FluidRules.fluidOf(rule)?.let { CraftTarget(FluidRules.resource(it)) }

        /** Which fluids it matches, by id. */
        fun fluidMatcher(registries: HolderLookup.Provider): (String) -> Boolean = FluidRules.matcher(rule, registries)

        /** What it is about, also for one that leaves just that out. */
        fun matcher(registries: HolderLookup.Provider): (ItemStack) -> Boolean {
            val single = single
            if (single != null) {
                val anyData = item != null && item.components().isEmpty
                return { it.`is`(single.item()) && (anyData || options.sameData(it.componentsPatch, single.components())) && options.allows(it) }
            }
            val filter = FilterRule.parse(options.copy(except = false, keep = 0).prefix() + rule, registries)
            return { filter.matches(it) }
        }

        /** The item's or fluid's name, or the rule as typed. */
        fun name(): Component = item?.create()?.hoverName ?: FluidRules.fluidOf(rule)?.let(FluidRules::nameOf) ?: Component.literal(rule)

        internal fun sane(): Entry? {
            val amount = amount.coerceAtLeast(1)
            if (item != null) return Entry(item.withCount(1), amount, options = options)
            val rule = rule.trim()
            return if (rule.isEmpty() || rule.length > MAX_RULE_LENGTH) null else Entry(rule, amount, options)
        }

        companion object {
            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, Entry> = StreamCodec.of(
                { buf, e ->
                    buf.writeBoolean(e.item != null)
                    if (e.item != null) ItemStackTemplate.STREAM_CODEC.encode(buf, e.item) else buf.writeUtf(e.rule, MAX_RULE_LENGTH)
                    buf.writeVarInt(e.amount)
                    buf.writeUtf(e.options.prefix(), MAX_OPTIONS_LENGTH)
                },
                { buf ->
                    val item = if (buf.readBoolean()) ItemStackTemplate.STREAM_CODEC.decode(buf) else null
                    val rule = if (item == null) buf.readUtf(MAX_RULE_LENGTH) else ""
                    Entry(item, buf.readVarInt(), rule, RuleOptions.split(buf.readUtf(MAX_OPTIONS_LENGTH)).first)
                },
            )
        }
    }

    /** Not below the server's minimum. */
    val runInterval: Int get() = interval.coerceAtLeast(AnServerConfig.advancedTransferCard.minInterval)

    /** The rules that say what to move, without those that only leave something out. */
    val wanted: List<Entry> get() = entries.filterNot { it.options.except }

    /** The settings with everything a client could have made up brought into range. */
    fun sane(): TransferSettings = copy(
        interval = interval.coerceIn(1, MAX_INTERVAL),
        redstone = redstone.coerceIn(0, 2),
        entries = entries.mapNotNull(Entry::sane).take(MAX_RULES),
    )

    companion object {
        /** Enough for a wall of drawers with a rule each. Clients send the list, so it needs an end. */
        const val MAX_RULES = 512
        /** Behind an id for the item without any data. */
        const val NO_DATA = "[]"
        const val MAX_RULE_LENGTH = 2048
        /** More than all options together take. */
        private const val MAX_OPTIONS_LENGTH = 256
        const val DEFAULT_INTERVAL = 20
        const val MAX_INTERVAL = 600

        val DEFAULT_TYPES: Set<TransferType> = setOf(TransferType.ITEM)

        private val TYPES = TransferType.entries
        private val MODES = TransferMode.entries
        private val CRAFTS = CraftMode.entries
        private val FACES = RelDir.entries

        private val READABLE_ENTRY_CODEC: Codec<Entry> = RecordCodecBuilder.create { i ->
            i.group(
                ItemStackTemplate.CODEC.optionalFieldOf("item").forGetter { Optional.ofNullable(it.item) },
                Codec.INT.fieldOf("amount").forGetter(Entry::amount),
                Codec.STRING.optionalFieldOf("rule", "").forGetter(Entry::rule),
                Codec.STRING.optionalFieldOf("options", "").forGetter { it.options.prefix() },
            ).apply(i) { item, amount, rule, options -> Entry(item.orElse(null), amount, rule, RuleOptions.split(options).first) }
        }

        /** Without its mod an item can't be read. Its rule must stay on the list, or a card that extracts would
         *  take everything instead. The brackets make it match nothing, also not other variants of the item. */
        private val LOST_ENTRY_CODEC: Codec<Entry> = RecordCodecBuilder.create { i ->
            i.group(
                Codec.STRING.fieldOf("id").codec().fieldOf("item").forGetter { it.rule },
                Codec.INT.fieldOf("amount").forGetter(Entry::amount),
                Codec.STRING.optionalFieldOf("options", "").forGetter { it.options.prefix() },
            ).apply(i) { id, amount, options -> Entry("$id[?]", amount, RuleOptions.split(options).first) }
        }

        private val ENTRY_CODEC: Codec<Entry> = Codec.withAlternative(READABLE_ENTRY_CODEC, LOST_ENTRY_CODEC)

        /** It was only on or off at first. */
        private val CRAFT_CODEC: Codec<CraftMode> = Codec.withAlternative(
            Codec.STRING.xmap({ name -> CRAFTS.firstOrNull { it.name == name } ?: CraftMode.NEVER }, { it.name }),
            Codec.BOOL.xmap({ if (it) CraftMode.MISSING else CraftMode.NEVER }, { it != CraftMode.NEVER }),
        )

        private val TYPES_CODEC: Codec<Set<TransferType>> =
            Codec.STRING.listOf().xmap({ names -> TYPES.filterTo(LinkedHashSet()) { it.name in names } }, { types -> types.map { it.name }.sorted() })

        val CODEC: Codec<TransferSettings> = RecordCodecBuilder.create { i ->
            i.group(
                Codec.STRING.optionalFieldOf("mode", TransferMode.INSERT.name).forGetter { it.mode.name },
                CRAFT_CODEC.optionalFieldOf("craft", CraftMode.NEVER).forGetter(TransferSettings::craft),
                Codec.INT.optionalFieldOf("interval", DEFAULT_INTERVAL).forGetter(TransferSettings::interval),
                Codec.STRING.optionalFieldOf("face", "").forGetter { it.face?.name.orEmpty() },
                Codec.INT.optionalFieldOf("redstone", 0).forGetter(TransferSettings::redstone),
                Codec.BOOL.optionalFieldOf("round_robin", false).forGetter(TransferSettings::roundRobin),
                ENTRY_CODEC.listOf().optionalFieldOf("entries", emptyList()).forGetter(TransferSettings::entries),
                TYPES_CODEC.optionalFieldOf("types", DEFAULT_TYPES).forGetter(TransferSettings::types),
            ).apply(i) { mode, craft, interval, face, redstone, roundRobin, entries, types ->
                TransferSettings(MODES.firstOrNull { it.name == mode } ?: TransferMode.INSERT, craft, interval,
                    FACES.firstOrNull { it.name == face }, redstone, roundRobin, entries, types).sane()
            }
        }

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, TransferSettings> = StreamCodec.of(
            { buf, s ->
                buf.writeVarInt(s.mode.ordinal)
                buf.writeVarInt(s.craft.ordinal)
                buf.writeVarInt(s.interval)
                buf.writeVarInt((s.face?.ordinal ?: -1) + 1)
                buf.writeVarInt(s.redstone)
                buf.writeBoolean(s.roundRobin)
                buf.writeVarInt(s.entries.size)
                for (e in s.entries) Entry.STREAM_CODEC.encode(buf, e)
                buf.writeVarInt(s.types.sumOf { 1 shl it.ordinal })
            },
            { buf ->
                val mode = MODES.getOrElse(buf.readVarInt()) { TransferMode.INSERT }
                val craft = CRAFTS.getOrElse(buf.readVarInt()) { CraftMode.NEVER }
                val interval = buf.readVarInt()
                val face = FACES.getOrNull(buf.readVarInt() - 1)
                val redstone = buf.readVarInt()
                val roundRobin = buf.readBoolean()
                val n = buf.readVarInt()
                require(n in 0..MAX_RULES) { "too many rules: $n" }
                TransferSettings(mode, craft, interval, face, redstone, roundRobin,
                    List(n) { Entry.STREAM_CODEC.decode(buf) },
                    buf.readVarInt().let { on -> TYPES.filterTo(LinkedHashSet()) { on and (1 shl it.ordinal) != 0 } }).sane()
            },
        )

        private val DEFAULT = TransferSettings()

        lateinit var COMPONENT: DataComponentType<TransferSettings>
            private set

        internal fun register() {
            COMPONENT = Registry.register(
                BuiltInRegistries.DATA_COMPONENT_TYPE, Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, "transfer_settings"),
                DataComponentType.builder<TransferSettings>().persistent(CODEC).networkSynchronized(STREAM_CODEC).build(),
            )
        }

        fun of(stack: ItemStack): TransferSettings = stack.get(COMPONENT) ?: DEFAULT

        fun set(stack: ItemStack, settings: TransferSettings) {
            if (settings == DEFAULT) stack.remove(COMPONENT) else stack.set(COMPONENT, settings)
        }
    }
}
