package alsderda.advancednodes.craft

import alsderda.advancednodes.stock.StockRules
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.script.CraftingHelper
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel

/** An order that waits for a free CPU. Seeing that none is free is much cheaper than planning the order. */
class CpuWait {
    private var cpus: List<BlockPos> = emptyList()
    private var until = 0L

    /** After an order that failed since all CPUs big enough for it were busy. */
    fun start(now: Long) {
        cpus = CraftingHelper.lastBusyFittingCpus
        until = now + StockRules.BUSY_TICKS
    }

    fun end() {
        cpus = emptyList()
    }

    /** Whether the order can't start now. */
    fun mustWait(level: ServerLevel, network: NetworkSnapshot, now: Long): Boolean {
        if (cpus.isNotEmpty() && now < until && !CraftingHelper.anyIdle(level, network, cpus)) return true
        return CraftingHelper.cpuAvailability(level, network) == CraftingHelper.CpuAvailability.ALL_BUSY
    }
}
