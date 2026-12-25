package alsderda.advancednodes.tool

import alsderda.advancednodes.AdvancedNodes
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.enchantment.Enchantment

/** The enchantments of a [BuildTool]. Tool Reach is all in its data file, the others only have their levels there. */
object ToolEnchantments {
    val SLOT_CAPACITY = key("slot_capacity")
    val TOOL_REACH = key("tool_reach")
    /** See [ToolMining]. Not to be confused with [ToolSettings.pickup]. */
    val PICKUP = key("pickup")

    const val BASE_SLOTS = 9
    private const val SLOTS_PER_LEVEL = 3
    /** The highest level, with Apothic Enchanting. */
    private const val MAX_CAPACITY_LEVEL = 9
    const val MAX_SLOTS = BASE_SLOTS + MAX_CAPACITY_LEVEL * SLOTS_PER_LEVEL

    private fun key(path: String): ResourceKey<Enchantment> =
        ResourceKey.create(Registries.ENCHANTMENT, Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, path))

    fun level(stack: ItemStack, enchantment: ResourceKey<Enchantment>): Int =
        stack.get(DataComponents.ENCHANTMENTS)?.entrySet()?.firstOrNull { it.key.`is`(enchantment) }?.intValue ?: 0

    /** How many blocks fit in the tool. Commands can enchant beyond the highest level. */
    fun slots(stack: ItemStack): Int = BASE_SLOTS + level(stack, SLOT_CAPACITY).coerceAtMost(MAX_CAPACITY_LEVEL) * SLOTS_PER_LEVEL
}
