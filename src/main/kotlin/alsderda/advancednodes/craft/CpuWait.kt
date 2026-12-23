package alsderda.advancednodes.craft

import alsderda.advancednodes.stock.StockRules
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.script.CraftingHelper
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel

/** Remember the free space that was insufficient, never a fixed list of CPUs to wait for. */
class CpuWait {
    private data class Space(val count: Long, val types: Int)
    private var rejected: Map<BlockPos, Space>? = null
    private var until = 0L

    fun start(level: ServerLevel, network: NetworkSnapshot, now: Long) {
        rejected = buildMap {
            forEachIdle(level, network) { cpu ->
                put(cpu.blockPos, Space(cpu.bufferCapacity - cpu.bufferUsed, cpu.bufferTypesCapacity - cpu.bufferTypesUsed))
            }
        }
        until = now + StockRules.BUSY_TICKS
    }

    fun end() {
        rejected = null
    }

    fun mustWait(level: ServerLevel, network: NetworkSnapshot, now: Long): Boolean {
        val previous = rejected
        if (previous != null && now < until) {
            forEachIdle(level, network) { cpu ->
                val space = previous[cpu.blockPos] ?: return false
                if (cpu.bufferCapacity - cpu.bufferUsed > space.count ||
                    cpu.bufferTypesCapacity - cpu.bufferTypesUsed > space.types) return false
            }
            return true
        }
        return CraftingHelper.cpuAvailability(level, network) == CraftingHelper.CpuAvailability.ALL_BUSY
    }

    private inline fun forEachIdle(level: ServerLevel, network: NetworkSnapshot, visit: (CraftingCoreBlockEntity) -> Unit) {
        for (info in network.cpus) {
            if (!level.isLoaded(info.pos) || !level.shouldTickBlocksAt(info.pos)) continue
            val cpu = level.getBlockEntity(info.pos) as? CraftingCoreBlockEntity ?: continue
            if (cpu.isFormed && cpu.scheduler.isIdle && !cpu.isCrafting) visit(cpu)
        }
    }
}
