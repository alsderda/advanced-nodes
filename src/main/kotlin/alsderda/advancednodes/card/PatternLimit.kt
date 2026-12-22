package alsderda.advancednodes.card

import java.util.regex.Pattern

/** Matches a player's pattern on the server without letting it run for minutes. */
internal object PatternLimit {
    /** An ordinary pattern looks at an id's letters a few hundred times. */
    private const val MAX_READS = 20_000

    private class TooMuch : RuntimeException(null, null, false, false)

    private class Counted(private val text: String) : CharSequence {
        private var reads = 0
        override val length get() = text.length
        override fun get(index: Int): Char = if (++reads > MAX_READS) throw TooMuch() else text[index]
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = text.subSequence(startIndex, endIndex)
        override fun toString() = text
    }

    /** False as well when [pattern] takes too long to tell. */
    fun matches(pattern: Pattern, text: String): Boolean = try {
        pattern.matcher(Counted(text)).matches()
    } catch (_: TooMuch) {
        false
    }
}
