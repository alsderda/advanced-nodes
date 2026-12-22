package alsderda.advancednodes.antenna

import alsderda.advancednodes.registry.AnMenus
import damien.nodeworks.block.entity.BroadcastAntennaBlockEntity
import damien.nodeworks.item.LinkCrystalItem
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.BlockBackedMenu
import damien.nodeworks.screen.BroadcastAntennaMenu
import damien.nodeworks.screen.BroadcastAntennaOpenData
import net.minecraft.core.BlockPos
import net.minecraft.world.Container
import net.minecraft.world.SimpleContainer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.DataSlot
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack

/** Nodeworks' Broadcast Antenna menu (which can't be extended), whose crystal slot also takes
 *  items that link to an AE2 Wireless Access Point. The antenna links whatever is put in. */
class AdvancedAntennaMenu private constructor(
    syncId: Int, inventory: Inventory, private val slotsOf: Container, private val antenna: BroadcastAntennaBlockEntity?, val pos: BlockPos,
) : AbstractContainerMenu(AnMenus.ADVANCED_BROADCAST_ANTENNA, syncId), BlockBackedMenu {

    override val blockBackingPos: BlockPos get() = pos

    private val network = DataSlot.standalone()

    val hasNetwork: Boolean get() = network.get() != 0

    init {
        addSlot(FilteredSlot(slotsOf, CRYSTAL, BroadcastAntennaMenu.CHIP_SLOT_X, BroadcastAntennaMenu.CHIP_SLOT_Y, ::isLinkable))
        addSlot(FilteredSlot(slotsOf, UPGRADE, BroadcastAntennaMenu.UPGRADE_SLOT_X, BroadcastAntennaMenu.UPGRADE_SLOT_Y, ::isUpgrade))
        addStandardInventorySlots(inventory, BroadcastAntennaMenu.INV_SLOT_ORIGIN_X, BroadcastAntennaMenu.INV_SLOT_ORIGIN_Y)
        addDataSlot(network)
        updateNetwork()
    }

    private class FilteredSlot(container: Container, index: Int, x: Int, y: Int, private val accepts: (ItemStack) -> Boolean) :
        Slot(container, index, x, y) {
        override fun mayPlace(stack: ItemStack): Boolean = accepts(stack)
        override fun getMaxStackSize(): Int = 1
    }

    private fun updateNetwork() {
        if (antenna != null) network.set(if (AdvancedAntenna.network(antenna, 20) != null) 1 else 0)
    }

    override fun broadcastChanges() {
        updateNetwork()
        super.broadcastChanges()
    }

    override fun quickMoveStack(player: Player, slotIndex: Int): ItemStack {
        val slot = slots.getOrNull(slotIndex) ?: return ItemStack.EMPTY
        if (!slot.hasItem()) return ItemStack.EMPTY
        val stack = slot.item
        val original = stack.copy()
        val moved = when {
            slotIndex <= UPGRADE -> moveItemStackTo(stack, UPGRADE + 1, slots.size, true)
            isLinkable(stack) -> moveItemStackTo(stack, CRYSTAL, CRYSTAL + 1, false)
            isUpgrade(stack) -> moveItemStackTo(stack, UPGRADE, UPGRADE + 1, false)
            else -> false
        }
        if (!moved) return ItemStack.EMPTY
        if (stack.isEmpty) slot.set(ItemStack.EMPTY) else slot.setChanged()
        return original
    }

    override fun stillValid(player: Player): Boolean = antenna?.isRemoved != true && slotsOf.stillValid(player)

    companion object {
        const val CRYSTAL = BroadcastAntennaBlockEntity.SLOT_CHIP
        const val UPGRADE = BroadcastAntennaBlockEntity.SLOT_UPGRADE

        private fun isLinkable(stack: ItemStack) = stack.item is LinkCrystalItem || AntennaLinks.canLink(stack)
        private fun isUpgrade(stack: ItemStack) =
            stack.item === ModItems.DIMENSION_RANGE_UPGRADE || stack.item === ModItems.MULTI_DIMENSION_RANGE_UPGRADE

        fun createServer(syncId: Int, inventory: Inventory, antenna: BroadcastAntennaBlockEntity) =
            AdvancedAntennaMenu(syncId, inventory, antenna, antenna, antenna.blockPos)

        fun clientFactory(syncId: Int, inventory: Inventory, data: BroadcastAntennaOpenData) =
            AdvancedAntennaMenu(syncId, inventory, SimpleContainer(2), null, data.pos)
    }
}
