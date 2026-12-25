package alsderda.advancednodes.tool

import alsderda.advancednodes.AdvancedNodes
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.GlobalPos
import net.minecraft.core.Registry
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

/** What a [BuildTool] remembers. */
data class ToolSettings(
    /** The Advanced Broadcast Antenna it is linked to. */
    val antenna: GlobalPos? = null,
    /** The block it places. */
    val selected: ItemStackTemplate? = null,
    /** Blocks of the Advanced Network Tool that scrolling skips. */
    val hidden: Set<Identifier> = emptySet(),
    /** The order the player dragged the blocks of the Advanced Network Tool into. Those not in it come after. */
    val order: List<Identifier> = emptyList(),
    /** Turn pipes into Advanced Nodes instead of Nodes. */
    val advancedNodes: Boolean = false,
    /** How many to order at once. */
    val batch: Int = DEFAULT_BATCH,
    /** Order more of any block once no more than this many are left. */
    val orderAt: Int = 0,
) {
    /** What a client sent, brought into range. The link and the selected block aren't its to change this way. */
    fun sane(now: ToolSettings): ToolSettings = copy(
        antenna = now.antenna, selected = now.selected,
        hidden = hidden.filterTo(LinkedHashSet()) { BuiltInRegistries.BLOCK.containsKey(it) },
        order = order.distinct().filter { BuiltInRegistries.BLOCK.containsKey(it) },
        batch = batch.coerceIn(1, MAX_AMOUNT),
        orderAt = orderAt.coerceIn(0, MAX_AMOUNT),
    )

    companion object {
        const val DEFAULT_BATCH = 16
        const val MAX_AMOUNT = 9999

        val CODEC: Codec<ToolSettings> = RecordCodecBuilder.create { i ->
            i.group(
                GlobalPos.CODEC.optionalFieldOf("antenna").forGetter { Optional.ofNullable(it.antenna) },
                ItemStackTemplate.CODEC.optionalFieldOf("selected").forGetter { Optional.ofNullable(it.selected) },
                Identifier.CODEC.listOf().optionalFieldOf("hidden", emptyList()).forGetter { it.hidden.toList() },
                Identifier.CODEC.listOf().optionalFieldOf("order", emptyList()).forGetter(ToolSettings::order),
                Codec.BOOL.optionalFieldOf("advanced_nodes", false).forGetter(ToolSettings::advancedNodes),
                Codec.INT.optionalFieldOf("batch", DEFAULT_BATCH).forGetter(ToolSettings::batch),
                Codec.INT.optionalFieldOf("order_at", 0).forGetter(ToolSettings::orderAt),
            ).apply(i) { antenna, selected, hidden, order, advanced, batch, orderAt ->
                ToolSettings(antenna.getOrNull(), selected.getOrNull(), hidden.toSet(), order, advanced, batch, orderAt)
            }
        }

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, ToolSettings> = ByteBufCodecs.fromCodecWithRegistries(CODEC)

        private val DEFAULT = ToolSettings()

        lateinit var COMPONENT: DataComponentType<ToolSettings>
            private set

        internal fun register() {
            COMPONENT = Registry.register(
                BuiltInRegistries.DATA_COMPONENT_TYPE, Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, "tool_settings"),
                DataComponentType.builder<ToolSettings>().persistent(CODEC).networkSynchronized(STREAM_CODEC).build(),
            )
        }

        fun of(stack: ItemStack): ToolSettings = stack.get(COMPONENT) ?: DEFAULT

        fun set(stack: ItemStack, settings: ToolSettings) {
            if (settings == DEFAULT) stack.remove(COMPONENT) else stack.set(COMPONENT, settings)
        }
    }
}
