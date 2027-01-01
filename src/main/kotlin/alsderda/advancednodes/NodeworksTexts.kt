package alsderda.advancednodes

/** Parts of Nodeworks' own texts that Advanced Nodes looks for, checked against its classes in
 *  the unit tests. Nodeworks doesn't translate them. */
object NodeworksTexts {
    /** Who has a recipe, followed by where it is. */
    const val HANDLER = "a handler at "
    /** The Diagnostic Tool's line for what a Handler is bound to. */
    const val RECIPES = "Recipes: "
    const val NOT_BOUND = "Not bound"
    /** Together the start of its line for a Handler's output channel. */
    const val CHANNEL = "__channelL:"
    const val OUTPUTS = "Outputs"
    /** The Diagnostic Tool's lines for a Storage Meter. */
    const val TARGET = "Target: "
    const val STORED = "Stored: "
    const val THRESHOLD = "Threshold: "
    /** In every reason about a craft that needs a larger CPU. */
    const val CPU_TOO_SMALL = "CPU only holds "
    const val NO_CPU = "No Crafting CPU on the network."

    val ALL = listOf(HANDLER, RECIPES, NOT_BOUND, CHANNEL, OUTPUTS, TARGET, STORED, THRESHOLD, CPU_TOO_SMALL, NO_CPU)
}
