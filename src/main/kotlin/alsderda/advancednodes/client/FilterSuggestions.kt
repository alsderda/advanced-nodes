package alsderda.advancednodes.client

/** What the Advanced Transfer Card's filter field offers. Free of Minecraft so it can be tested. */
object FilterSuggestions {

    /** Tags, or with no `#` typed also items, that contain [typed]: first those whose
     *  name starts with it, shortest first, then those whose mod does, then the rest. [items] and [tags] are sorted ids, tags without their `#`. */
    fun of(items: List<String>, tags: List<String>, typed: String): List<String> {
        val text = typed.trim().lowercase()
        val query = text.removePrefix("#")
        val hits = (if (text.startsWith("#")) emptyList() else items.filter { query in it }) + tags.filter { query in it }.map { "#$it" }
        if (query.isEmpty()) return hits.filter { it.startsWith("#") }
        val (named, others) = hits.filter { it != text }.partition { it.substringAfter(':').startsWith(query) }
        val (from, rest) = others.partition { it.removePrefix("#").startsWith(query) }
        return named.sortedBy { it.substringAfter(':').length } + from + rest
    }
}
