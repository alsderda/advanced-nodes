package alsderda.advancednodes.manager

import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.network.EditorCraftablesPayload
import alsderda.advancednodes.network.RecipeTagsPayload
import alsderda.advancednodes.screen.RecipeTagSuggestions
import alsderda.advancednodes.stock.Craftables
import alsderda.advancednodes.text
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.InstructionSetOpenData
import damien.nodeworks.screen.InstructionSetScreenHandler
import damien.nodeworks.screen.ProcessingSetOpenData
import damien.nodeworks.screen.ProcessingSetScreenHandler
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import java.util.UUID

/**
 * Editing a recipe set while it stays in its storage.
 *
 * Nodeworks' editors write to the set the player opened them with, as long as the player carries it. From
 * a Recipe Manager they get a working copy, which `StoredSetMixin` lets them write to. When the editor
 * closes, the copy replaces the set in its slot, but only if that slot still holds exactly the set it was
 * made from. So a set is never duplicated, and never undoes what another player changed meanwhile.
 */
object StoredSetEdit {

    class Session(val player: ServerPlayer, val level: ServerLevel, val manager: BlockPos, val place: SetPlace, set: ItemStack) {
        private val original: ItemStack = set.copy()
        /** Just one: from a stack the editors would put the edited set into the player's inventory. */
        val working: ItemStack = set.copyWithCount(1)

        /** False when the set isn't there any more as it was. */
        fun commit(): Boolean {
            val edited = working.copyWithCount(original.count)
            if (ItemStack.matches(edited, original)) return true
            if (player.isSpectator || player.level() !== level || RecipeManagerMenu.managerFor(player, manager) == null) return false
            val storage = StoredSets.connectedStorage(level, manager, place, original) ?: return false
            storage.setItem(place.slot, edited)
            return true
        }
    }

    private class Reopen(val session: Session, val saved: Boolean)

    private val sessions = HashMap<UUID, Session>()
    private val reopen = ArrayList<Reopen>()

    fun open(player: ServerPlayer, manager: BlockPos, place: SetPlace, set: ItemStack) {
        // Opening a menu over another makes the client close its screen first, which moves the mouse to the middle.
        player.doCloseContainer()
        val session = begin(player, manager, place, set)
        openMenu(player, session)
        // Another mod refused it: no edit.
        if (player.containerMenu === player.inventoryMenu) {
            sessions.remove(player.uuid)
            closeScreen(player)
            return
        }
        val network = NetworkDiscovery.discoverNetwork(session.level, manager)
        sendLabels(player, session, network)
        player.connection.send(ClientboundCustomPayloadPacket(craftables(player.containerMenu.containerId, session.level, network)))
    }

    internal fun craftables(containerId: Int, level: ServerLevel, network: NetworkSnapshot) =
        EditorCraftablesPayload(containerId, Craftables.on(level, network).filter { it.item != null })

    internal fun begin(player: ServerPlayer, manager: BlockPos, place: SetPlace, set: ItemStack): Session =
        Session(player, player.level(), manager, place, set).also { sessions[player.uuid] = it }

    private fun openMenu(player: ServerPlayer, session: Session) {
        val set = session.working
        val hand = InteractionHand.MAIN_HAND
        if (set.item is InstructionSet) {
            PlatformServices.menu.openExtendedMenu(
                player, Component.translatable("container.nodeworks.instruction_set"),
                InstructionSetOpenData(BlockPos.ZERO, -1, -1, InstructionSet.getRecipeStacks(set), InstructionSet.getSubstitutions(set), InstructionSet.getMetadataAny(set)),
                InstructionSetOpenData.STREAM_CODEC, { id, inv, _ -> InstructionSetScreenHandler.createHandheld(id, inv, hand, set) },
            )
            return
        }
        val registries = session.level.registryAccess()
        PlatformServices.menu.openExtendedMenu(
            player, Component.translatable("container.nodeworks.processing_set"),
            ProcessingSetOpenData(
                ProcessingSet.getCardName(set), ProcessingSet.getInputs(set, registries), ProcessingSet.getInputPositions(set),
                ProcessingSet.getOutputs(set, registries), ProcessingSet.getOutputPositions(set), ProcessingSet.getTimeout(set),
                ProcessingSet.isFuzzy(set), ProcessingSet.isSerial(set), ProcessingSet.isMetadataAny(set),
            ),
            ProcessingSetOpenData.STREAM_CODEC, { id, inv, _ -> ProcessingSetScreenHandler.createHandheld(id, inv, hand, set) },
        )
    }

    private fun sendLabels(player: ServerPlayer, session: Session, network: NetworkSnapshot) {
        val set = session.working
        val menu = player.containerMenu as? ProcessingSetScreenHandler ?: return
        if (!AdvancedProcessingSet.isAdvanced(set)) return
        val labels = RecipeTagSuggestions.onNetwork(player, session.level, network)
        player.connection.send(ClientboundCustomPayloadPacket(
            RecipeTagsPayload(menu.containerId, AdvancedProcessingSet.getRecipeTag(set), RecipeTagSuggestions(true, "", labels))
        ))
    }

    /** Whether [set] is the working copy [player] has open, which no inventory holds. */
    @JvmStatic
    fun isOpen(player: Player, set: ItemStack): Boolean = player is ServerPlayer && sessions[player.uuid]?.working === set

    /** An editor closed: write the set back, and show the Recipe Manager again on the next tick. */
    @JvmStatic
    fun finished(player: Player) {
        if (player !is ServerPlayer) return
        val session = sessions.remove(player.uuid) ?: return
        reopen += Reopen(session, session.commit())
    }

    fun tick() {
        if (reopen.isEmpty()) return
        val due = reopen.toList()
        reopen.clear()
        for (it in due) {
            val player = it.session.player
            if (player.hasDisconnected() || !player.isAlive || player.containerMenu !== player.inventoryMenu) continue
            if (player.level() === it.session.level && RecipeManagerMenu.managerFor(player, it.session.manager) != null) {
                RecipeManagerMenu.open(player, it.session.manager, if (it.saved) null else text("recipe_manager.changed_meanwhile"))
            }
            if (player.containerMenu === player.inventoryMenu) closeScreen(player)
        }
    }

    /** The client still shows the screen of a menu that is closed here, waiting for the next one. */
    private fun closeScreen(player: ServerPlayer) = player.connection.send(ClientboundContainerClosePacket(player.containerMenu.containerId))

    fun reset() {
        sessions.clear()
        reopen.clear()
    }
}
