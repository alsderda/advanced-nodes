package alsderda.advancednodes.card

import alsderda.advancednodes.handler.AdvancedHandlerServerLogic
import alsderda.advancednodes.handler.NetworkTags
import alsderda.advancednodes.node.AddonCard
import alsderda.advancednodes.node.AdvancedNodeBlockEntity
import alsderda.advancednodes.node.CardRuntime
import alsderda.advancednodes.node.NodeCardEdit
import alsderda.advancednodes.registry.AnMenus
import alsderda.advancednodes.text
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.ProcessingHandlerOpenData
import damien.nodeworks.screen.ProcessingHandlerServerLogic
import net.minecraft.ChatFormatting
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentUtils
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import net.minecraft.world.level.Level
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

    override fun openInNode(player: ServerPlayer, session: NodeCardEdit.Session) {
        val runtime = session.node()?.runtime(session.side, session.slot) as? CraftingCardRuntime ?: return
        val data = openData(session.level, runtime, session.working)
        PlatformServices.menu.openExtendedMenu(
            player, session.working.item.getName(session.working), data, CraftingCardOpenData.STREAM_CODEC,
            { id, inv, _ -> CraftingCardMenu(AnMenus.CRAFTING_CARD, id, inv, InteractionHand.MAIN_HAND, data) },
        )
    }

    internal fun openData(level: ServerLevel, runtime: CraftingCardRuntime, stack: ItemStack): CraftingCardOpenData {
        val settings = CraftingCardSettings.of(stack)
        val handler = runtime.handler
        val snapshot = handler.network()
            ?: return CraftingCardOpenData(settings, advanced, emptyList(), emptyList(), runtime.problem())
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
        val tags = if (advanced) AdvancedHandlerServerLogic.tagEntries(handler, settings.tag, tagByName, snapshot) else emptyList()
        return CraftingCardOpenData(settings, advanced, recipes, tags, runtime.problem())
    }

    override fun copySettings(from: ItemStack, to: ItemStack): Component? {
        val settings = CraftingCardSettings.of(from)
        CraftingCardSettings.set(to, settings.sane(advanced))
        if (advanced) return null
        val dropped = listOfNotNull(
            text("crafting_card.dropped.sides").takeIf { settings.insertFace != null || settings.extractFace != null },
            text("crafting_card.dropped.tag").takeIf { settings.tagMode },
            text("crafting_card.dropped.parallel").takeIf { settings.parallel },
        )
        return if (dropped.isEmpty()) null else text("crafting_card.dropped", ComponentUtils.formatList(dropped, Component.literal(", ")) { it })
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult {
        if (level.isClientSide) return InteractionResult.SUCCESS
        val stack = player.getItemInHand(hand)
        if (player.isShiftKeyDown && stack.get(CraftingCardSettings.COMPONENT) != null) {
            stack.remove(CraftingCardSettings.COMPONENT)
            (player as ServerPlayer).sendSystemMessage(Component.translatable("message.nodeworks.card_reset"), true)
        } else {
            // Its settings are recipes of a network, which it has only once it is in a node.
            (player as ServerPlayer).sendSystemMessage(Component.translatable("message.advanced_nodes.crafting_card_in_node"), true)
        }
        return InteractionResult.CONSUME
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
