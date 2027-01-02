package alsderda.advancednodes.handler

/**
 * When machines get more of an order that is larger than what fits in them, see
 * [alsderda.advancednodes.policy.Refill]. [id] is the wire value and [key] the saved one,
 * neither may change.
 */
enum class RefillMode(val id: Int, val key: String) {
    /** Once everything they were given is done, as Nodeworks does. */
    EMPTY(0, "empty"),

    /** Once half of it is. */
    HALF(1, "half"),

    /** As soon as there is room. */
    CONTINUOUS(2, "continuous");

    /** The mode a click goes to, or the one a right click goes back to. */
    fun next(back: Boolean = false): RefillMode = entries[(ordinal + (if (back) entries.size - 1 else 1)) % entries.size]

    companion object {
        fun byId(id: Int): RefillMode? = entries.firstOrNull { it.id == id }

        fun byKey(key: String): RefillMode = entries.firstOrNull { it.key == key } ?: EMPTY
    }
}
