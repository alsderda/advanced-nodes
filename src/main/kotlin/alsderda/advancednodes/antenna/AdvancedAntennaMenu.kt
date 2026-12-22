package alsderda.advancednodes.antenna

import alsderda.advancednodes.registry.AnMenus
import damien.nodeworks.block.entity.BroadcastAntennaBlockEntity
import damien.nodeworks.item.LinkCrystalItem
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.BlockBackedMenu
import damien.nodeworks.screen.BroadcastAntennaMenu
import damien.nodeworks.screen.BroadcastAntennaOpenData
import net.minecraft.core.BlockPos
import net.minecraft.core.GlobalPos
import net.minecraft.world.Container
import net.minecraft.world.SimpleContainer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.DataSlot
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack

/** Nodeworks' Broadcast Antenna menu (which can't be extended) with a third slot: an item put
 *  in there is linked to the antenna, and goes back to the player when the menu closes. */
class AdvancedAntennaMenu private constructor(
    syncId: Int, inventory: Inventory, private val slotsOf: Container, private val antenna: BroadcastAntennaBlockEntity?, val pos: BlockPos,
) : AbstractContainerMenu(AnMenus.ADVANCED_BROADCAST_ANTENNA, syncId), BlockBackedMenu {

    override val blockBackingPos: BlockPos get() = pos

    private val linking = SimpleContainer(1)
    private val network = DataSlot.standalone()

    val hasNetwork: Boolean get() = network.get() != 0
    val linked: Boolean get() = !linking.isEmpty

    init {
        addSlot(FilteredSlot(slotsOf, CRYSTAL, BroadcastAntennaMenu.CHIP_SLOT_X, BroadcastAntennaMenu.CHIP_SLOT_Y, ::isCrystal))
        addSlot(FilteredSlot(slotsOf, UPGRADE, BroadcastAntennaMenu.UPGRADE_SLOT_X, BroadcastAntennaMenu.UPGRADE_SLOT_Y, ::isUpgrade))
        addSlot(object : FilteredSlot(linking, 0, LINK_X, LINK_Y, AntennaLinks::canLink) {
            override fun set(stack: ItemStack) {
                val level = antenna?.level
                if (level != null) AntennaLinks.link(stack, GlobalPos.of(level.dimension(), pos))
                super.set(stack)
            }
        })
        addStandardInventorySlots(inventory, BroadcastAntennaMenu.INV_SLOT_ORIGIN_X, BroadcastAntennaMenu.INV_SLOT_ORIGIN_Y)
        addDataSlot(network)
        updateNetwork()
    }

    private open class FilteredSlot(container: Container, index: Int, x: Int, y: Int, private val accepts: (ItemStack) -> Boolean) :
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
            slotIndex <= LINK -> moveItemStackTo(stack, LINK + 1, slots.size, true)
            isCrystal(stack) -> moveItemStackTo(stack, CRYSTAL, CRYSTAL + 1, false)
            isUpgrade(stack) -> moveItemStackTo(stack, UPGRADE, UPGRADE + 1, false)
            AntennaLinks.canLink(stack) -> moveItemStackTo(stack, LINK, LINK + 1, false)
            else -> false
        }
        if (!moved) return ItemStack.EMPTY
        if (stack.isEmpty) slot.set(ItemStack.EMPTY) else slot.setChanged()
        return original
    }

    override fun removed(player: Player) {
        super.removed(player)
        if (antenna != null) clearContainer(player, linking)
    }

    override fun stillValid(player: Player): Boolean = antenna?.isRemoved != true && slotsOf.stillValid(player)

    companion object {
        const val CRYSTAL = BroadcastAntennaBlockEntity.SLOT_CHIP
        const val UPGRADE = BroadcastAntennaBlockEntity.SLOT_UPGRADE
        const val LINK = 2
        const val LINK_X = 134
        const val LINK_Y = 81

        private fun isCrystal(stack: ItemStack) = stack.item is LinkCrystalItem
        private fun isUpgrade(stack: ItemStack) =
            stack.item === ModItems.DIMENSION_RANGE_UPGRADE || stack.item === ModItems.MULTI_DIMENSION_RANGE_UPGRADE

        fun createServer(syncId: Int, inventory: Inventory, antenna: BroadcastAntennaBlockEntity) =
            AdvancedAntennaMenu(syncId, inventory, antenna, antenna, antenna.blockPos)

        fun clientFactory(syncId: Int, inventory: Inventory, data: BroadcastAntennaOpenData) =
            AdvancedAntennaMenu(syncId, inventory, SimpleContainer(2), null, data.pos)
    }
}
