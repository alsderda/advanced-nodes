package alsderda.advancednodes.manager

import alsderda.advancednodes.network.RecipeManagerNotePayload
import alsderda.advancednodes.network.RecipeManagerSetsPayload
import alsderda.advancednodes.registry.AnMenus
import alsderda.advancednodes.text
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.BlockBackedMenu
import net.minecraft.core.BlockPos
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.StreamCodec
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.item.ItemStack

data class RecipeManagerOpenData(val pos: BlockPos) {
    companion object {
        val STREAM_CODEC: StreamCodec<FriendlyByteBuf, RecipeManagerOpenData> =
            StreamCodec.of({ buf, d -> buf.writeBlockPos(d.pos) }, { buf -> RecipeManagerOpenData(buf.readBlockPos()) })
    }
}

/**
 * Every recipe set stored on the network of a Recipe Manager. Clicking one edits it in its storage, see
 * [StoredSetEdit], and the label of all sets that share one can be renamed, see [LabelRename]. [viewer] is only there on
 * the server.
 */
class RecipeManagerMenu(syncId: Int, val pos: BlockPos, private val viewer: ServerPlayer? = null) :
    AbstractContainerMenu(AnMenus.RECIPE_MANAGER, syncId), BlockBackedMenu {

    override val blockBackingPos: BlockPos get() = pos

    /** On the server copies of what the player was sent. */
    private val entries = LinkedHashMap<SetPlace, ItemStack>()
    val sets: Map<SetPlace, ItemStack> get() = entries
    /** Whether the client has all of [sets]. */
    var complete = false
        private set
    /** Goes up when [sets] changed, for the screen. */
    var version = 0
        private set
    /** What came of the last thing the player did. */
    var note: Component? = null
    private var lookAt = 0L

    // ---- Client ----

    fun receive(payload: RecipeManagerSetsPayload) {
        payload.removed.forEach(entries::remove)
        entries.putAll(payload.changed)
        complete = payload.isLast
        if (complete) version++
    }

    // ---- Server ----

    override fun broadcastChanges() {
        super.broadcastChanges()
        val player = viewer ?: return
        val now = player.level().gameTime
        if (now < lookAt) return
        lookAt = now + LOOK_TICKS
        val found = StoredSets.find(player.level(), pos)
        val changed = found.filter { (place, set) -> sets[place]?.let { ItemStack.matches(it, set) } != true }.mapValues { it.value.copy() }
        val removed = (sets.keys - found.keys).toList()
        if (complete && changed.isEmpty() && removed.isEmpty()) return
        removed.forEach(entries::remove)
        entries.putAll(changed)
        version++
        complete = true
        val parts = changed.entries.chunked(PART).ifEmpty { listOf(emptyList()) }
        parts.forEachIndexed { i, part ->
            player.connection.send(RecipeManagerSetsPayload(containerId, if (i == 0) removed else emptyList(), part.associate { it.toPair() }, i == parts.lastIndex))
        }
    }

    private fun tell(player: ServerPlayer, note: Component) = player.connection.send(RecipeManagerNotePayload(containerId, note))

    /** What [player] clicked at [place], if it still is what they saw there. */
    private fun shown(player: ServerPlayer, place: SetPlace, seenVersion: Int): ItemStack? {
        val set = sets[place]
        if (seenVersion == version && set != null && StoredSets.connectedStorage(player.level(), pos, place, set) != null) return set
        lookAt = 0L
        tell(player, text("recipe_manager.changed_meanwhile"))
        return null
    }

    private fun mayChange(player: ServerPlayer) = player === viewer && !player.isSpectator && stillValid(player)

    fun edit(player: ServerPlayer, place: SetPlace, seenVersion: Int) {
        if (mayChange(player)) StoredSetEdit.open(player, pos, place, shown(player, place, seenVersion) ?: return)
    }

    /** Moves the set at [place] into the player's inventory. */
    fun take(player: ServerPlayer, place: SetPlace, seenVersion: Int) {
        if (!mayChange(player)) return
        val set = shown(player, place, seenVersion) ?: return
        val inventory = player.inventory
        if (inventory.freeSlot < 0 && inventory.getSlotWithRemainingSpace(set) < 0) return tell(player, text("recipe_manager.inventory_full"))
        val storage = StoredSets.storageWith(player.level(), place, set) ?: return
        val taken = set.copy()
        storage.setItem(place.slot, ItemStack.EMPTY)
        inventory.add(taken)
        if (!taken.isEmpty) storage.setItem(place.slot, taken)
        lookAt = 0L
    }

    fun rename(player: ServerPlayer, from: String, to: String) {
        if (!mayChange(player)) return
        val result = LabelRename.run(player.level(), managerFor(player, pos) ?: return, from, to) ?: return
        lookAt = 0L
        val owner = result.owner
        tell(player, if (result.kept > 0 && owner != null) text("recipe_manager.renamed.kept", result.sets, result.kept, owner)
            else text("recipe_manager.renamed", result.sets, result.machines))
    }

    override fun quickMoveStack(player: Player, index: Int): ItemStack = ItemStack.EMPTY

    override fun stillValid(player: Player): Boolean = managerFor(player, pos) != null

    companion object {
        /** How often to look for changes, in ticks. */
        private const val LOOK_TICKS = 20L
        /** How many sets go into one packet, an ingredient can have a lot of data. */
        private const val PART = 32

        /** The Recipe Manager at [pos], while [player] can reach it. */
        fun managerFor(player: Player, pos: BlockPos): RecipeManagerBlockEntity? {
            val level = player.level()
            if (!level.isLoaded(pos)) return null
            return (level.getBlockEntity(pos) as? RecipeManagerBlockEntity)?.takeIf { it.stillValid(player) }
        }

        fun open(player: ServerPlayer, pos: BlockPos, note: Component? = null) {
            PlatformServices.menu.openExtendedMenu(
                player, Component.translatable("block.advanced_nodes.recipe_manager"), RecipeManagerOpenData(pos), RecipeManagerOpenData.STREAM_CODEC,
                { syncId, _, _ -> RecipeManagerMenu(syncId, pos, player) },
            )
            if (note != null) (player.containerMenu as? RecipeManagerMenu)?.tell(player, note)
        }
    }
}
