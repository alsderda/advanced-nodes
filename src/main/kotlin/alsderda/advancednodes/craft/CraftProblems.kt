package alsderda.advancednodes.craft

import alsderda.advancednodes.text
import damien.nodeworks.resource.ResourceTypes
import net.minecraft.network.chat.Component
import net.minecraft.world.item.DyeColor

/**
 * Why a craft couldn't start or failed, in words that say what to do about it. Nodeworks'
 * reasons are partly written for its log, with item and recipe ids. The unit tests check that
 * Nodeworks still has the texts looked for here.
 */
object CraftProblems {
    val NO_CONTROLLER = problem("no_controller")
    val NO_CPU = problem("no_cpu")
    val NO_RECIPE = problem("no_recipe")
    val CPU_REMOVED = problem("cpu_removed")
    val CPUS_BUSY = problem("cpus_busy")

    /** The longest reason passed on as Nodeworks says it. */
    private const val MAX_REASON = 400

    /** The texts `problem.[id]`, which gets [title], and `problem.[id].details`, which gets [details]. */
    private fun problem(id: String, title: List<Any> = emptyList(), details: List<Any> = emptyList()) =
        Problem(text("problem.$id", *title.toTypedArray()), text("problem.$id.details", *details.toTypedArray()))

    /** Something Nodeworks says, and what to make of it. */
    class Rule(val pattern: Regex, val say: (Match) -> Problem)

    /** What a [Rule] found: the parts of the reason, the name of [made], which the failed step makes, and names of items by id. */
    class Match(private val groups: List<String>, val made: Component, private val nameOf: (String) -> Component) {
        operator fun get(i: Int): String = groups[i]
        fun item(i: Int): Component = nameOf(groups[i])
    }

    /** The first one that matches says it. */
    val RULES: List<Rule> = listOf(
        rule("""^Missing ingredients: (.+)\. No recipe""") { problem("missing", title = listOf(it[1])) },
        rule("""^No handler for: (.+?)\. Bind""") { noHandler(it[1]) },
        rule("""^Craft needs (\d+) unique item types, CPU only holds (\d+)""") { problem("too_many_types", details = listOf(it[1], it[2])) },
        rule("""^Craft needs up to (\d+) items.*CPU only holds (\d+)""") { problem("too_many_items", details = listOf(it[1], it[2])) },
        rule("""^All Crafting CPUs that can fit""") { CPUS_BUSY },
        rule("""^The only Crafting CPUs that can fit""") { problem("cpu_not_loaded") },
        rule("""^No formed Crafting CPU""") { problem("cpu_incomplete") },
        rule("""^No Crafting CPU on the network\.$""") { NO_CPU },
        rule("""^Network storage full, dropped (.+) on ground""") { problem("storage_full", details = listOf(it[1])) },
        rule("""^Network storage has no room for (.+)\.$""") { problem("no_room", details = listOf(it[1])) },
        rule("""^No Storage Card on channel (\w+) takes (.+)\.$""") { problem("not_stored", details = listOf(it[2], colorName(it[1]))) },
        rule("""^No Storage Card takes (.+)\.$""") { problem("not_stored_anywhere", details = listOf(it[1])) },
        rule("""^Pulled \d+(?: \S+)? of (.+), (\d+(?: \S+)?) still missing""") { problem("taken_meanwhile", title = listOf(times(it[2]), it.item(1))) },
        rule("""^Missing ingredient while crafting (.+)\. Needed (.+), had (\d+)""") { problem("ran_out", details = listOf(it[1], it[2], it[3])) },
        rule("""^Process input missing: (\S+) x(\d+) \(buffer has (\d+)\)""") { problem("ran_out_processing", details = listOf(it.made, times(amount(it[1], it[2])), it.item(1), amount(it[1], it[3]))) },
        rule("""^Buffer refused""") { problem("cpu_full") },
        rule("""^Deliver wanted (\d+(?: \S+)?) of (.+) but buffer has (\d+(?: \S+)?)""") { problem("made_too_few", details = listOf(it[3], times(it[1]), it.item(2))) },
        rule("""never appeared after""") { noHandler(it.made) },
        rule("""^No processing API for""") { noHandler(it.made) },
        rule("""no output storage cards on micro-network with channel (\w+)""") {
            problem("no_output", details = listOf(it.made, colorName(it[1].lowercase())))
        },
        rule("""couldn't progress for""") { problem("takes_nothing", details = listOf(it.made)) },
        rule("""^Processing handler failed""") { unfinished(it) },
        rule("""^Resume polling failed: [^,]*$""") { unfinished(it) },
        rule("""^Pending job failed""") { unfinished(it) },
        rule("""completed sync with failure""") { unfinished(it) },
        rule("""^No crafting recipe matched""") { problem("recipe_broken") },
        rule("""^Recipe assemble returned empty""") { problem("recipe_broken") },
        rule("""^Could not resolve recipe pattern""") { problem("recipe_broken") },
        rule("""^Cancelled""") { problem("cancelled") },
    )

    /** What Nodeworks puts in front of why a processing step failed: what it makes, and the handler with its position. */
    private val STEP = Regex("""^Making .+? with the (.+? at -?\d+, -?\d+, -?\d+.*?): """)

    /** No Storage Card is on the channel crafts should go to. */
    fun noStorageOn(channel: DyeColor): Problem = problem("no_storage", details = listOf(colorName(channel.serializedName)))

    private fun colorName(color: String) = Component.translatable("color.minecraft.$color")
    private fun rule(pattern: String, say: (Match) -> Problem) = Rule(Regex(pattern), say)
    /** `3×`, or `1500 mB` as it is. */
    private fun times(amount: String) = if (amount.last().isDigit()) "$amount×" else amount
    private fun amount(id: String, count: String) = ResourceTypes.of(id)?.amountText(count.toLong()) ?: count
    private fun noHandler(item: Any) = problem("no_machine", title = listOf(item))
    private fun unfinished(found: Match) = problem("unfinished", details = listOf(found.made))

    /**
     * [reason] is what Nodeworks says, null when it says nothing. [recipe] is the id of the
     * processing recipe that failed and [item] the name of what that makes.
     */
    fun explain(reason: String?, recipe: String? = null, item: Component? = null, nameOf: (String) -> Component = { Component.literal(it) }): Problem {
        val line = reason?.lineSequence()?.firstOrNull { it.isNotBlank() }?.trim() ?: return problem("unknown")
        val step = STEP.find(line) ?: return explainLine(line, recipe, item, nameOf)
        val problem = explainLine(line.substring(step.range.last + 1), recipe, item, nameOf)
        val handler = text("problem.handled_by", step.groupValues[1])
        return Problem(problem.title, problem.details?.let { Component.empty().append(it).append("\n").append(handler) } ?: handler)
    }

    private fun explainLine(said: String, recipe: String?, item: Component?, nameOf: (String) -> Component): Problem {
        val made = item ?: text("problem.a_step")
        for (rule in RULES) rule.pattern.find(said)?.let { return rule.say(Match(it.groupValues, made, nameOf)) }
        val readable = if (recipe.isNullOrEmpty()) said else said.replace(recipe, made.string)
        return Problem(text("problem.unknown"), Component.literal(readable.take(MAX_REASON)))
    }
}
