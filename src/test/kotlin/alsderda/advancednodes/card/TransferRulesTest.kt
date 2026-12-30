package alsderda.advancednodes.card

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TransferRulesTest {

    @Test
    fun insertTakesAllItMayAndStockOnlyWhatIsMissing() {
        assertEquals(576L, TransferRules.wanted(TransferMode.INSERT, 4, 1000, 576))
        assertEquals(24L, TransferRules.wanted(TransferMode.STOCK, 64, 40, 576))
        assertEquals(100L, TransferRules.wanted(TransferMode.STOCK, 1000, 0, 100))
        assertEquals(0L, TransferRules.wanted(TransferMode.STOCK, 64, 80, 576))
        assertEquals(0L, TransferRules.wanted(TransferMode.EXTRACT, 64, 0, 576))
    }

    @Test
    fun craftsOnlyWhatStorageLacksAndOnlyFullBatches() {
        assertEquals(64, TransferRules.toCraft(64, 0, 0, 1000))
        assertEquals(Int.MAX_VALUE, TransferRules.toCraft(Int.MAX_VALUE.toLong(), 0, 0, Long.MAX_VALUE))
        assertEquals(14, TransferRules.toCraft(64, 20, 30, 1000))
        // Storage has it, it just wasn't moved yet.
        assertEquals(0, TransferRules.toCraft(64, 0, 64, 1000))
        // The block must hold all of it.
        assertEquals(0, TransferRules.toCraft(64, 0, 0, 63))
        assertEquals(64, TransferRules.toCraft(64, 0, 0, 64))
        assertEquals(44, TransferRules.toCraft(64, 20, 0, 44))
    }

    /** The amount left right before each refill of a block that holds 64 and uses [perInterval], and how long it then waited. */
    private fun refills(perInterval: Long, runs: Int = 50): List<Pair<Long, Int>> {
        var doubled = 0
        return List(runs) {
            val wait = 1 shl doubled
            val left = 64 - perInterval * wait
            doubled = TransferRules.pace(64 - left, 64).next(doubled)
            left to wait
        }
    }

    @Test
    fun aBlockWithPlentyIsFilledLessOften() {
        assertEquals(4, refills(1).last().second)
        assertEquals(4, refills(8).last().second)
        assertEquals(2, refills(16).last().second)
        assertEquals(1, refills(20).last().second)
        assertEquals(1, refills(64).last().second)
    }

    @Test
    fun waitingLongerNeverEmptiesABlock() {
        for (used in 1L..32L) assertEquals(true, refills(used).all { it.first >= 32 }, "uses $used")
    }

    @Test
    fun aRunThatFillsAnEmptyBlockIsFollowedByAnother() {
        assertEquals(0, TransferRules.pace(64, 64).next(2))
        assertEquals(0, TransferRules.pace(1, 1).next(2))
    }

    @Test
    fun retriesSlowDown() {
        assertEquals(listOf(100L, 200L, 400L, 800L, 1200L, 1200L), (1..6).map(TransferRules::retryDelay))
    }
}
