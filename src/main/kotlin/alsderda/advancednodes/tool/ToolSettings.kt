package alsderda.advancednodes.tool

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.config.AnServerConfig
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.GlobalPos
import net.minecraft.core.HolderLookup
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
    /** Turn pipes into Advanced Nodes instead of Nodes. */
    val advancedNodes: Boolean = false,
    /** How many to order at once. */
    val batch: Int = DEFAULT_BATCH,
    /** Order more of any block once no more than this many are left. */
    val orderAt: Int = 0,
    /** A click goes on as a column while the button is held, see [HoldColumn]. */
    val instant: Boolean = false,
    /** Blocks it places go to storage when the player picks them up, see [ToolPickup]. */
    val pickup: Boolean = false,
    /** The blocks to scroll through, by slot. */
    val slots: Map<Int, ItemStackTemplate> = emptyMap(),
    val configuring: Boolean = false,
) {
    /** With [block] in [slot], or nothing. A block is only there once, so it moves when it already is. */
    fun withSlot(slot: Int, block: ItemStackTemplate?): ToolSettings {
        val kept = slots.filter { (i, b) -> i != slot && b != block }
        return copy(slots = if (block == null) kept else kept + (slot to block))
    }

    /** With [block] selected. Without a slot yet it gets the first free one of [capacity], or else that of [current]. */
    fun withPicked(block: ItemStackTemplate, current: ItemStackTemplate?, capacity: Int): ToolSettings {
        val picked = copy(selected = block)
        if (block in slots.values) return picked
        val slot = (0 until capacity).firstOrNull { it !in slots } ?: slots.entries.firstOrNull { it.value == current }?.key ?: return this
        return picked.withSlot(slot, block)
    }

    /** With what is in two slots swapped. */
    fun withSwapped(a: Int, b: Int): ToolSettings =
        copy(slots = slots.mapKeys { (slot, _) -> if (slot == a) b else if (slot == b) a else slot })

    /** What a client sent, brought into range. The link and the selected block aren't its to change this way. */
    fun sane(now: ToolSettings, tool: BuildTool, capacity: Int, registries: HolderLookup.Provider): ToolSettings = copy(
        configuring = tool is NetworkTool && configuring,
        antenna = now.antenna, selected = now.selected,
        instant = instant && AnServerConfig.buildingTools.allowInstant,
        batch = batch.coerceIn(1, MAX_AMOUNT),
        orderAt = orderAt.coerceIn(0, MAX_AMOUNT),
        slots = slots.filter { (i, block) -> i in 0 until capacity && tool.takes(block, registries) }.mapValues { (_, block) -> block.withCount(1) },
    )

    companion object {
        const val DEFAULT_BATCH = 16
        const val MAX_AMOUNT = 9999

        private val SLOT: Codec<Pair<Int, ItemStackTemplate>> = RecordCodecBuilder.create { i ->
            i.group(
                Codec.INT.fieldOf("slot").forGetter { it.first },
                ItemStackTemplate.CODEC.fieldOf("block").forGetter { it.second },
            ).apply(i) { slot, block -> slot to block }
        }

        val CODEC: Codec<ToolSettings> = RecordCodecBuilder.create { i ->
            i.group(
                GlobalPos.CODEC.optionalFieldOf("antenna").forGetter { Optional.ofNullable(it.antenna) },
                ItemStackTemplate.CODEC.optionalFieldOf("selected").forGetter { Optional.ofNullable(it.selected) },
                // Only read. The Advanced Network Tool used to have every block, less the hidden ones.
                Identifier.CODEC.listOf().optionalFieldOf("hidden", emptyList()).forGetter { emptyList() },
                Identifier.CODEC.listOf().optionalFieldOf("order", emptyList()).forGetter { emptyList() },
                Codec.BOOL.optionalFieldOf("advanced_nodes", false).forGetter(ToolSettings::advancedNodes),
                Codec.INT.optionalFieldOf("batch", DEFAULT_BATCH).forGetter(ToolSettings::batch),
                Codec.INT.optionalFieldOf("order_at", 0).forGetter(ToolSettings::orderAt),
                Codec.BOOL.optionalFieldOf("instant", false).forGetter(ToolSettings::instant),
                Codec.BOOL.optionalFieldOf("pickup", false).forGetter(ToolSettings::pickup),
                SLOT.listOf().optionalFieldOf("slots", emptyList()).forGetter { s -> s.slots.map { it.toPair() } },
                Codec.BOOL.optionalFieldOf("configuring", false).forGetter(ToolSettings::configuring),
            ).apply(i) { antenna, selected, hidden, order, advanced, batch, orderAt, instant, pickup, slots, configuring ->
                val blocks = if (hidden.isEmpty() && order.isEmpty()) slots.toMap() else NetworkTool.slotsOf(hidden.toSet(), order)
                ToolSettings(antenna.getOrNull(), selected.getOrNull(), advanced, batch, orderAt, instant, pickup, blocks, configuring)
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

        /** Without what the tool can't do now: blocks that have no slot or are denied, and instant placing where it is
         *  off. That is gone for good once the settings change. */
        fun of(stack: ItemStack): ToolSettings {
            val settings = stack.get(COMPONENT) ?: return DEFAULT
            val capacity = ToolEnchantments.slots(stack)
            fun works(slot: Int, block: ItemStackTemplate) = slot < capacity && !(stack.item is FreeTool && DeniedBlocks.has(block.item().value()))
            val instant = settings.instant && AnServerConfig.buildingTools.allowInstant
            return if (instant == settings.instant && settings.slots.all { (slot, block) -> works(slot, block) }) settings
                else settings.copy(instant = instant, slots = settings.slots.filter { (slot, block) -> works(slot, block) })
        }

        fun set(stack: ItemStack, settings: ToolSettings) {
            if (settings == DEFAULT) stack.remove(COMPONENT) else stack.set(COMPONENT, settings)
        }
    }
}
