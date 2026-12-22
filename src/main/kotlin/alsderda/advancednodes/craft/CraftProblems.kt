package alsderda.advancednodes.craft

/**
 * Why a craft couldn't start or failed, in words that say what to do about it. Nodeworks'
 * reasons are partly written for its log, with item and recipe ids. Each text here is a short
 * title, a line break, and the details. Free of Minecraft so it can be tested.
 */
object CraftProblems {
    val NO_CONTROLLER = text("No Network Controller", "Crafting needs a Network Controller on the network.")
    val NO_CPU = text("No Crafting CPU", "Add a Crafting Core with a Crafting Buffer to the network.")
    val NO_RECIPE = text("No recipe on the network", "Nothing on the network crafts this item. Its Instruction or Processing Set may be gone, or nothing handles it.")
    val CPU_REMOVED = text("Crafting CPU was removed", "It was broken or replaced while it was crafting this.")

    private fun text(title: String, details: String) = "$title\n$details"

    fun title(problem: String): String = problem.substringBefore('\n')

    /** [problem] in lines of at most [width] characters, broken between words. */
    fun lines(problem: String, width: Int = 50): List<String> = problem.lines().flatMap { line ->
        val out = ArrayList<String>()
        for (word in line.split(' ')) {
            if (out.isNotEmpty() && out.last().length + 1 + word.length <= width) out[out.lastIndex] += " $word" else out += word
        }
        out
    }

    private const val LESS_AT_ONCE = "Add Crafting Buffers to it, or craft fewer at a time."

    /** The first pattern found in Nodeworks' reason says it. Gets the match, the name of what the step makes, and item names by id. */
    private val RULES: List<Pair<Regex, (List<String>, String, (String) -> String) -> String>> = listOf(
        Regex("""^Missing ingredients: (.+)\. No recipe""") to { m, _, _ ->
            text("Missing ${m[1]}", "Storage doesn't have enough, and nothing on the network crafts it.")
        },
        Regex("""^No handler for: (.+?)\. Bind""") to { m, _, _ -> noHandler(m[1]) },
        Regex("""^Craft needs (\d+) unique item types, CPU only holds (\d+)""") to { m, _, _ ->
            text("CPU storage too small", "This craft needs room for ${m[1]} different items. The largest Crafting CPU has room for ${m[2]}. Add Crafting Buffers to it.")
        },
        Regex("""^Craft needs up to (\d+) items.*CPU only holds (\d+)""") to { m, _, _ ->
            text("CPU storage too small", "This craft needs room for ${m[1]} items. The largest Crafting CPU has room for ${m[2]}. $LESS_AT_ONCE")
        },
        Regex("""^Craft requires up to (\d+) items.*CPU only holds (\d+)""") to { m, _, _ ->
            text("CPU storage too small", "This craft needs room for at least ${m[1]} items. The largest Crafting CPU has room for ${m[2]}. $LESS_AT_ONCE")
        },
        Regex("""^All Crafting CPUs that can fit""") to { _, _, _ ->
            text("All CPUs are busy", "Every Crafting CPU with enough storage for this craft is busy. Wait for one, or add another.")
        },
        Regex("""^The only Crafting CPUs that can fit""") to { _, _, _ ->
            text("CPU isn't loaded", "The only Crafting CPUs with enough storage are in chunks that aren't running. Go near them or keep their chunks loaded.")
        },
        Regex("""^No formed Crafting CPU""") to { _, _, _ ->
            text("CPU isn't complete", "A Crafting Core needs at least one Crafting Buffer next to it. A CPU in an unloaded chunk doesn't count.")
        },
        Regex("""^No Crafting CPU on the network\.$""") to { _, _, _ -> NO_CPU },
        Regex("""^Network storage full, dropped (.+) on ground""") to { m, _, _ ->
            text("Storage is full", "There was no room for ${m[1]}. They were dropped at the Crafting CPU.")
        },
        Regex("""^Pulled \d+ of (\S+), (\d+) still missing""") to { m, _, name ->
            text("Missing ${m[2]}× ${name(m[1])}", "It was there when the craft was planned, but something else took it from storage first.")
        },
        Regex("""^Missing ingredient while crafting (.+)\. Needed (.+), had (\d+)""") to { m, _, _ ->
            text("Ingredients ran out", "Crafting ${m[1]} needed ${m[2]}, but the Crafting CPU had ${m[3]}.")
        },
        Regex("""^Process input missing: (\S+) x(\d+) \(buffer has (\d+)\)""") to { m, item, name ->
            text("Ingredients ran out", "Making $item needed ${m[2]}× ${name(m[1])}, but the Crafting CPU had ${m[3]}.")
        },
        Regex("""^Buffer refused""") to { _, _, _ ->
            text("CPU storage too small", "The Crafting CPU ran out of room during the craft. $LESS_AT_ONCE")
        },
        Regex("""^Deliver wanted (\d+) of (\S+) but buffer has (\d+)""") to { m, _, name ->
            text("Made too few", "The craft ended with ${m[3]} of ${m[1]}× ${name(m[2])}.")
        },
        Regex("""never appeared after|^No processing API for""") to { _, item, _ -> noHandler(item) },
        Regex("""no output storage cards on micro-network with channel (\w+)""") to { m, item, _ ->
            text("Machine has no output", "The Processing Handler for $item has no Storage Card on the ${m[1].replace('_', ' ')} channel to take the results from.")
        },
        Regex("""couldn't progress for""") to { _, item, _ ->
            text("Machine takes no items", "The machine for $item didn't take the ingredients. Check that it has room, and that its cards let them in.")
        },
        Regex("""^Processing handler failed|^Resume polling failed: [^,]*$|^Pending job failed|completed sync with failure""") to { _, item, _ ->
            text("Machine didn't finish", "The machine for $item didn't give back the result in time. Check that it runs and has what it needs.")
        },
        Regex("""^No crafting recipe matched|^Recipe assemble returned empty|^Could not resolve recipe pattern""") to { _, _, _ ->
            text("Recipe doesn't work", "An Instruction Set used for this craft has a recipe that no longer exists. Encode it again.")
        },
        Regex("""^Cancelled""") to { _, _, _ -> text("Cancelled", "The craft was cancelled at the Crafting CPU. It is tried again in a moment.") },
    )

    private fun noHandler(item: String) = text("No machine for $item", "The network has the recipe, but nothing handles it. Set it on a Crafting Card, a Processing Handler or a script.")

    /**
     * [reason] is what Nodeworks says, null when it says nothing. [recipe] is the id of the
     * processing recipe that failed and [item] the name of what that makes.
     */
    fun explain(reason: String?, recipe: String? = null, item: String? = null, nameOf: (String) -> String = { it }): String {
        val said = reason?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim()
            ?: return text("Craft failed", "The Crafting CPU didn't say why.")
        val made = item ?: "one of the steps"
        for ((pattern, say) in RULES) pattern.find(said)?.let { return say(it.groupValues, made, nameOf) }
        return text("Craft failed", if (recipe.isNullOrEmpty()) said else said.replace(recipe, made))
    }
}
