package alsderda.advancednodes.craft

import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.registry.AnBlocks
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.level.block.Block
import kotlin.math.pow
import kotlin.math.roundToLong

/**
 * The Crafting Buffers above Nodeworks' own, lowest first. Each that is turned on in the config holds more items
 * than the one below it that is, in as many slots, and makes more heat. The config says how much more.
 */
enum class BufferTier(val id: String, val byDefault: Boolean) {
    COPPER("copper_crafting_buffer", false),
    IRON("iron_crafting_buffer", true),
    GOLD("gold_crafting_buffer", true),
    DIAMOND("diamond_crafting_buffer", true),
    EMERALD("emerald_crafting_buffer", true),
    NETHERITE("netherite_crafting_buffer", true);

    val enabled: Boolean get() = AnServerConfig.craftingBuffers.has(this)

    /** How many tiers above Nodeworks' buffer. One that is turned off but still around counts as the tier below. */
    private val steps: Int get() = entries.count { it <= this && it.enabled }

    /** How many items it holds, when Nodeworks' buffer holds [normal]. */
    fun capacity(normal: Long): Long = (normal * AnServerConfig.craftingBuffers.capacityMultiplier.pow(steps)).roundToLong()

    /** On top of the heat of Nodeworks' buffer. */
    val extraHeat: Int get() = steps * AnServerConfig.craftingBuffers.extraHeat

    /** The tier this one is made from, null for Nodeworks' own buffer. */
    val below: BufferTier? get() = entries.lastOrNull { it < this && it.enabled }

    companion object {
        /** Null for Nodeworks' own Crafting Buffer. */
        @JvmStatic
        fun of(block: Block): BufferTier? = AnBlocks.bufferTier(block)

        fun of(item: Item): BufferTier? = (item as? BlockItem)?.let { of(it.block) }
    }
}
