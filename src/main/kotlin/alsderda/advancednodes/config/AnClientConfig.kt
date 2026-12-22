package alsderda.advancednodes.config

import alsderda.advancednodes.stock.StockState
import net.neoforged.neoforge.common.ModConfigSpec

/** `config/advanced_nodes-client.toml`: what a player last chose in the Stock Manager. */
object AnClientConfig {
    private const val ALL = "ALL"
    private val builder = ModConfigSpec.Builder()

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

    private fun <T : Any> keep(value: ModConfigSpec.ConfigValue<T>, to: T) {
        value.set(to)
        value.save()
    }
}
