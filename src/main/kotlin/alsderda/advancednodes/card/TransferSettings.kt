package alsderda.advancednodes.card

import alsderda.advancednodes.AdvancedNodes
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import damien.nodeworks.screen.widget.RelDir
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.Registry
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate

enum class TransferMode(val title: String) {
    /** Network to block, as much as fits. */
    INSERT("Insert"),
    /** Block to network. */
    EXTRACT("Extract"),
    /** Network to block, up to an amount per item. */
    STOCK("Stock"),
}

/** What an Advanced Transfer Card does. Its channel is stored as every card's is. */
data class TransferSettings(
    val mode: TransferMode = TransferMode.INSERT,
    /** Insert and Stock: also craft what the network's storage lacks. */
    val craft: Boolean = false,
    val interval: Int = DEFAULT_INTERVAL,
    /** The side of the block to use, null for the one the card touches. */
    val face: RelDir? = null,
    /** By slot of the settings screen, so gaps stay where the player left them. */
    val entries: List<Entry> = emptyList(),
) {
    /** One item, and the amount to stock or to craft at a time. */
    data class Entry(val slot: Int, val item: ItemStackTemplate, val amount: Int) {
        fun matches(stack: ItemStack): Boolean =
            stack.`is`(item.item()) && (item.components().isEmpty || stack.componentsPatch == item.components())
    }

    /** The settings with everything a client could have made up brought into range. */
    fun sane(): TransferSettings = copy(
        interval = interval.coerceIn(1, MAX_INTERVAL),
        entries = entries.filter { it.slot in 0 until SLOTS }.distinctBy { it.slot }.sortedBy { it.slot }
            .map { it.copy(item = it.item.withCount(1), amount = it.amount.coerceIn(1, MAX_AMOUNT)) },
    )

    companion object {
        const val SLOTS = 9
        const val MAX_AMOUNT = 9999
        const val DEFAULT_INTERVAL = 20
        const val MAX_INTERVAL = 600

        private val MODES = TransferMode.entries
        private val FACES = RelDir.entries

        private val ENTRY_CODEC: Codec<Entry> = RecordCodecBuilder.create { i ->
            i.group(
                Codec.INT.fieldOf("slot").forGetter(Entry::slot),
                ItemStackTemplate.CODEC.fieldOf("item").forGetter(Entry::item),
                Codec.INT.fieldOf("amount").forGetter(Entry::amount),
            ).apply(i, ::Entry)
        }

        val CODEC: Codec<TransferSettings> = RecordCodecBuilder.create { i ->
            i.group(
                Codec.STRING.optionalFieldOf("mode", TransferMode.INSERT.name).forGetter { it.mode.name },
                Codec.BOOL.optionalFieldOf("craft", false).forGetter(TransferSettings::craft),
                Codec.INT.optionalFieldOf("interval", DEFAULT_INTERVAL).forGetter(TransferSettings::interval),
                Codec.STRING.optionalFieldOf("face", "").forGetter { it.face?.name.orEmpty() },
                ENTRY_CODEC.listOf().optionalFieldOf("entries", emptyList()).forGetter(TransferSettings::entries),
            ).apply(i) { mode, craft, interval, face, entries ->
                TransferSettings(MODES.firstOrNull { it.name == mode } ?: TransferMode.INSERT, craft, interval,
                    FACES.firstOrNull { it.name == face }, entries).sane()
            }
        }

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, TransferSettings> = StreamCodec.of(
            { buf, s ->
                buf.writeVarInt(s.mode.ordinal)
                buf.writeBoolean(s.craft)
                buf.writeVarInt(s.interval)
                buf.writeVarInt((s.face?.ordinal ?: -1) + 1)
                buf.writeVarInt(s.entries.size)
                for (e in s.entries) {
                    buf.writeVarInt(e.slot)
                    ItemStackTemplate.STREAM_CODEC.encode(buf, e.item)
                    buf.writeVarInt(e.amount)
                }
            },
            { buf ->
                val mode = MODES.getOrElse(buf.readVarInt()) { TransferMode.INSERT }
                val craft = buf.readBoolean()
                val interval = buf.readVarInt()
                val face = FACES.getOrNull(buf.readVarInt() - 1)
                val n = buf.readVarInt()
                require(n in 0..SLOTS) { "too many items: $n" }
                TransferSettings(mode, craft, interval, face,
                    List(n) { Entry(buf.readVarInt(), ItemStackTemplate.STREAM_CODEC.decode(buf), buf.readVarInt()) }).sane()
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
