package alsderda.advancednodes.star

import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.roundToInt

/** All a client knows of a Micro Star Storage it only looks at: how many comets circle in it and how bright they are. */
data class StarLook(val count: Int = 1, val glow: Int = 0) {
    /** From 0 for an empty storage to 1. */
    val brightness: Float get() = glow.toFloat() / MAX_GLOW

    companion object {
        const val MAX_COUNT = 12
        /** Two steps for each doubling, so a storage in use rarely has news for the clients. */
        const val MAX_GLOW = 62
        private const val MB_PER_BUCKET = 1000.0

        fun of(star: MicroStar): StarLook {
            val total = star.contents.slots.sumOf { it.held.toDouble() }
            return StarLook(
                countOf(star.stars, star.stars + StarRules.starsLeft(star.stars)),
                glowOf(if (star.settings.fluids) total / MB_PER_BUCKET else total),
            )
        }

        /** The first ones come quickly, each later one takes more Nether Stars, and the last one all [max]. */
        fun countOf(stars: Int, max: Int): Int =
            if (stars >= max) MAX_COUNT else 1 + ((MAX_COUNT - 1) * ln(1.0 + stars) / ln(1.0 + max)).toInt()

        /** Brightest from as many items as the 32-bit limit allows of one kind. */
        fun glowOf(items: Double): Int = (2 * log2(1 + items)).roundToInt().coerceAtMost(MAX_GLOW)
    }
}
