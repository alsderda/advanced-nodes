package alsderda.advancednodes.craft

import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.registry.AnBlocks
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.level.block.Block

/**
 * The Crafting Buffers above Nodeworks' own, lowest first. Each that is turned on in the config holds twice as many
 * items as the one below it that is, in as many slots and with the same heat.
 */
enum class BufferTier(val id: String, val byDefault: Boolean) {
    COPPER("copper_crafting_buffer", false),
    IRON("iron_crafting_buffer", false),
    GOLD("gold_crafting_buffer", false),
    DIAMOND("diamond_crafting_buffer", true),
    EMERALD("emerald_crafting_buffer", true),
    NETHERITE("netherite_crafting_buffer", true);

    val enabled: Boolean get() = AnServerConfig.craftingBuffers.has(this)

    /** How many times what Nodeworks' buffer holds. One that is turned off but still around counts as the tier below. */
    val times: Long get() = 1L shl entries.count { it <= this && it.enabled }

    /** The tier this one is made from, null for Nodeworks' own buffer. */
    val below: BufferTier? get() = entries.lastOrNull { it < this && it.enabled }

    companion object {
        /** Null for Nodeworks' own Crafting Buffer. */
        @JvmStatic
        fun of(block: Block): BufferTier? = AnBlocks.bufferTier(block)

        fun of(item: Item): BufferTier? = (item as? BlockItem)?.let { of(it.block) }
    }
}
