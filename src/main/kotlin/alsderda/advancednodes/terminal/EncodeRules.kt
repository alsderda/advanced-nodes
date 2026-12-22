package alsderda.advancednodes.terminal

/**
 * The shape of a processing recipe the Advanced Terminal's Processing tab can write, kept
 * free of Minecraft so it can be tested: as many inputs and outputs as
 * the Processing Set editor has, each with a count, and at least one of each.
 */
object EncodeRules {
    const val COLUMNS = 3
    const val ROWS = 9
    const val INPUTS = COLUMNS * ROWS
    const val OUTPUTS = ROWS
    /** The Processing Set editor's own per-slot cap. */
    const val MAX_COUNT = Short.MAX_VALUE.toInt()

    sealed interface Check {
        data object Ok : Check
        data class Refused(val reason: String) : Check
    }

    /** [inputCounts] and [outputCounts] hold 0 for an empty slot, [optional] marks outputs
     *  the machine only sometimes makes. */
    fun checkProcessing(inputCounts: List<Int>, outputCounts: List<Int>, optional: List<Boolean> = List(OUTPUTS) { false }): Check = when {
        inputCounts.size != INPUTS || outputCounts.size != OUTPUTS || optional.size != OUTPUTS -> Check.Refused("Malformed recipe")
        (inputCounts + outputCounts).any { it < 0 || it > MAX_COUNT } -> Check.Refused("A count is out of range")
        outputCounts.all { it == 0 } -> Check.Refused("Add at least one output")
        outputCounts.indices.none { outputCounts[it] > 0 && !optional[it] } -> Check.Refused("At least one output must not be a chance output")
        inputCounts.all { it == 0 } -> Check.Refused("Add at least one input")
        else -> Check.Ok
    }

    /** A crafting grid can be written when it holds anything at all. */
    fun checkCrafting(gridEmpty: List<Boolean>): Check =
        if (gridEmpty.size != 9) Check.Refused("Malformed grid")
        else if (gridEmpty.all { it }) Check.Refused("Put a recipe in the crafting grid first")
        else Check.Ok

    /** The first empty slot of the first storage that has one, as (storage index, slot). */
    fun firstFree(storages: List<List<Boolean>>): Pair<Int, Int>? {
        for ((i, slots) in storages.withIndex()) {
            val slot = slots.indexOfFirst { it }
            if (slot >= 0) return i to slot
        }
        return null
    }
}
