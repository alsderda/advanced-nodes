package alsderda.advancednodes.handler

/**
 * How many recipes may run through an Advanced Multi-Processing Handler at once. Free of
 * Minecraft so it can be tested. [id] is the wire value and [key] the saved one, neither
 * may change.
 */
enum class ParallelMode(val id: Int, val key: String) {
    /** One recipe at a time, Nodeworks' Parallel off. */
    OFF(0, "off"),

    /** One recipe on each input card, see [alsderda.advancednodes.policy.PerCardDispatch]. */
    PER_INPUT_CARD(1, "per_input_card"),

    /** No limit, Nodeworks' Parallel on. */
    ON(2, "on");

    /** The mode a click goes to, or the one a right click goes back to. */
    fun next(back: Boolean = false, canBeOff: Boolean = true): ParallelMode {
        val next = entries[(ordinal + (if (back) entries.size - 1 else 1)) % entries.size]
        return if (next == OFF && !canBeOff) next.next(back) else next
    }

    companion object {
        fun byId(id: Int): ParallelMode? = entries.firstOrNull { it.id == id }

        /**
         * The mode of Nodeworks' saved [parallel] switch and Advanced Nodes' own [key],
         * empty in a save from before there were three modes. The switch decides off, so
         * such a save, and a Handler moved over from Nodeworks, keeps its setting.
         */
        fun of(parallel: Boolean, key: String): ParallelMode = when {
            !parallel -> OFF
            key == PER_INPUT_CARD.key -> PER_INPUT_CARD
            else -> ON
        }
    }
}
