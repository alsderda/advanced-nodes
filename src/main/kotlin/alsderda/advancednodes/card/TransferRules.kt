package alsderda.advancednodes.card

/** The numbers behind the Advanced Transfer Card, free of Minecraft so they can be tested. */
object TransferRules {

    /** How much of an item or fluid to bring in: all that may move, or what a stock of [amount] lacks. */
    fun wanted(mode: TransferMode, amount: Int, inBlock: Long, cap: Long): Long = when (mode) {
        TransferMode.INSERT -> cap
        TransferMode.STOCK -> (amount - inBlock).coerceIn(0L, cap.coerceAtLeast(0L))
        TransferMode.EXTRACT -> 0L
    }

    /**
     * How many to craft after [moved] of a wanted [amount] came out of storage. What storage
     * still holds isn't crafted again, it only waits for its turn. Nothing is crafted until
     * the block has [room] for all that is still wanted, and no more than [limit] at a time.
     */
    fun toCraft(amount: Long, moved: Long, inStorage: Long, room: Long, limit: Int = TransferSettings.MAX_AMOUNT): Int =
        if (room < amount - moved) 0 else (amount - moved - inStorage).coerceIn(0L, limit.toLong()).toInt()

    /** What a run says about the wait until the next one. The later ones win over the earlier. */
    enum class Pace {
        /** Nothing to do, or the block has plenty: wait twice as long. */
        SLOWER,
        SAME,
        /** Back to the interval that is set. */
        FULL;

        /** How often the wait is doubled next, after [doubled] times now. */
        fun next(doubled: Int): Int = when (this) {
            SLOWER -> (doubled + 1).coerceAtMost(2)
            SAME -> doubled
            FULL -> 0
        }
    }

    /** The block has plenty when it holds this many times what a run brought. */
    const val PLENTY = 4L

    /**
     * The pace after a run that brought [moved] and left the block with [held] of it. What was
     * brought is about what the block used since the last run, so after a wait twice as long it
     * still has half of what it holds.
     */
    fun pace(moved: Long, held: Long): Pace = when {
        moved * PLENTY <= held -> Pace.SLOWER
        moved * 2 <= held -> Pace.SAME
        else -> Pace.FULL
    }

    /** Wait after an order that only lacked ingredients. Looking for them again reads no storage. */
    const val MISSING_RETRY_TICKS = 20L

    /** Ticks to wait before trying again after [failures] orders in a row didn't start or failed. */
    fun retryDelay(failures: Int): Long = (100L shl (failures - 1).coerceIn(0, 4)).coerceAtMost(1200L)
}
