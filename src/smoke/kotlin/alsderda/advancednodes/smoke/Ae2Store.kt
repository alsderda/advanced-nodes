package alsderda.advancednodes.smoke

import appeng.api.AECapabilities
import appeng.api.config.Actionable
import appeng.api.networking.security.IActionSource
import appeng.api.stacks.AEFluidKey
import appeng.api.stacks.AEItemKey
import appeng.api.storage.MEStorage
import appeng.blockentity.storage.DriveBlockEntity
import damien.nodeworks.registry.ModBlocks
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.material.Fluid

/** An ME network above a Node at [node]. Only loaded with AE2 (`-Pae2`). */
internal class Ae2Store(private val level: ServerLevel, private val node: BlockPos) {
    val interfacePos: BlockPos = node.above()
    private val source = IActionSource.empty()
    private val me: MEStorage? get() = level.getCapability(AECapabilities.ME_STORAGE, interfacePos, Direction.DOWN)

    fun build(net: LiveNetwork) {
        fun block(id: String) = BuiltInRegistries.BLOCK.getValue(Identifier.parse("ae2:$id")).defaultBlockState()
        for ((i, state) in listOf(ModBlocks.NODE.defaultBlockState(), block("interface"), block("drive"), block("creative_energy_cell")).withIndex()) level.setBlockAndUpdate(node.above(i), state)
        val drive = (level.getBlockEntity(node.above(2)) as DriveBlockEntity).internalInventory
        for ((slot, cell) in listOf("item_storage_cell_1k", "fluid_storage_cell_1k").withIndex()) drive.setItemDirect(slot, ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("ae2:$cell"))))
        net.runUntil(400) { me?.insert(AEItemKey.of(Items.DIRT), 16, Actionable.SIMULATE, source) == 16L }
    }

    fun clear() {
        val me = me!!
        for (entry in me.availableStacks) me.extract(entry.key, entry.longValue, Actionable.MODULATE, source)
    }

    fun put(stack: ItemStack) = me!!.insert(AEItemKey.of(stack), stack.count.toLong(), Actionable.MODULATE, source)

    fun put(fluid: Fluid, amount: Long) = me!!.insert(AEFluidKey.of(fluid), amount, Actionable.MODULATE, source)

    fun each(items: (ItemStack, Long) -> Unit, fluids: (Fluid, Long) -> Unit) {
        for (entry in me!!.availableStacks) when (val key = entry.key) {
            is AEItemKey -> items(key.toStack(1), entry.longValue)
            is AEFluidKey -> fluids(key.fluid, entry.longValue)
        }
    }

    fun remove() {
        for (i in 3 downTo 0) level.removeBlock(node.above(i), false)
    }
}
