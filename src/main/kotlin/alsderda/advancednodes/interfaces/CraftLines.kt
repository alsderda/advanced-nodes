package alsderda.advancednodes.interfaces

/**
 * Which of the waiting crafts an output may go to, by the names of the cards. Free of Minecraft so it can be tested.
 *
 * An input Storage Card and an Extract card with the same name are one line. What comes from a named card goes to the
 * crafts on its line, then to those on none, but never to another line, whose own output is still to come.
 */
object CraftLines {
    /** What a card without a name has. */
    const val NONE = ""

    fun normalize(name: String?): String = name?.trim()?.lowercase().orEmpty()

    /** The [crafts] in the order an output of [line] goes to them. They come oldest first, and stay so within each group. */
    fun <T> order(line: String, crafts: List<T>, linesOf: (T) -> Set<String>): List<T> {
        val (free, named) = crafts.partition { linesOf(it).isEmpty() }
        return if (line == NONE) free + named else named.filter { line in linesOf(it) } + free
    }
}
