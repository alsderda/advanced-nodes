package alsderda.advancednodes.card

import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.handler.AdvancedHandlerServerLogic
import alsderda.advancednodes.handler.NetworkTags
import alsderda.advancednodes.handler.RefillMode
import alsderda.advancednodes.handler.TagHandler
import alsderda.advancednodes.node.AddonCard
import alsderda.advancednodes.node.AdvancedNodeBlockEntity
import alsderda.advancednodes.node.CardRuntime
import alsderda.advancednodes.node.NodeCardEdit
import alsderda.advancednodes.registry.AnMenus
import alsderda.advancednodes.screen.AdvancedHandlerOpenData
import alsderda.advancednodes.screen.PlayerNetwork
import alsderda.advancednodes.text
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.screen.ProcessingHandlerOpenData
import damien.nodeworks.screen.ProcessingHandlerServerLogic
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentUtils
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import java.util.function.Consumer

/**
 * A Processing Handler and its machine's cards in one: runs the Processing Sets it lists on
 * the block its node faces, putting inputs in and taking outputs out through the side it
 * touches. The [advanced] card can also handle recipes by tag, use a side of the block
 * for each direction, and run several recipes at once. See [CraftingCardHandler].
 */
class CraftingCard(properties: Properties, val advanced: Boolean) : AddonCard(properties) {
    override val cardType: String = if (advanced) "advanced_crafting" else "crafting"

    override fun createRuntime(node: AdvancedNodeBlockEntity, side: Direction, slot: Int): CardRuntime = CraftingCardRuntime(node, side, slot, advanced)

    override val settings get() = CraftingCardSettings.COMPONENT

    /** Both Crafting Cards are one class, but the plain one can do less. */
    override fun dropForeign(stack: ItemStack): Component? {
        if (advanced) return null
        val copied = CraftingCardSettings.of(stack)
        CraftingCardSettings.set(stack, copied.sane(advanced))
        val dropped = listOfNotNull(
            text("crafting_card.dropped.sides").takeIf { copied.insertFace != null || copied.extractFace != null },
            text("crafting_card.dropped.tag").takeIf { copied.tagMode },
            text("crafting_card.dropped.parallel").takeIf { copied.parallel },
            text("crafting_card.dropped.shared_timeout").takeIf { copied.sharedTimeout },
            text("refill").takeIf { copied.refill != RefillMode.EMPTY },
        )
        return if (dropped.isEmpty()) null else text("crafting_card.dropped", ComponentUtils.formatList(dropped, Component.literal(", ")) { it })
    }

    override fun openInNode(player: ServerPlayer, session: NodeCardEdit.Session) {
        val runtime = session.node()?.runtime(session.side, session.slot) as? CraftingCardRuntime ?: return
        open(player, InteractionHand.MAIN_HAND, session.working, openData(session.level, runtime, session.working))
    }

    override fun openInHand(player: ServerPlayer, hand: InteractionHand) {
        val stack = player.getItemInHand(hand)
        open(player, hand, stack, openData(player, stack))
    }

    private fun open(player: ServerPlayer, hand: InteractionHand, stack: ItemStack, data: CraftingCardOpenData) = PlatformServices.menu.openExtendedMenu(
        player, stack.item.getName(stack), data, CraftingCardOpenData.STREAM_CODEC,
        { id, inv, _ -> CraftingCardMenu(AnMenus.CRAFTING_CARD, id, inv, hand, data) },
    )

    /** For a card in a node, with the recipes of the node's network. */
    internal fun openData(level: ServerLevel, runtime: CraftingCardRuntime, stack: ItemStack): CraftingCardOpenData {
        val handler = runtime.handler
        val snapshot = handler.network()
            ?: return CraftingCardOpenData(CraftingCardSettings.of(stack), advanced, emptyList(), emptyList(), runtime.problem(), cardName(stack))
        return listing(level, snapshot, handler, handler, stack, runtime.problem(), inHand = false)
    }

    /** For a card in the hand, which is on no network itself, see [PlayerNetwork]. */
    internal fun openData(player: ServerPlayer, stack: ItemStack): CraftingCardOpenData {
        val settings = CraftingCardSettings.of(stack)
        val (level, snapshot) = PlayerNetwork.find(player) ?: return CraftingCardOpenData(
            settings, advanced, emptyList(), if (settings.tag.isEmpty()) emptyList() else listOf(AdvancedHandlerOpenData.TagEntry(settings.tag, 0, emptyList(), "")),
            null, cardName(stack), inHand = true, network = false,
        )
        // Nodeworks only asks a Handler for its position, to leave out what it has itself.
        val nobody = ProcessingHandlerBlockEntity(BlockPos.ZERO.atY(Int.MIN_VALUE), ModBlocks.PROCESSING_HANDLER.defaultBlockState())
        return listing(level, snapshot, nobody, null, stack, null, inHand = true)
    }

    private fun listing(
        level: ServerLevel, snapshot: NetworkSnapshot, handler: ProcessingHandlerBlockEntity, tags: TagHandler?,
        stack: ItemStack, problem: Problem?, inHand: Boolean,
    ): CraftingCardOpenData {
        val settings = CraftingCardSettings.of(stack)
        val tagByName = NetworkTags.tagByName(level, snapshot)
        // The packet holds a limited number, the chosen ones must be among them.
        val recipes = snapshot.processingApis.filter(NetworkTags::isLocal).flatMap { it.apis }.distinctBy { it.name }
            .sortedBy { if (it.name in settings.recipes) 0 else 1 }.take(CraftingCardOpenData.MAX_RECIPES)
            .map { api ->
                CraftingCardOpenData.Recipe(
                    ProcessingHandlerOpenData.AvailableSet(api.name, api.inputs, api.outputs),
                    ProcessingHandlerServerLogic.claimedBy(level, handler, api.name, snapshot).orEmpty(), tagByName[api.name].orEmpty(),
                )
            }
        val entries = if (advanced) AdvancedHandlerServerLogic.tagEntries(tags, settings.tag, tagByName, snapshot) else emptyList()
        return CraftingCardOpenData(settings, advanced, recipes, entries, problem, cardName(stack), inHand)
    }

    override fun appendHoverText(stack: ItemStack, context: TooltipContext, display: TooltipDisplay, tooltip: Consumer<Component>, flag: TooltipFlag) {
        super.appendHoverText(stack, context, display, tooltip, flag)
        tooltip.accept(Component.translatable("tooltip.advanced_nodes.advanced_node_only").withStyle(ChatFormatting.DARK_AQUA))
        val s = CraftingCardSettings.of(stack)
        fun line(text: Component) = tooltip.accept(text.copy().withStyle(ChatFormatting.GRAY))
        line(when {
            s.tagMode -> if (s.tag.isEmpty()) text("crafting_card.item.no_tag") else text("crafting_card.item.tag", s.tag)
            s.recipes.isEmpty() -> text("crafting_card.item.no_recipes")
            else -> text("crafting_card.item.recipes", s.recipes.size)
        })
        if (s.parallel) line(text("parallel"))
        if (s.insertFace != null || s.extractFace != null) {
            val touched = text("crafting_card.item.touched_side")
            line(text("crafting_card.item.sides", s.insertFace?.displayName ?: touched, s.extractFace?.displayName ?: touched))
        }
    }
}
