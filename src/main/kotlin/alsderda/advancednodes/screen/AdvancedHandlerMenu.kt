package alsderda.advancednodes.screen

import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.interfaces.InterfaceHandler
import alsderda.advancednodes.registry.AnMenus
import damien.nodeworks.screen.BlockBackedMenu
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.DataSlot
import net.minecraft.world.item.ItemStack

/**
 * Settings menu for the Advanced Multi-Processing Handler. Slot-less: the bound list, tag,
 * mode and channels are read live from the client block entity, the menu carries the set
 * and tag lists the server built at open time and refreshes them on a state sync.
 */
class AdvancedHandlerMenu(
    syncId: Int,
    val devicePos: BlockPos,
    /** The Handler this was opened for. Server only. */
    private val handler: AdvancedHandler? = null,
) : AbstractContainerMenu(AnMenus.ADVANCED_MULTI_PROCESSING_HANDLER, syncId), BlockBackedMenu {

    override val blockBackingPos: BlockPos get() = devicePos

    var sets: List<AdvancedHandlerOpenData.SetEntry> = emptyList()
        private set
    var tags: List<AdvancedHandlerOpenData.TagEntry> = emptyList()
        private set
    var maxSets: Int = 0
        private set
    /** The server's state at the last sync, for a client whose block entity has not caught up. */
    var bound: List<String> = emptyList()
        private set
    var tagMode: Boolean = false
        private set
    var boundTag: String = ""
        private set

    /** Bumped on every sync so the screen rebuilds its rows only then. */
    var version: Int = 0
        private set

    fun applyStateSync(data: AdvancedHandlerOpenData) {
        sets = data.sets
        tags = data.tags
        maxSets = data.base.maxSets
        bound = data.base.bound
        tagMode = data.tagMode
        boundTag = data.boundTag
        version++
    }

    /** How many of an Interface Handler's slots and tanks have something in them. */
    val usedSlots = addDataSlot(used { it.items.used })
    val usedTanks = addDataSlot(used { it.fluids.used })

    private fun used(count: (InterfaceHandler) -> Int): DataSlot {
        val own = handler?.interfaceHandler ?: return DataSlot.standalone()
        return object : DataSlot() {
            override fun get() = count(own)
            override fun set(value: Int) = Unit
        }
    }

    companion object {
        fun clientFactory(syncId: Int, playerInventory: Inventory, openData: AdvancedHandlerOpenData): AdvancedHandlerMenu {
            val menu = AdvancedHandlerMenu(syncId, openData.pos)
            menu.applyStateSync(openData)
            return menu
        }

        fun createServer(syncId: Int, playerInventory: Inventory, entity: AdvancedHandler): AdvancedHandlerMenu =
            AdvancedHandlerMenu(syncId, entity.blockPos, entity)
    }

    override fun quickMoveStack(player: Player, index: Int): ItemStack = ItemStack.EMPTY

    override fun stillValid(player: Player): Boolean =
        player.blockPosition().closerThan(devicePos, 8.0) && (player.level().isClientSide || handlerFor(player) != null)

    /** The Handler, null once it isn't there any more. */
    fun handlerFor(player: Player): AdvancedHandler? =
        handler?.takeIf { !it.entity.isRemoved && player.level().getBlockEntity(devicePos) === it.entity }
}
