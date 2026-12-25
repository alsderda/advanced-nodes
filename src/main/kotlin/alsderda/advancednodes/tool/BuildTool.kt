package alsderda.advancednodes.tool

import alsderda.advancednodes.AdvancedNodes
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

    /** The blocks to scroll through. */
    abstract fun options(settings: ToolSettings): List<ItemStackTemplate>

    /** What a sneaking player turns [state] into instead of placing a block against it. */
    open fun replacement(settings: ToolSettings, state: BlockState): ItemStackTemplate? = null

    /** Every block it can place, scrolled to or not. */
    open fun places(settings: ToolSettings): List<ItemStackTemplate> = options(settings)

    /** The block to place, the first one when the selected one is no longer among the [options]. */
    fun selected(settings: ToolSettings): ItemStackTemplate? {
        val options = options(settings)
        return settings.selected?.takeIf { it in options } ?: options.firstOrNull()
    }

    override fun useOn(context: UseOnContext): InteractionResult {
        if (context.hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS
        val level = context.level as? ServerLevel ?: return InteractionResult.SUCCESS
        return ToolBuilding.use(context.player as? ServerPlayer ?: return InteractionResult.PASS, level, this, context)
    }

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

    override fun options(settings: ToolSettings): List<ItemStackTemplate> =
        parts(settings).filter { idOf(it) !in settings.hidden }

    override fun replacement(settings: ToolSettings, state: BlockState): ItemStackTemplate? =
        if (state.block is PipeBlock) nodeOf(settings.advancedNodes) else null

    override fun places(settings: ToolSettings): List<ItemStackTemplate> = options(settings) + nodeOf(settings.advancedNodes)

    companion object {
        /** Every block that is a part of a network, the pipe first. */
        val PARTS: List<ItemStackTemplate> by lazy {
            // Celestine that grows is found, not built with. A Covered Pipe is nothing without the block that covers it.
            val left = setOf(
                ModBlocks.CELESTINE_ORE, ModBlocks.BUDDING_CELESTINE, ModBlocks.CELESTINE_CLUSTER, ModBlocks.LARGE_CELESTINE_BUD,
                ModBlocks.MEDIUM_CELESTINE_BUD, ModBlocks.SMALL_CELESTINE_BUD, ModBlocks.COVERED_PIPE,
            )
            BuiltInRegistries.BLOCK.filter { BuiltInRegistries.BLOCK.getKey(it).namespace in setOf("nodeworks", AdvancedNodes.MOD_ID) }
                .filter { it !in left && it.asItem() is BlockItem }
                .sortedBy { it !== ModBlocks.PIPE }
                .map { ItemStackTemplate(it.asItem()) }
        }

        val IDS: Set<Identifier> by lazy { PARTS.mapTo(HashSet(), ::idOf) }

        fun idOf(part: ItemStackTemplate): Identifier = BuiltInRegistries.ITEM.getKey(part.item().value())

        /** [PARTS] in the player's order. */
        fun parts(settings: ToolSettings): List<ItemStackTemplate> {
            val places = settings.order.withIndex().associate { (i, id) -> id to i }
            return PARTS.sortedBy { places[idOf(it)] ?: Int.MAX_VALUE }
        }

        /** With the part at [from] moved to [to], those in between make room. */
        fun moved(settings: ToolSettings, from: Int, to: Int): ToolSettings {
            val ids = parts(settings).mapTo(ArrayList(), ::idOf)
            ids.add(to, ids.removeAt(from))
            return settings.copy(order = ids)
        }

        fun nodeOf(advanced: Boolean): ItemStackTemplate = ItemStackTemplate((if (advanced) AnBlocks.ADVANCED_NODE else ModBlocks.NODE).asItem())
    }
}

/** The Advanced Building Tool: builds with whatever blocks the player puts in its slots. */
class FreeTool(properties: Properties) : BuildTool(properties) {
    override fun options(settings: ToolSettings): List<ItemStackTemplate> = settings.slots.entries.sortedBy { it.key }.map { it.value }

    companion object {
        /** Lily pads and the like only go on water, which a click on a block never hits. */
        fun takes(item: Item): Boolean = item is BlockItem && item !is PlaceOnWaterBlockItem

        /** Clients can't read an item with more than 2 MB of data, and the tool holds up to 19 blocks. A full
         *  Shulker Box is far below this. */
        private const val MAX_BYTES = 96 * 1024

        fun takes(block: ItemStackTemplate, registries: HolderLookup.Provider): Boolean = takes(block.item().value()) &&
            (block.components() == DataComponentPatch.EMPTY || ItemStackTemplate.CODEC.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), block)
                .result().map { it.sizeInBytes() <= MAX_BYTES }.orElse(false))
    }
}
