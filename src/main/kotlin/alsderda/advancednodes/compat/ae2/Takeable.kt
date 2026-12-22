package alsderda.advancednodes.compat.ae2

import appeng.api.config.Actionable
import appeng.api.networking.security.IActionSource
import appeng.api.stacks.AEItemKey
import damien.nodeworks.compat.ae2.Ae2ItemStorageHandle
import damien.nodeworks.platform.FluidStorageHandle
import damien.nodeworks.platform.ItemStorageHandle
import damien.nodeworks.platform.NeoForgeFluidStorageHandle
import damien.nodeworks.platform.NeoForgeItemStorageHandle
import damien.nodeworks.platform.PlatformServices
import net.minecraft.core.registries.BuiltInRegistries
import net.neoforged.neoforge.fluids.capability.IFluidHandler

/**
 * What a storage would really give out. Nodeworks only counts what a storage shows, and some
 * show more than they let go, like a furnace its fuel. AE2 items trust a simulated extract
 * and don't look at what the real one took, so a wrong promise hands out free items.
 */
internal object Takeable {

    fun items(from: ItemStorageHandle, what: AEItemKey, most: Long): Long = when (from) {
        is NeoForgeItemStorageHandle -> {
            val handler = from.handler
            var left = most
            for (slot in 0 until handler.slots) {
                if (left <= 0) break
                val shown = handler.getStackInSlot(slot)
                if (shown.isEmpty || !what.matches(shown)) continue
                val ask = minOf(left, shown.count.toLong()).toInt()
                val given = handler.extractItem(slot, ask, true).count
                // One call gives a stack at most, and a full one means the slot can be asked again.
                left -= if (given >= minOf(ask, shown.maxStackSize)) ask else given
            }
            most - left
        }
        is Ae2ItemStorageHandle -> from.me.extract(what, most, Actionable.SIMULATE, IActionSource.empty())
        else -> PlatformServices.storage.countStacksByPredicate(from, what::matches).coerceIn(0, most)
    }

    fun fluid(from: FluidStorageHandle, id: String, most: Long): Long {
        val shown = PlatformServices.storage.findAllFluidInfo(from) { it == id }.sumOf { it.amount }.coerceIn(0, most)
        if (from !is NeoForgeFluidStorageHandle || shown == 0L) return shown
        val handler = from.handler
        var given = 0L
        for (tank in 0 until handler.tanks) {
            val fluid = handler.getFluidInTank(tank)
            if (given >= shown) break
            if (fluid.isEmpty || BuiltInRegistries.FLUID.getKey(fluid.fluid).toString() != id) continue
            val ask = minOf(shown - given, fluid.amount.toLong()).toInt()
            given += handler.drain(fluid.copyWithAmount(ask), IFluidHandler.FluidAction.SIMULATE).amount
        }
        return given
    }
}
