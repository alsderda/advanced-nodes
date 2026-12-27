package alsderda.advancednodes.node

import alsderda.advancednodes.craft.Problem
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.NodeCard
import damien.nodeworks.card.TransferCard
import damien.nodeworks.script.cpu.CraftPlan
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.Container
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import java.util.Collections
import java.util.WeakHashMap

/**
 * A card Advanced Nodes adds. It does its work in the Advanced Node that holds it, through
 * the [CardRuntime] it makes there, so it fits in no other Node (see [NodeCardRules]).
 */
abstract class AddonCard(properties: Properties) : NodeCard(properties) {

    /** A new runtime for this card in [slot] of [side] of [node]. Server only. */
    abstract fun createRuntime(node: AdvancedNodeBlockEntity, side: Direction, slot: Int): CardRuntime

    /** Opens the card's settings for the card in a node, see [NodeCardEdit]. */
    abstract fun openInNode(player: ServerPlayer, session: NodeCardEdit.Session)

    /** Opens the card's settings for the card in [hand]. */
    protected abstract fun openInHand(player: ServerPlayer, hand: InteractionHand)

    /** Where the card keeps its settings. Its channel is custom data, as on every card. */
    protected abstract val settings: DataComponentType<*>

    /** Takes settings off [stack] that this card can't have, copied from another card of its class. Returns what to tell the player. */
    protected open fun dropForeign(stack: ItemStack): Component? = null

    /** As Nodeworks' own cards: sneaking clears a card that has settings, any other click opens them. */
    final override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult {
        val stack = player.getItemInHand(hand)
        if (level.isClientSide) return InteractionResult.SUCCESS
        if (player.isShiftKeyDown && isConfigured(stack)) {
            stack.remove(settings)
            stack.remove(DataComponents.CUSTOM_DATA)
            level.playSound(null, player.x, player.y, player.z, SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.PLAYERS, 0.6f, 1.2f)
            (player as ServerPlayer).sendSystemMessage(Component.translatable("message.nodeworks.card_reset"), true)
        } else openInHand(player as ServerPlayer, hand)
        return InteractionResult.CONSUME
    }

    companion object {
        /** The colour of each kind of card, on a Node and wherever Nodeworks shows one. */
        @JvmField
        val COLORS: Map<String, Int> = mapOf("advanced_transfer" to 0x5B6CFF, "crafting" to 0x5BD96B, "advanced_crafting" to 0x3FC8D8)

        /** Whether [stack] is an add-on card with settings of its own, for Nodeworks' reset recipe. */
        @JvmStatic
        fun isConfigured(stack: ItemStack): Boolean {
            val card = stack.item as? AddonCard ?: return false
            return stack.has(card.settings) || stack.has(DataComponents.CUSTOM_DATA)
        }

        /** The Card Programmer writes [template]'s settings on [stack], a card of the same class.
         *  Returns what to tell the player when the card can't take all of them. */
        @JvmStatic
        fun copySettings(template: ItemStack, stack: ItemStack, channel: Boolean): Component? {
            val card = stack.item as? AddonCard ?: return null
            stack.copyFrom(card.settings, template)
            // Nodeworks can't tell no channel from white on a card it doesn't know.
            if (channel) TransferCard.setChannelFilter(stack, TransferCard.getChannelFilter(template))
            return card.dropForeign(stack)
        }

        private fun <T : Any> ItemStack.copyFrom(type: DataComponentType<T>, other: ItemStack) {
            set(type, other.get(type))
        }
    }
}

/** What one add-on card does while it sits in a loaded Advanced Node. */
interface CardRuntime {
    /** The card's settings, when it was put in and whenever they changed since. */
    fun configure(stack: ItemStack)

    /** Every server tick while the card faces a block. */
    fun tick(level: ServerLevel)

    /** The card can't work right now (it faces air or a network part), or the node is going
     *  away. [tick] may follow again later. */
    fun suspend()

    /** What keeps the card from working, for its settings screen. */
    fun problem(): Problem? = null

    /** The [problem], if the node's menu should mark the card for it. Not for what passes by itself. */
    fun warning(): Problem? = null

    /** Whether [plan] is an order this card waits for. */
    fun ordered(plan: CraftPlan): Boolean = false

    fun delivered(plan: CraftPlan, stack: ItemStack, count: Int) = Unit

    /** What the card has to remember while its node is unloaded, besides its settings. */
    fun save(output: ValueOutput) = Unit

    /** What [save] wrote, after [configure]. The node may not be in a level yet. */
    fun load(input: ValueInput) = Unit
}

/** Which Nodes take which cards. */
object NodeCardRules {

    /** The stand-in inventories of client node screens that belong to an Advanced Node.
     *  In singleplayer the server thread asks for them too. */
    private val clientScreens: MutableSet<Container> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

    @JvmStatic
    fun fits(node: NodeBlockEntity, stack: ItemStack): Boolean = stack.item !is AddonCard || node is AdvancedNodeBlockEntity

    @JvmStatic
    fun fitsSlot(container: Container, stack: ItemStack): Boolean =
        stack.item !is AddonCard || container is AdvancedNodeBlockEntity || container in clientScreens

    @JvmStatic
    fun markClientScreen(container: Container) {
        clientScreens += container
    }
}
