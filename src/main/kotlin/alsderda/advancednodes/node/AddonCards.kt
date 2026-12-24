package alsderda.advancednodes.node

import alsderda.advancednodes.craft.Problem
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.NodeCard
import damien.nodeworks.script.cpu.CraftPlan
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.Container
import net.minecraft.world.item.ItemStack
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

    /** Gives [to], which is this card, the settings of [from], one of the same class, as a Card Programmer does.
     *  Name and channel are left alone. Returns what to tell the player when this card can't take all of them. */
    abstract fun copySettings(from: ItemStack, to: ItemStack): Component?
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

    /** Whether [plan] is an order this card waits for. */
    fun ordered(plan: CraftPlan): Boolean = false

    /** What the card has to remember while its node is unloaded, besides its settings. */
    fun save(output: ValueOutput) = Unit

    /** What [save] wrote, after [configure]. The node may not be in a level yet. */
    fun load(input: ValueInput) = Unit
}

/** Which Nodes take which cards. */
object NodeCardRules {

    /** The stand-in inventories of client node screens that belong to an Advanced Node. */
    private val clientScreens: MutableSet<Container> = Collections.newSetFromMap(WeakHashMap())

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
