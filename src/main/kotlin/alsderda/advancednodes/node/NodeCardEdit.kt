package alsderda.advancednodes.node

import alsderda.advancednodes.screen.ScreenReturn
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.IOCard
import damien.nodeworks.card.NodeCard
import damien.nodeworks.card.ObserverCard
import damien.nodeworks.card.RedstoneCard
import damien.nodeworks.card.StorageCard
import damien.nodeworks.card.TransferCard
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.CardSettingsMenu
import damien.nodeworks.screen.CardSettingsOpenData
import damien.nodeworks.screen.NodeSideOpenData
import damien.nodeworks.screen.NodeSideScreenHandler
import damien.nodeworks.screen.StorageCardMenu
import damien.nodeworks.screen.StorageCardOpenData
import damien.nodeworks.screen.TransferCardMenu
import damien.nodeworks.screen.TransferCardOpenData
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.ContainerLevelAccess
import net.minecraft.world.item.ItemStack
import java.util.UUID

/**
 * Configuring a card while it sits in an Advanced Node.
 *
 * Nodeworks' card menus read and write the card in the player's hand. For a card opened
 * from an Advanced Node they get a working copy instead (`CardMenuHandMixin` asks [held]).
 * When the menu closes, the copy replaces the card in its slot, but only if that slot still
 * holds exactly the card the menu was opened with. Taking the card out, or another player
 * changing it meanwhile, drops the edit, so a card can never be duplicated.
 */
object NodeCardEdit {

    class Session(val player: ServerPlayer, val level: ServerLevel, val pos: BlockPos, val side: Direction, val slot: Int, card: ItemStack) {
        private val original: ItemStack = card.copy()
        val working: ItemStack = card.copy()

        fun node(): AdvancedNodeBlockEntity? {
            if (player.level() !== level || !level.isLoaded(pos)) return null
            return (level.getBlockEntity(pos) as? AdvancedNodeBlockEntity)?.takeIf { it.stillValid(player) }
        }

        /** The node, while its slot still holds the card this edit started from. */
        fun unchangedNode(): AdvancedNodeBlockEntity? = node()?.takeIf { ItemStack.matches(it.getStack(side, slot), original) }

        fun commit() {
            if (ItemStack.matches(working, original)) return
            unchangedNode()?.setStack(side, slot, working.copy())
        }
    }

    private val sessions = HashMap<UUID, Session>()
    private val reopen = ArrayList<Session>()

    /** The player right-clicked the card in [slotIndex] of the open node screen. */
    fun open(player: ServerPlayer, containerId: Int, slotIndex: Int) {
        val session = begin(player, containerId, slotIndex) ?: return
        if (ScreenReturn.replace(player) { openMenu(player, session) }) return
        // Nothing opened (an unknown kind of card, or another mod refused): no edit.
        sessions.remove(player.uuid)
        showNode(session)
    }

    /** Checks the request and starts an edit of the card. Null when it isn't allowed. */
    internal fun begin(player: ServerPlayer, containerId: Int, slotIndex: Int): Session? {
        val menu = player.containerMenu as? NodeSideScreenHandler ?: return null
        if (menu.containerId != containerId || slotIndex !in 0 until NodeBlockEntity.TOTAL_SLOTS || !menu.carried.isEmpty) return null
        val side = Direction.entries[slotIndex / NodeBlockEntity.SLOTS_PER_SIDE]
        if (side != menu.activeSide || player.isSpectator) return null
        val level = player.level()
        val node = level.getBlockEntity(menu.getNodePos()) as? AdvancedNodeBlockEntity ?: return null
        val slot = slotIndex % NodeBlockEntity.SLOTS_PER_SIDE
        val card = node.getStack(side, slot)
        if (card.item !is NodeCard || !node.stillValid(player)) return null
        return Session(player, level, node.blockPos, side, slot, card).also { sessions[player.uuid] = it }
    }

    /** Past every real hand, so the client's menu doesn't look at what the player holds. */
    private val NO_HAND = InteractionHand.entries.size

    private fun openMenu(player: ServerPlayer, session: Session) {
        val stack = session.working
        (stack.item as? AddonCard)?.let { return it.openInNode(player, session) }
        val name = stack.get(DataComponents.CUSTOM_NAME)?.string.orEmpty()
        val hand = InteractionHand.MAIN_HAND
        when (stack.item) {
            is StorageCard -> PlatformServices.menu.openExtendedMenu(
                player, Component.translatable("container.nodeworks.storage_card"),
                StorageCardOpenData(
                    NO_HAND, StorageCard.getFilterMode(stack).ordinal, StorageCard.getStackabilityFilter(stack).ordinal,
                    StorageCard.getNbtFilter(stack).ordinal, StorageCard.getFilterRules(stack), name,
                    StorageCard.getCustomSide(stack)?.ordinal ?: -1,
                ),
                StorageCardOpenData.STREAM_CODEC, { id, inv, _ -> StorageCardMenu(id, inv, hand, initialName = name) },
            )
            is TransferCard -> PlatformServices.menu.openExtendedMenu(
                player, Component.translatable("container.nodeworks.transfer_card"),
                TransferCardOpenData(
                    NO_HAND, TransferCard.getMode(stack).ordinal, TransferCard.getChannelFilter(stack).toNbtInt(),
                    TransferCard.getRoundRobin(stack), TransferCard.getTickInterval(stack), TransferCard.getFilterRules(stack),
                    name, TransferCard.getCustomSide(stack)?.ordinal ?: -1,
                ),
                TransferCardOpenData.STREAM_CODEC, { id, inv, _ -> TransferCardMenu(id, inv, hand, initialName = name) },
            )
            is IOCard, is RedstoneCard, is ObserverCard -> PlatformServices.menu.openExtendedMenu(
                player, Component.translatable("container.nodeworks.card_settings"),
                CardSettingsOpenData(NO_HAND, name),
                CardSettingsOpenData.STREAM_CODEC, { id, inv, _ -> CardSettingsMenu(id, inv, hand, name) },
            )
        }
    }

    /** What a Nodeworks card menu sees as the card in [player]'s hand: [real] unless the
     *  menu was opened from an Advanced Node. Empty once that card is gone, which makes the
     *  menu close and write nothing. */
    @JvmStatic
    fun held(player: Player, real: ItemStack): ItemStack {
        if (player !is ServerPlayer) return real
        val session = sessions[player.uuid] ?: return real
        return if (session.unchangedNode() != null) session.working else ItemStack.EMPTY
    }

    /** The edit [player] has open, null once its card is gone. */
    internal fun session(player: Player): Session? = sessions[player.uuid]?.takeIf { player is ServerPlayer && !player.isSpectator && it.unchangedNode() != null }

    /** A card menu closed: write the card back, and show the node again on the next tick. */
    @JvmStatic
    fun finished(player: Player) {
        if (player !is ServerPlayer) return
        val session = sessions.remove(player.uuid) ?: return
        session.commit()
        reopen += session
    }

    fun tick() {
        if (reopen.isEmpty()) return
        val due = reopen.toList()
        reopen.clear()
        for (session in due) {
            val player = session.player
            if (player.hasDisconnected() || !player.isAlive || player.containerMenu !== player.inventoryMenu) continue
            showNode(session)
        }
    }

    private fun showNode(session: Session) {
        session.node()?.let { openNode(session.player, it, session.side) }
        ScreenReturn.closeIfNothingOpen(session.player)
    }

    fun reset() {
        sessions.clear()
        reopen.clear()
    }

    /** As right-clicking [side] of the node does. */
    private fun openNode(player: ServerPlayer, node: NodeBlockEntity, side: Direction) {
        if (node.faceRole(side) == NodeBlockEntity.FaceRole.PIPE) return
        val level = node.level ?: return
        val pos = node.blockPos
        PlatformServices.menu.openExtendedMenu(
            player,
            Component.translatable("container.nodeworks.node_side", side.name.replaceFirstChar { it.uppercase() }),
            NodeSideOpenData(pos, side.ordinal),
            NodeSideOpenData.STREAM_CODEC,
            { id, inv, _ -> NodeSideScreenHandler(id, inv, node, side, pos, ContainerLevelAccess.create(level, pos)) },
        )
    }
}
