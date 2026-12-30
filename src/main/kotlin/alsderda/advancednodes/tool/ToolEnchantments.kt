package alsderda.advancednodes.tool

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.config.AnServerConfig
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

    /** Whatever the config says. More rows of nine don't fit on a small screen. */
    const val MAX_SLOTS = 54

    private fun key(path: String): ResourceKey<Enchantment> =
        ResourceKey.create(Registries.ENCHANTMENT, Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, path))

    fun level(stack: ItemStack, enchantment: ResourceKey<Enchantment>): Int =
        stack.get(DataComponents.ENCHANTMENTS)?.entrySet()?.firstOrNull { it.key.`is`(enchantment) }?.intValue ?: 0

    /** How many blocks fit in the tool. */
    fun slots(stack: ItemStack): Int = slots(level(stack, SLOT_CAPACITY))

    /** How many fit in a tool with the highest level that counts. */
    val mostSlots: Int get() = slots(Int.MAX_VALUE)

    /** Commands and other mods can enchant beyond the highest level. */
    private fun slots(level: Int): Int =
        AnServerConfig.buildingTools.let { it.slots + level.coerceAtMost(it.maxLevel) * it.slotsPerLevel }.coerceAtMost(MAX_SLOTS)
}
