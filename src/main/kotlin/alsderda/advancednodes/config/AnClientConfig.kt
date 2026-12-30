package alsderda.advancednodes.config

import alsderda.advancednodes.stock.StockState
import alsderda.advancednodes.terminal.RecipeSettings
import net.neoforged.neoforge.common.ModConfigSpec

/** `config/advanced_nodes-client.toml`: what each player chooses for themselves. */
object AnClientConfig {
    private const val ALL = "ALL"
    private val builder = ModConfigSpec.Builder()

    private val crafting = RecipeValues("crafting", "Instruction Sets", RecipeSettings.CRAFTING)
    private val processing = RecipeValues("processing", "Processing Sets", RecipeSettings.PROCESSING)
    private val sortByStatus = builder.comment("Sort the items of a stock group by status instead of by name.").define("stockSortByStatus", false)
    private val filter = builder.comment("The only status to show in a stock group, or ALL.")
        .defineInList("stockFilter", ALL, listOf(ALL) + StockState.entries.map { it.name })
    private val searchGroups = builder.comment("Search the stock groups along with the terminal.").define("stockSearchGroups", false)

    val SPEC: ModConfigSpec = builder.build()

    var stockByStatus: Boolean
        get() = sortByStatus.get()
        set(to) = keep(sortByStatus, to)

    var stockFilter: StockState?
        get() = StockState.entries.firstOrNull { it.name == filter.get() }
        set(to) = keep(filter, to?.name ?: ALL)

    var stockSearchGroups: Boolean
        get() = searchGroups.get()
        set(to) = keep(searchGroups, to)

    /** What the Advanced Terminal saves the next Instruction Set with. */
    var craftingSettings: RecipeSettings
        get() = crafting.get()
        set(to) = crafting.set(to)

    /** What the Advanced Terminal saves the next Processing Set with. */
    var processingSettings: RecipeSettings
        get() = processing.get()
        set(to) = processing.set(to)

    private class RecipeValues(name: String, sets: String, default: RecipeSettings) {
        private val substitutions = builder.comment("Save new $sets with substitutions.").define("${name}Substitutions", default.substitutions)
        private val metadataAny = builder.comment("Save new $sets so that they take items with any metadata.").define("${name}AnyMetadata", default.metadataAny)

        fun get() = RecipeSettings(substitutions.get(), metadataAny.get())

        fun set(to: RecipeSettings) {
            keep(substitutions, to.substitutions)
            keep(metadataAny, to.metadataAny)
        }
    }

    private fun <T : Any> keep(value: ModConfigSpec.ConfigValue<T>, to: T) {
        value.set(to)
        value.save()
    }
}
