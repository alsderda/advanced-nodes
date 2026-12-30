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

    private val display = builder.push("buildingToolDisplay").comment("Show the blocks of a building tool above the hotbar while scrolling through them.").define("enabled", true)
    private val displayBottom = builder.comment("How far above the bottom of the screen they are.").defineInRange("distanceFromBottom", 82, 0, 4096)
    private val displayRight = builder.comment("How far right of the middle they are, or left with a number below 0.").defineInRange("offsetFromCenter", 0, -4096, 4096)

    val SPEC: ModConfigSpec = builder.pop().build()

    val showsToolBlocks: Boolean get() = display.get()
    val toolBlocksBottom: Int get() = displayBottom.get()
    val toolBlocksRight: Int get() = displayRight.get()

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
