package alsderda.advancednodes.stock

/** The numbers behind the Stock Manager, free of Minecraft so they can be tested. */
object StockRules {
    const val MAX_STOCK = 1_000_000
    const val MAX_BATCH = 100_000
    const val MAX_CPUS = 64
    const val MAX_GROUPS = 64
    const val MAX_ITEMS = 128
    const val MAX_NAME = 32

    /** Storage is counted once a round for all items, so looking at one costs next to nothing.
     *  Planning an order doesn't. A round that has more of either goes on in the next tick. */
    const val ITEMS_PER_TICK = 256
    const val ORDERS_PER_TICK = 4
    const val ROUND_TICKS = 40L

    /** With the screen open, so its numbers keep up. */
    const val WATCHED_ROUND_TICKS = 20L

    /** Wait after loading before the first order, for the rest of the network to load. */
    const val SETTLE_TICKS = 40L

    /** How long an order for which only busy CPUs are big enough waits for just those. After that
     *  it is planned anew, since its ingredients or the CPUs may have changed. */
    const val BUSY_TICKS = 600L

    /** Wait after the numbers of a group were changed: they are sent with every key typed, and
     *  half a number shouldn't be ordered. */
    const val EDIT_TICKS = 100L

    /** How many to order: a whole batch once storage holds less than the stock. */
    fun order(stored: Long, stock: Int, batch: Int): Int = if (stored < stock) batch else 0

    fun mayOrder(running: Int, maxCpus: Int): Boolean = running < maxCpus

    /** [items] in the order a group shows them, by name or by status with the ones that need
     *  attention first, and only those with the status [only] when there is one. */
    fun <T> arrange(items: List<T>, byStatus: Boolean, only: StockState?, name: (T) -> String, state: (T) -> StockState): List<T> {
        val sorted = items.filter { only == null || state(it) == only }.map { it to name(it).lowercase() }.sortedBy { it.second }
        return (if (byStatus) sorted.sortedBy { StockState.BY_URGENCY.indexOf(state(it.first)) } else sorted).map { it.first }
    }

    /** A name not used yet, for a group just made. [name] is the one with a number. */
    fun newName(taken: Collection<String>, name: (Int) -> String): String = generateSequence(1) { it + 1 }.map(name).first { it !in taken }

    /** Every word of [query] in [text], in any order. Both lower case. */
    fun matches(text: String, query: String): Boolean = query.split(' ').all { it in text }

    /** Sorts names alphabetically, with "Group 2" before "Group 10". */
    fun sortKey(name: String): String = NUMBER.replace(name.trim().lowercase()) { it.value.padStart(NUMBER_WIDTH, '0') }

    private const val NUMBER_WIDTH = 32
    private val NUMBER = Regex("[0-9]+")
}
