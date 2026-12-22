package alsderda.advancednodes.terminal

import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.script.NetworkStorageHelper
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack

/** Takes one blank (never configured) copy of an item, from the player first, then from
 *  the network's storage. */
object BlankItems {
    fun isBlank(stack: ItemStack, item: Item): Boolean =
        !stack.isEmpty && stack.item === item && stack.get(DataComponents.CUSTOM_DATA) == null &&
            !stack.has(DataComponents.CUSTOM_NAME)

    fun take(player: ServerPlayer, level: ServerLevel, snapshot: NetworkSnapshot, item: Item): ItemStack? {
        val inventory = player.inventory
        for (slot in 0 until inventory.containerSize) {
            val stack = inventory.getItem(slot)
            if (!isBlank(stack, item)) continue
            val taken = stack.split(1)
            inventory.setChanged()
            return taken
        }
        val id = BuiltInRegistries.ITEM.getKey(item).toString()
        return NetworkStorageHelper.extractVariantAcrossNetwork(level, snapshot, id, DataComponentPatch.EMPTY, 1L)
            .firstOrNull { !it.isEmpty }
    }
}
