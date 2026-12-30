package alsderda.advancednodes.tag

/**
 * Turns recipe tags into the ordinary recipe identities Nodeworks routes by. Free of
 * Minecraft so it can be tested.
 *
 * An Advanced Multi-Processing Handler in Tags mode never hands Nodeworks a tag. It
 * resolves its tag to the names of the sets carrying it and registers those as
 * rule-picked sets, which a Handler bound to the set by name always outranks.
 */
object TagResolution {

    /** One copy of a set in a network's own storage: its recipe id and its tag, empty
     *  for an ordinary Processing Set or an Advanced one left untagged. */
    data class Copy(val name: String, val tag: String)

    /**
     * Recipe id -> tag for every tagged recipe. Copies of one recipe share an id, so the
     * planner, the CPU and the handler lookup may each pick a different copy. Every copy
     * gets the same tag, the alphabetically first non-empty one, which no walk order
     * can change. A copy left untagged joins its tagged twin.
     */
    fun unify(copies: Iterable<Copy>): Map<String, String> {
        val tagOf = HashMap<String, String>()
        for (copy in copies) {
            if (copy.name.isEmpty() || copy.tag.isEmpty()) continue
            tagOf.merge(copy.name, copy.tag) { a, b -> minOf(a, b) }
        }
        return tagOf
    }

    /**
     * The recipe ids [tag] picks, sorted: every recipe tagged [tag], less those another
     * Handler binds by name ([boundElsewhere]), which outrank a tag. Only the first [most],
     * or all with 0.
     */
    fun resolve(tagByName: Map<String, String>, tag: String, most: Int = 0, boundElsewhere: (String) -> Boolean): List<String> {
        if (tag.isEmpty()) return emptyList()
        return tagByName.asSequence()
            .filter { it.value == tag && !boundElsewhere(it.key) }
            .map { it.key }
            .sorted()
            .take(if (most > 0) most else Int.MAX_VALUE)
            .toList()
    }

    /** Tag -> how many recipes carry it, for the Tags list. */
    fun counts(tagByName: Map<String, String>): Map<String, Int> =
        tagByName.values.groupingBy { it }.eachCount()
}
