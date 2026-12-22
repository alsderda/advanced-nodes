package alsderda.advancednodes.migration

/**
 * What the Advanced Upgrade does, free of Minecraft so it can be tested. The world side
 * is [BlockUpgrade].
 *
 * Legacy tagged storage also uses this upgrade automatically on load.
 * The block's saved data moves over unchanged, the Advanced blocks read the same keys.
 */
object MigrationRules {

    /** The kinds of block the Upgrade works on. */
    enum class Target { MULTI_PROCESSING_HANDLER, PROCESSING_STORAGE, INSTRUCTION_STORAGE, INVENTORY_TERMINAL, NODE, BROADCAST_ANTENNA }

    /** What a Nodeworks block id upgrades to, null for any other block (including blocks
     *  that are Advanced already). */
    fun targetFor(blockId: String): Target? = when (blockId) {
        "nodeworks:multi_processing_handler" -> Target.MULTI_PROCESSING_HANDLER
        "nodeworks:processing_storage" -> Target.PROCESSING_STORAGE
        "nodeworks:instruction_storage" -> Target.INSTRUCTION_STORAGE
        "nodeworks:inventory_terminal" -> Target.INVENTORY_TERMINAL
        "nodeworks:node" -> Target.NODE
        "nodeworks:broadcast_antenna" -> Target.BROADCAST_ANTENNA
        else -> null
    }

    /**
     * Whether a set in an upgraded storage becomes an Advanced Processing Set: an ordinary
     * set that carries a tag from an earlier fork build, which only an Advanced set's tag
     * index reads. Every other set stays as it is, Advanced storage holds both kinds.
     */
    fun upgradesSet(isOrdinarySet: Boolean, legacyTag: String): Boolean = isOrdinarySet && legacyTag.isNotEmpty()

    /** The slots of a storage to turn into Advanced sets, given each slot's kind and tag. */
    fun setsToUpgrade(slots: List<Pair<Boolean, String>>): List<Int> =
        slots.indices.filter { upgradesSet(slots[it].first, slots[it].second) }
}
