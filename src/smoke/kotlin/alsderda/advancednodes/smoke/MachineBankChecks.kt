// MachineBank, MachineProbe and StepOutcome are internal to Nodeworks. The smoke check
// drives them directly to see Advanced Nodes' Mixin on the real class.
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
package alsderda.advancednodes.smoke

import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.policy.AnDispatch
import alsderda.advancednodes.registry.AnBlocks
import damien.nodeworks.block.ProcessingHandlerBlock
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.script.cpu.MachineBank
import damien.nodeworks.script.cpu.MachineProbe
import damien.nodeworks.script.cpu.StepOutcome
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.state.BlockState

/**
 * Distributed, through Nodeworks' real machine bank: a bank built inside a call opened for
 * an Advanced Handler with Distributed on spreads. With it off, and for Nodeworks' own
 * Handlers, it fills one machine first, probes no further and never waits.
 */
internal object MachineBankChecks {

    fun run(
        level: ServerLevel,
        pos: BlockPos,
        place: (ServerLevel, BlockPos, BlockState) -> Unit,
        check: (String, Boolean, () -> Any?) -> Unit,
    ) {
        place(level, pos, AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER.defaultBlockState().setValue(ProcessingHandlerBlock.FACING, Direction.EAST))
        val handler = AdvancedHandler.of(level.getBlockEntity(pos))!!

        handler.setDistributed(true)
        val spread = bank(handler.entity, caps = LongArray(8) { 64 })
        check("Distributed spreads 40 batches over 8 machines", spread.delivered.contentEquals(LongArray(8) { 5 })) { spread.delivered.toList() }

        val large = bank(handler.entity, caps = LongArray(16) { 64 }, batches = 1000)
        check("Distributed spreads 1000 batches over 16 machines", large.delivered.sorted() == List(8) { 62L } + List(8) { 63L }) { large.delivered.toList() }

        // Peers are only waited for while one of them is full.
        check("Distributed waits for a full peer", bank(handler.entity, caps = longArrayOf(0, 64, 64)).waited) { null }

        handler.setDistributed(false)
        val focused = bank(handler.entity, caps = LongArray(8) { 64 })
        check("Distributed off fills one machine", focused.delivered.contentEquals(longArrayOf(40, 0, 0, 0, 0, 0, 0, 0))) { focused.delivered.toList() }
        check("Distributed off probes no further", focused.probed == listOf(0)) { focused.probed }
        check("Distributed off never waits for peers", !bank(handler.entity, caps = longArrayOf(0, 64, 64)).waited) { null }

        val overflow = bank(handler.entity, caps = longArrayOf(16, 64, 64), refuseAfter = mapOf(1 to 10L))
        check("Distributed off overflows into the next machine", overflow.delivered.contentEquals(longArrayOf(16, 10, 14))) { overflow.delivered.toList() }

        for (block in listOf(ModBlocks.PROCESSING_HANDLER, ModBlocks.MULTI_PROCESSING_HANDLER)) {
            place(level, pos, block.defaultBlockState())
            val normal = bank(level.getBlockEntity(pos) as ProcessingHandlerBlockEntity, caps = longArrayOf(0, 16, 64))
            val name = block.name.string
            check("$name fills one machine after the other", normal.delivered.contentEquals(longArrayOf(0, 16, 24))) { normal.delivered.toList() }
            check("$name never waits for peers", !normal.waited) { null }
        }

        AnDispatch.end()
        level.removeBlock(pos, false)
    }

    private class Run(val delivered: LongArray, val probed: List<Int>, val waited: Boolean)

    private fun bank(handler: ProcessingHandlerBlockEntity, caps: LongArray, refuseAfter: Map<Int, Long> = emptyMap(), batches: Long = 40): Run {
        val probed = ArrayList<Int>()
        val delivered = LongArray(caps.size)
        var waited = false
        AnDispatch.begin(handler)
        try {
            val bank = MachineBank(IntArray(caps.size)) { i ->
                probed += i
                MachineProbe(caps[i], 0, true)
            }
            bank.dispatch(batches, waitForPeers = { waited = true; 0 }) { i, share ->
                val accepted = refuseAfter[i]?.let { minOf(share, it) } ?: share
                delivered[i] += accepted
                StepOutcome(accepted, null, accepted < share)
            }
        } finally {
            AnDispatch.end()
        }
        return Run(delivered, probed, waited)
    }
}
