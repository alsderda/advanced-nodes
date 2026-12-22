package alsderda.advancednodes.stock

/** The numbers behind the Stock Manager, free of Minecraft so they can be tested. */
object StockRules {
    const val MAX_STOCK = 1_000_000
    const val MAX_BATCH = 100_000
    const val MAX_CPUS = 64
    const val MAX_GROUPS = 64
    const val MAX_ITEMS = 128
    const val MAX_NAME = 32

    /** Items looked at per tick. A round over all of them takes at least [ROUND_TICKS]. */
    const val ITEMS_PER_TICK = 4
    const val ROUND_TICKS = 20L

    /** Wait after loading before the first order, for the rest of the network to load. */
    const val SETTLE_TICKS = 40L

    /** How many to order: a whole batch once storage holds less than the stock. */
    fun order(stored: Long, stock: Int, batch: Int): Int = if (stored < stock) batch else 0

    fun mayOrder(running: Int, maxCpus: Int): Boolean = running < maxCpus

    /** A name not used yet, for a group just made. */
    fun newName(taken: Collection<String>): String = generateSequence(1) { it + 1 }.map { "Group $it" }.first { it !in taken }

    /** Every word of [query] in [text], in any order. Both lower case. */
    fun matches(text: String, query: String): Boolean = query.split(' ').all { it in text }
}
