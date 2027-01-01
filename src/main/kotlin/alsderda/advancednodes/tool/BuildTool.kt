package alsderda.advancednodes.tool

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.craft.BufferTier
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.text
import damien.nodeworks.block.PipeBlock
import damien.nodeworks.registry.ModBlocks
import net.minecraft.ChatFormatting
import net.minecraft.core.HolderLookup
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.NbtOps
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.PlaceOnWaterBlockItem
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.block.state.BlockState
import java.util.function.Consumer

/** Places the block the player scrolled to, out of the inventory and the network it is linked to, see [ToolBuilding]. */
abstract class BuildTool(properties: Properties) : Item(properties) {

    /** Whether [block] can go in a slot. */
    abstract fun takes(block: ItemStackTemplate, registries: HolderLookup.Provider): Boolean

    /** The blocks a click on an empty slot offers. */
    abstract fun choices(inventory: Inventory): List<ItemStackTemplate>

    /** The blocks to scroll through. */
    fun options(settings: ToolSettings): List<ItemStackTemplate> = settings.slots.entries.sortedBy { it.key }.map { it.value }

    /** What a sneaking player turns [state] into instead of placing a block against it. */
    open fun replacement(settings: ToolSettings, state: BlockState): ItemStackTemplate? = null

    /** Every block it can place, scrolled to or not. */
    open fun places(settings: ToolSettings): List<ItemStackTemplate> = options(settings)

    /** The block to place, the first one when the selected one is no longer among the [options]. */
    fun selected(settings: ToolSettings): ItemStackTemplate? {
        if (settings.configuring) return null
        val options = options(settings)
        return settings.selected?.takeIf { it in options } ?: options.firstOrNull()
    }

    override fun useOn(context: UseOnContext): InteractionResult {
        if (context.hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS
        val level = context.level as? ServerLevel ?: return InteractionResult.SUCCESS
        return ToolBuilding.use(context.player as? ServerPlayer ?: return InteractionResult.PASS, level, this, context)
    }

    /** For the blocks that drop nothing without the right tool. */
    override fun isCorrectToolForDrops(stack: ItemStack, state: BlockState): Boolean =
        super.isCorrectToolForDrops(stack, state) || ToolMining.picks(stack, state)

    /** Scrolling changes the settings, which is no reason to lower and raise the hand. */
    override fun shouldCauseReequipAnimation(oldStack: ItemStack, newStack: ItemStack, slotChanged: Boolean): Boolean =
        slotChanged || oldStack.item !== newStack.item

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, display: TooltipDisplay, tooltip: Consumer<Component>, flag: TooltipFlag) {
        super.appendHoverText(stack, context, display, tooltip, flag)
        val antenna = ToolSettings.of(stack).antenna
        tooltip.accept(
            if (antenna == null) text("tool.unlinked").withStyle(ChatFormatting.DARK_GRAY)
            else text("tool.linked", antenna.pos.toShortString(), antenna.dimension.identifier().path).withStyle(ChatFormatting.GRAY),
        )
        tooltip.accept(text("tool.usage", Component.keybind(SETTINGS_KEY)).withStyle(ChatFormatting.DARK_GRAY))
    }

    companion object {
        const val SETTINGS_KEY = "key.advanced_nodes.tool_settings"
    }
}

/** The Advanced Network Tool: builds with the blocks of Nodeworks and Advanced Nodes, turns pipes into
 *  Nodes and gives node screens the [CardPanel]. */
class NetworkTool(properties: Properties) : BuildTool(properties) {

    override fun takes(block: ItemStackTemplate, registries: HolderLookup.Provider): Boolean = block.withCount(1) in PARTS

    override fun choices(inventory: Inventory): List<ItemStackTemplate> = PARTS.filter { BufferTier.of(it.item().value())?.enabled != false }

    override fun replacement(settings: ToolSettings, state: BlockState): ItemStackTemplate? =
        if (state.block is PipeBlock) nodeOf(settings.advancedNodes) else null

    override fun places(settings: ToolSettings): List<ItemStackTemplate> = options(settings) + nodeOf(settings.advancedNodes)

    companion object {
        val NAMESPACES = setOf("nodeworks", AdvancedNodes.MOD_ID)

        /** Every block that is a part of a network, the pipe first. */
        val PARTS: List<ItemStackTemplate> by lazy {
            // Celestine that grows is found, not built with. A Covered Pipe is nothing without the block that covers it.
            val left = setOf(
                ModBlocks.CELESTINE_ORE, ModBlocks.BUDDING_CELESTINE, ModBlocks.CELESTINE_CLUSTER, ModBlocks.LARGE_CELESTINE_BUD,
                ModBlocks.MEDIUM_CELESTINE_BUD, ModBlocks.SMALL_CELESTINE_BUD, ModBlocks.COVERED_PIPE,
            )
            BuiltInRegistries.BLOCK.filter { BuiltInRegistries.BLOCK.getKey(it).namespace in NAMESPACES }
                .filter { it !in left && it.asItem() is BlockItem }
                .sortedBy { it !== ModBlocks.PIPE }
                .map { ItemStackTemplate(it.asItem()) }
        }

        /** What was on in a tool saved before it had slots, in the player's order, as far as it fits. */
        fun slotsOf(hidden: Set<Identifier>, order: List<Identifier>): Map<Int, ItemStackTemplate> {
            val places = order.withIndex().associate { (i, id) -> id to i }
            fun idOf(part: ItemStackTemplate) = BuiltInRegistries.ITEM.getKey(part.item().value())
            return PARTS.filter { idOf(it) !in hidden }.sortedBy { places[idOf(it)] ?: Int.MAX_VALUE }.take(AnServerConfig.buildingTools.slots).withIndex().associate { (i, part) -> i to part }
        }

        fun nodeOf(advanced: Boolean): ItemStackTemplate = ItemStackTemplate((if (advanced) AnBlocks.ADVANCED_NODE else ModBlocks.NODE).asItem())
    }
}

/** The Advanced Building Tool: builds with whatever blocks the player puts in its slots. */
class FreeTool(properties: Properties) : BuildTool(properties) {
    override fun takes(block: ItemStackTemplate, registries: HolderLookup.Provider): Boolean = fits(block, registries)

    /** What the player carries. */
    override fun choices(inventory: Inventory): List<ItemStackTemplate> = ToolBuilding.CARRIED.map(inventory::getItem).filter { !it.isEmpty }
        .map { ItemStackTemplate.fromNonEmptyStack(it.copyWithCount(1)) }.distinct().filter { fits(it, inventory.player.registryAccess()) }

    companion object {
        /** Lily pads and the like only go on water, which a click on a block never hits. */
        private fun fits(item: Item): Boolean = item is BlockItem && item !is PlaceOnWaterBlockItem && !DeniedBlocks.has(item)

        /** Clients can't read an item with more than 2 MB of data, and the tool has the selected block on top of those in
         *  its slots. A full Shulker Box is far below this. */
        private val maxBytes get() = (2 * 1024 - 50) * 1024 / (ToolEnchantments.mostSlots + 1)

        private fun fits(block: ItemStackTemplate, registries: HolderLookup.Provider): Boolean = fits(block.item().value()) &&
            (block.components() == DataComponentPatch.EMPTY || ItemStackTemplate.CODEC.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), block)
                .result().map { it.sizeInBytes() <= maxBytes }.orElse(false))
    }
}
