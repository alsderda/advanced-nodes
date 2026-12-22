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
        assertEquals(14, TransferRules.toCraft(64, 20, 30, 1000))
        // Storage has it, it just wasn't moved yet.
        assertEquals(0, TransferRules.toCraft(64, 0, 64, 1000))
        // The block must hold all of it.
        assertEquals(0, TransferRules.toCraft(64, 0, 0, 63))
        assertEquals(64, TransferRules.toCraft(64, 0, 0, 64))
        assertEquals(44, TransferRules.toCraft(64, 20, 0, 44))
    }

    @Test
    fun retriesSlowDown() {
        assertEquals(listOf(100L, 200L, 400L, 800L, 1200L, 1200L), (1..6).map(TransferRules::retryDelay))
    }
}
