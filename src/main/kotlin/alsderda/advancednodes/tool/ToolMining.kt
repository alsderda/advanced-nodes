package alsderda.advancednodes.tool

import alsderda.advancednodes.antenna.AdvancedAntenna
import alsderda.advancednodes.config.AnServerConfig
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.neoforge.event.entity.player.PlayerEvent

/** Mining with a [BuildTool] that has the Pickup enchantment: the blocks it places break fast and drop themselves. */
object ToolMining {
    /** Minecraft takes a tick to start on a block and at least two to break it, or breaks it as it starts. */
    private const val FASTEST = 3

    /** Ticks for each block after the first [FASTEST]. */
    private val rest get() = (AnServerConfig.buildingTools.pickupTicks - FASTEST).coerceAtLeast(0)

    /** Ticks until the next block, 5 in Minecraft. */
    @JvmStatic
    fun pause(): Int = rest.coerceAtMost(2)

    /** How much of a block breaks each tick. The last tick must not be needed for only a little: the server wants 0.7
     *  when it hears of the start and the end in one tick. */
    private fun progress(): Float =
        if (AnServerConfig.buildingTools.pickupTicks < FASTEST - 1) INSTANT else 1f / (2 + rest - pause() - 2f / 3)

    private const val INSTANT = 2f

    /** Whether [tool] mines [state] this way. */
    @JvmStatic
    fun picks(tool: ItemStack, state: BlockState): Boolean {
        val item = tool.item as? BuildTool ?: return false
        if (ToolEnchantments.level(tool, ToolEnchantments.PICKUP) == 0) return false
        val block = state.block.asItem()
        return item.places(ToolSettings.of(tool)).any { it.item().value() === block }
    }

    /** The upper parts of an antenna are no item, their base is. */
    @JvmStatic
    fun picks(tool: ItemStack, level: Level, pos: BlockPos, state: BlockState): Boolean =
        tool.item is BuildTool && (picks(tool, state) || picks(tool, level.getBlockState(AdvancedAntenna.base(level, pos))))

    fun onBreakSpeed(event: PlayerEvent.BreakSpeed) {
        val player = event.entity
        val pos = event.position.orElse(null) ?: return
        val level = player.level()
        if (!picks(player.mainHandItem, level, pos, event.state)) return
        val hardness = event.state.getDestroySpeed(level, pos)
        if (hardness <= 0) return
        // What Minecraft divides the speed by.
        val divisor = hardness * if (player.hasCorrectToolForDrops(event.state, level, pos)) 30 else 100
        event.newSpeed = maxOf(event.newSpeed, progress() * divisor)
    }

    private val TOOLS = listOf(Items.NETHERITE_PICKAXE, Items.NETHERITE_AXE, Items.NETHERITE_SHOVEL, Items.NETHERITE_HOE, Items.SHEARS, Items.NETHERITE_SWORD)

    /** What [state] drops as if mined with: the right tool with Silk Touch in place of [tool], if it [picks] the block. */
    @JvmStatic
    fun harvester(tool: ItemStack, state: BlockState, level: Level, pos: BlockPos, blockEntity: BlockEntity?, breaker: Entity?): ItemStack {
        if (level !is ServerLevel || !picks(tool, state)) return tool
        val silkTouch = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH)
        fun silk(item: Item) = ItemStack(item).also { it.enchant(silkTouch, 1) }
        val best = silk(TOOLS.maxBy { ItemStack(it).getDestroySpeed(state) })
        fun drops(with: ItemStack) = Block.getDrops(state, level, pos, blockEntity, breaker, with)
        if (drops(best).any { it.item === state.block.asItem() }) return best
        // Vines, for one, are mined with an axe, but only shears get them.
        return silk(Items.SHEARS).takeIf { drops(it).isNotEmpty() } ?: best
    }
}
