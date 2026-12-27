package alsderda.advancednodes.card

import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.node.NodeCardEdit
import damien.nodeworks.card.TransferCard
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.SetCardNamePayload
import net.minecraft.core.component.DataComponents
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack

/** What the Advanced Transfer Card's screen starts from. Menu data always travels in a
 *  registry-aware buffer, the Nodeworks menu service just doesn't say so. [channel] is a [ChannelFilter.toNbtInt]. */
data class TransferCardOpenData(val settings: TransferSettings, val channel: Int, val problem: Problem?, val name: String = "", val inNode: Boolean = false) {
    companion object {
        val STREAM_CODEC: StreamCodec<FriendlyByteBuf, TransferCardOpenData> = StreamCodec.of(
            { b, d ->
                val buf = b as RegistryFriendlyByteBuf
                TransferSettings.STREAM_CODEC.encode(buf, d.settings)
                buf.writeVarInt(d.channel + 1)
                Problem.writeOptional(buf, d.problem)
                buf.writeUtf(d.name.take(SetCardNamePayload.MAX_NAME_LENGTH), SetCardNamePayload.MAX_NAME_LENGTH)
                buf.writeBoolean(d.inNode)
            },
            { b ->
                val buf = b as RegistryFriendlyByteBuf
                TransferCardOpenData(TransferSettings.STREAM_CODEC.decode(buf), buf.readVarInt() - 1, Problem.readOptional(buf), buf.readUtf(SetCardNamePayload.MAX_NAME_LENGTH), buf.readBoolean())
            },
        )
    }
}

/** The name the player gave the card, empty for none. */
internal fun cardName(stack: ItemStack): String = stack.get(DataComponents.CUSTOM_NAME)?.string.orEmpty()

/** A menu for one add-on card, with the player's inventory at [inventoryAt] if it needs that, in the hand or in an Advanced Node. */
abstract class AddonCardMenu(type: MenuType<*>, id: Int, inventory: Inventory, private val hand: InteractionHand, inventoryAt: Pair<Int, Int>?) :
    AbstractContainerMenu(type, id) {

    init {
        if (inventoryAt != null) {
            val (x, y) = inventoryAt
            for (row in 0 until 3) for (col in 0 until 9) addSlot(Slot(inventory, col + row * 9 + 9, x + col * 18, y + row * 18))
            for (col in 0 until 9) addSlot(Slot(inventory, col, x + col * 18, y + 3 * 18 + 4))
        }
    }

    /** The card in hand this was opened for. Server only, and not for a card in a node. */
    private val opened: ItemStack = inventory.player.getItemInHand(hand)

    /** The card being set up, empty once it is gone. Server only. */
    protected fun card(player: Player): ItemStack = NodeCardEdit.held(player, player.getItemInHand(hand).takeIf { it === opened } ?: ItemStack.EMPTY)

    protected abstract fun isCard(stack: ItemStack): Boolean

    /** As naming a Nodeworks card in its screen does, blank takes the name off. */
    fun rename(player: Player, name: String) {
        val stack = card(player)
        if (!isCard(stack)) return
        val trimmed = name.trim().take(SetCardNamePayload.MAX_NAME_LENGTH)
        if (trimmed.isEmpty()) stack.remove(DataComponents.CUSTOM_NAME) else stack.set(DataComponents.CUSTOM_NAME, Component.literal(trimmed))
    }

    override fun stillValid(player: Player): Boolean = player.level().isClientSide || isCard(card(player))

    override fun quickMoveStack(player: Player, index: Int): ItemStack = ItemStack.EMPTY

    override fun removed(player: Player) {
        super.removed(player)
        NodeCardEdit.finished(player)
    }
}

class AdvancedTransferCardMenu(type: MenuType<*>, id: Int, inventory: Inventory, hand: InteractionHand, val data: TransferCardOpenData) :
    AddonCardMenu(type, id, inventory, hand, INVENTORY_X to INVENTORY_Y) {

    companion object {
        const val INVENTORY_X = 30
        const val INVENTORY_Y = 158
    }

    override fun isCard(stack: ItemStack): Boolean = stack.item is AdvancedTransferCard

    /** The last thing Auto-detect added, and how often it did. Server only. */
    private var detected: List<TransferSettings.Entry> = emptyList()
    private var detectedFor: TransferSettings? = null
    private var detections = 0

    /** The client changed something, it sends all settings each time. It had [taken] over that many answers of Auto-detect
     *  by then. If one was still on its way, its rules are not in [settings] and must not get lost: without any rules a
     *  card that extracts takes everything. */
    fun apply(player: Player, settings: TransferSettings, channel: Int, taken: Int = Int.MAX_VALUE) {
        val stack = card(player)
        if (!isCard(stack)) return
        var now = settings.sane()
        // What was found on another side or for other types is dropped, as on the client.
        if (taken < detections && detectedFor?.face == now.face && detectedFor?.types == now.types) {
            now = now.copy(entries = now.entries + DetectRules.missing(detected, now, player.registryAccess())).sane()
        }
        TransferSettings.set(stack, now)
        TransferCard.setChannelFilter(stack, ChannelFilter.fromNbtInt(channel))
    }

    /** Adds rules for what the block holds and no rule matches yet, and gives them back. Null for a card that is
     *  not in a node, it faces no block. Added here and not only by the client, whose screen may close before it knows. */
    fun detect(player: Player): List<TransferSettings.Entry>? {
        val session = NodeCardEdit.session(player) ?: return null
        val settings = TransferSettings.of(session.working)
        val found = DetectRules.of(session, settings)
        detected = found
        detectedFor = settings
        detections++
        if (found.isNotEmpty()) TransferSettings.set(session.working, settings.copy(entries = settings.entries + found).sane())
        return found
    }
}
