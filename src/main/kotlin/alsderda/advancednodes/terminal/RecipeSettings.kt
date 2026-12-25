package alsderda.advancednodes.terminal

/** What a saved recipe takes besides exactly the items it shows, as in Nodeworks' own recipe editors. */
data class RecipeSettings(val substitutions: Boolean, val metadataAny: Boolean = false) {
    companion object {
        /** What a new Instruction Set starts with. */
        val CRAFTING = RecipeSettings(substitutions = true)
        /** What a new Processing Set starts with. */
        val PROCESSING = RecipeSettings(substitutions = false)
    }
}
