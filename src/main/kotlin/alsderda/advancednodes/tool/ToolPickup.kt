package alsderda.advancednodes.tool

import net.minecraft.server.level.ServerPlayer
import net.minecraft.stats.Stats
import net.minecraft.world.entity.player.Inventory
import net.minecraft.util.TriState
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent

/** Puts blocks the player picks up in storage when a [BuildTool] in the hotbar or offhand places them. */
object ToolPickup {
    private val SLOTS = (0 until Inventory.getSelectionSize()) + Inventory.SLOT_OFFHAND

    fun onPickup(event: ItemEntityPickupEvent.Pre) {
        val player = event.player as? ServerPlayer ?: return
        val entity = event.itemEntity
        // Minecraft looks at the delay and whom the item is for only after this event.
        val allowed = when (event.canPickup()) {
            TriState.TRUE -> true
            TriState.FALSE -> false
            TriState.DEFAULT -> !entity.hasPickUpDelay() && (entity.target == null || entity.target == player.uuid)
        }
        if (!allowed || entity.isRemoved) return
        for (slot in SLOTS) {
            val items = entity.item
            if (items.isEmpty) return
            val stack = player.inventory.getItem(slot)
            val tool = stack.item as? BuildTool ?: continue
            val settings = ToolSettings.of(stack)
            if (!settings.pickup || tool.options(settings).none { ToolBuilding.matches(items, it) }) continue
            val stored = ToolNetwork.find(player, stack).first?.store(items) ?: 0
            if (stored == 0) continue

            // What Minecraft does for items that go to the inventory. Advancements read the stack, so before it shrinks.
            player.take(entity, stored)
            player.awardStat(Stats.ITEM_PICKED_UP.get(items.item), stored)
            player.onItemPickup(entity)
            items.shrink(stored)
            if (items.isEmpty) {
                entity.discard()
                event.setCanPickup(TriState.FALSE)
                return
            }
        }
    }
}
