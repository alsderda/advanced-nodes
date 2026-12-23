package alsderda.advancednodes.client

/** What the Advanced Transfer Card's filter field offers. Free of Minecraft so it can be tested. */
object FilterSuggestions {
    private const val FLUID = "\$fluid:"

    /** Tags, or with no `#` typed also items and fluids, that contain [typed]: first those whose
     *  name starts with it, shortest first, then those whose mod does, then the rest. Once `$fluid:`
     *  is typed only fluids and their tags. All lists are sorted ids, without `#` and `$fluid:`. */
    fun of(items: List<String>, tags: List<String>, typed: String, fluids: List<String> = emptyList(), fluidTags: List<String> = emptyList()): List<String> {
        val text = typed.trim().lowercase()
        if (text.length > 1 && text != FLUID && FLUID.startsWith(text)) return fluids.map { FLUID + it }
        if (text.startsWith(FLUID)) {
            val inner = text.removePrefix(FLUID)
            return ranked(if (inner.startsWith("#")) emptyList() else fluids, fluidTags, inner).map { FLUID + it }
        }
        val onlyTags = text.isEmpty() || text.startsWith("#")
        return ranked(if (onlyTags) emptyList() else items + fluids.map { FLUID + it }, tags, text)
    }

    private fun bare(rule: String) = rule.removePrefix(FLUID).removePrefix("#")

    private fun ranked(ids: List<String>, tags: List<String>, text: String): List<String> {
        val query = text.removePrefix("#")
        val hits = ids.filter { query in bare(it) } + tags.filter { query in it }.map { "#$it" }
        if (query.isEmpty()) return hits
        val (named, others) = hits.filter { it != text }.partition { bare(it).substringAfter(':').startsWith(query) }
        val (from, rest) = others.partition { bare(it).startsWith(query) }
        return named.sortedBy { bare(it).substringAfter(':').length } + from + rest
    }
}
