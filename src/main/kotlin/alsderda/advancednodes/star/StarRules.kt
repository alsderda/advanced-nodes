package alsderda.advancednodes.star

import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToLong

/** How much of one item a Micro Star Storage keeps. What goes in beyond that is gone. */
enum class StarLimit(val max: Long) {
    BITS_32(Int.MAX_VALUE.toLong()),
    BITS_64(Long.MAX_VALUE),
}

/** The numbers behind a Micro Star Storage. */
object StarRules {
    const val MAX_SLOTS = 256

    /** What it costs with the 32-bit limit of an item in it, in FE per tick. */
    private const val COST_32 = 50_000.0
    /** As [COST_32], with the 64-bit limit. */
    private const val COST_64 = 50_000_000.0
    private const val BITS_32 = 31.0
    private const val BITS_64 = 63.0

    private const val CAPACITY_TICKS = 1000L

    /** How long the FE have to last before a storage that ran out starts again. */
    private const val RESTART_TICKS = 100L

    /** FE per tick for the [largest] count of one item, on a curve through the costs at both limits. */
    fun cost(largest: Long): Long {
        val exponent = log2(COST_64 / COST_32) / (BITS_64 - BITS_32)
        return (COST_32 * 2.0.pow((log2(largest.coerceAtLeast(1L).toDouble()) - BITS_32) * exponent)).roundToLong()
    }

    /** Never below what is [stored], so after the cost went down it only shrinks as the FE are used. */
    fun capacity(cost: Long, stored: Long): Long = maxOf(cost * CAPACITY_TICKS, stored)

    fun restartAt(cost: Long): Long = cost * RESTART_TICKS

    /** What a slot with [count] holds after [amount] more. One already above [limit] stays as it is. */
    fun add(count: Long, amount: Int, limit: StarLimit): Long = when {
        count >= limit.max -> count
        amount > limit.max - count -> limit.max
        else -> count + amount
    }
}
