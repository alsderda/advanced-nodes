package alsderda.advancednodes.star

import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToLong

/** How much of one item, or mB of one fluid, a Micro Star Storage keeps. What goes in beyond that is gone. */
enum class StarLimit(val max: Long) {
    BITS_32(Int.MAX_VALUE.toLong()),
    BITS_64(Long.MAX_VALUE),
}

/** What a Micro Star Storage brings in from the other storages of its network. */
enum class StarPull(val listed: Boolean, val more: Boolean) {
    OFF(false, false),
    /** What its whitelist names. */
    WHITELIST(true, false),
    /** More of what it has. */
    CONTENTS(false, true),
    BOTH(true, true);

    val next: StarPull get() = entries[(ordinal + 1) % entries.size]
}

/** The numbers behind a Micro Star Storage. */
object StarRules {
    const val MAX_SLOTS = 256

    /** The slots it has without any Nether Stars. Each star adds one. */
    const val BASE_SLOTS = 4
    const val MAX_STARS = MAX_SLOTS - BASE_SLOTS

    /** How many slots a fluid takes with the 32-bit limit. An item takes one. */
    private const val FLUID_SLOTS = 4

    /** With the 64-bit limit, everything takes this many times the slots. */
    private const val SLOTS_64 = 16

    /** What it costs with one item in it, in FE per tick. */
    private const val COST_1 = 5.0
    /** As [COST_1], with the 32-bit limit of an item. */
    private const val COST_32 = 50_000.0
    /** As [COST_1], with the 64-bit limit of an item. */
    private const val COST_64 = 50_000_000.0
    private const val BITS_32 = 31.0
    private const val BITS_64 = 63.0

    private const val CAPACITY_TICKS = 1000L

    /** How long the FE have to last before a storage that ran out starts again. */
    private const val RESTART_TICKS = 100L

    fun slots(stars: Int): Int = BASE_SLOTS + stars

    /** How many slots each item or fluid takes. */
    fun slotsEach(fluids: Boolean, limit: StarLimit): Int = (if (fluids) FLUID_SLOTS else 1) * (if (limit == StarLimit.BITS_64) SLOTS_64 else 1)

    /** How many kinds of items or fluids fit in. */
    fun room(stars: Int, fluids: Boolean, limit: StarLimit): Int = slots(stars) / slotsEach(fluids, limit)

    /** FE per tick for the [largest] count of one item, or mB of one fluid. Each doubling adds the same share, a
     *  bigger one below the 32-bit limit than above it. */
    fun cost(largest: Long): Long {
        val bits = log2(largest.coerceAtLeast(1L).toDouble())
        val cost = if (bits < BITS_32) COST_1 * (COST_32 / COST_1).pow(bits / BITS_32)
            else COST_32 * (COST_64 / COST_32).pow((bits - BITS_32) / (BITS_64 - BITS_32))
        return cost.roundToLong()
    }

    /** Never below what is [stored], so after the cost went down it only shrinks as the FE are used. */
    fun capacity(cost: Long, stored: Long): Long = maxOf(cost * CAPACITY_TICKS, stored)

    fun restartAt(cost: Long): Long = cost * RESTART_TICKS

    /** Whether [limit] can be chosen with [used] kinds inside and [largest] of one of them. */
    fun canLimit(limit: StarLimit, largest: Long, used: Int, stars: Int, fluids: Boolean): Boolean =
        largest <= limit.max && used <= room(stars, fluids, limit)

    /** What a slot with [count] holds after [amount] more. Only what is above [limit] is lost, never what was there. */
    fun add(count: Long, amount: Int, limit: StarLimit): Long = when {
        count >= limit.max -> count
        amount > limit.max - count -> limit.max
        else -> count + amount
    }

    /** The rules a filter has [now], with a player's change from [shown] to [edited]. Someone else may have changed
     *  it since it was shown. */
    fun merge(now: List<String>, shown: List<String>, edited: List<String>): List<String> =
        if (now == shown) edited else ((now - (shown - edited.toSet()).toSet()) + (edited - shown.toSet())).distinct()
}
