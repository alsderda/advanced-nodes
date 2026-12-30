package alsderda.advancednodes.star

import alsderda.advancednodes.config.AnServerConfig
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.roundToLong

/** How much of one item, or mB of one fluid, a Micro Star Storage keeps. What goes in beyond that is gone. */
enum class StarLimit(val max: Long) {
    BITS_32(Int.MAX_VALUE.toLong()),
    BITS_64(Long.MAX_VALUE),
}

/** The numbers behind a Micro Star Storage, most of them from the config. */
object StarRules {
    private const val BITS_32 = 31.0
    private const val BITS_64 = 63.0

    private val config get() = AnServerConfig.microStar

    /** The slots with [stars] of the item that adds them, a Nether Star unless the config says otherwise. It can have
     *  been given more than count now. */
    fun slots(stars: Int): Int = (config.startingSlots + stars.toLong() * config.slotsPerItem).coerceAtMost(config.maxSlots.toLong()).toInt()

    /** How many more it takes until it has all slots. */
    fun starsLeft(stars: Int): Int = ((config.maxSlots - config.startingSlots + config.slotsPerItem - 1) / config.slotsPerItem - stars).coerceAtLeast(0)

    /** How many slots each item or fluid takes. */
    fun slotsEach(fluids: Boolean, limit: StarLimit): Int =
        (if (fluids) config.slotsPerFluid else 1) * (if (limit == StarLimit.BITS_64) config.slotFactor64Bit else 1)

    /** How many kinds of items or fluids fit in. */
    fun room(stars: Int, fluids: Boolean, limit: StarLimit): Int = slots(stars) / slotsEach(fluids, limit)

    /** FE per tick for the [largest] count of one item, or mB of one fluid. Each doubling adds the same share, a
     *  bigger one below the 32-bit limit than above it. */
    fun cost(largest: Long): Long {
        if (!config.needsEnergy) return 0L
        val bits = log2(largest.coerceAtLeast(1L).toDouble())
        val at32 = config.energyAt32Bit.toDouble()
        val cost = if (bits < BITS_32) config.energyAtOne * (at32 / config.energyAtOne).pow(bits / BITS_32)
            else at32 * (config.energyAt64Bit / at32).pow((bits - BITS_32) / (BITS_64 - BITS_32))
        return cost.roundToLong()
    }

    /** Never below what is [stored], so after the cost went down it only shrinks as the FE are used. */
    fun capacity(cost: Long, stored: Long): Long = maxOf(cost * config.bufferTicks, stored)

    /** What a storage that ran out needs to start again. */
    fun restartAt(cost: Long): Long = cost * minOf(config.restartTicks, config.bufferTicks)

    /** Whether players may choose [limit]. */
    fun isAllowed(limit: StarLimit): Boolean = limit != StarLimit.BITS_64 || config.allow64Bit

    /** Whether [limit] can be chosen with slots for [used] kinds and [largest] of one of them. */
    fun canLimit(limit: StarLimit, largest: Long, used: Int, stars: Int, fluids: Boolean): Boolean =
        isAllowed(limit) && largest <= limit.max && used <= room(stars, fluids, limit)

    /** What a slot with [count] holds after [amount] more. Only what is above [limit] is lost, never what was there. */
    fun add(count: Long, amount: Int, limit: StarLimit): Long = when {
        count >= limit.max -> count
        amount > limit.max - count -> limit.max
        else -> count + amount
    }
}
