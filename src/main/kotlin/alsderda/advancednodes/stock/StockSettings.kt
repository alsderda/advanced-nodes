package alsderda.advancednodes.stock

import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.craft.CraftTarget
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import damien.nodeworks.network.ChannelFilter

/** Items and fluids kept in stock with one set of numbers. */
data class StockGroup(
    val id: Int,
    val name: String,
    val enabled: Boolean = true,
    /** How many of each item to keep, or buckets of each fluid. */
    val stock: Int = 64,
    /** How many to craft at a time when there are fewer. */
    val batch: Int = 16,
    val items: List<CraftTarget> = emptyList(),
) {
    fun sane() = copy(
        name = name.filter { it >= ' ' }.trim().take(StockRules.MAX_NAME),
        stock = stock.coerceIn(1, AnServerConfig.stockManager.maxKeep),
        batch = batch.coerceIn(1, AnServerConfig.stockManager.maxBatch),
        items = items.distinct().take(StockRules.MAX_ITEMS),
    )

    companion object {
        val CODEC: Codec<StockGroup> = RecordCodecBuilder.create { i ->
            i.group(
                Codec.INT.fieldOf("id").forGetter(StockGroup::id),
                Codec.STRING.optionalFieldOf("name", "").forGetter(StockGroup::name),
                Codec.BOOL.optionalFieldOf("enabled", true).forGetter(StockGroup::enabled),
                Codec.INT.optionalFieldOf("stock", 64).forGetter(StockGroup::stock),
                Codec.INT.optionalFieldOf("batch", 16).forGetter(StockGroup::batch),
                CraftTarget.CODEC.listOf().optionalFieldOf("items", emptyList()).forGetter(StockGroup::items),
            ).apply(i, ::StockGroup)
        }
    }
}

/** Everything a player sets on a Stock Manager. An item is in one group at most. Only what is behind the
 *  Storage Cards of [channel] counts as stock, and crafts are delivered there. */
data class StockSettings(val groups: List<StockGroup> = emptyList(), val maxCpus: Int = 1, val channel: ChannelFilter = ChannelFilter.All) {

    fun group(id: Int): StockGroup? = groups.firstOrNull { it.id == id }
    fun groupOf(item: CraftTarget): StockGroup? = groups.firstOrNull { item in it.items }

    /** With a new empty group called [name] at the end, or unchanged when there is no room for one. */
    fun withNewGroup(name: String): StockSettings {
        if (groups.size >= AnServerConfig.stockManager.maxGroups) return this
        return copy(groups = groups + StockGroup((groups.maxOfOrNull { it.id } ?: 0) + 1, name).sane())
    }

    fun without(id: Int) = copy(groups = groups.filter { it.id != id })

    fun edit(id: Int, change: (StockGroup) -> StockGroup) = copy(groups = groups.map { if (it.id == id) change(it).copy(id = id).sane() else it })

    fun withItem(id: Int, item: CraftTarget): StockSettings =
        if (groupOf(item) != null || (group(id)?.items?.size ?: return this) >= AnServerConfig.stockManager.maxItems) this
        else edit(id) { it.copy(items = it.items + item) }

    companion object {
        val CODEC: Codec<StockSettings> = RecordCodecBuilder.create { i ->
            i.group(
                StockGroup.CODEC.listOf().optionalFieldOf("groups", emptyList()).forGetter(StockSettings::groups),
                Codec.INT.optionalFieldOf("max_cpus", 1).forGetter(StockSettings::maxCpus),
                Codec.INT.optionalFieldOf("channel", ChannelFilter.All.toNbtInt()).forGetter { it.channel.toNbtInt() },
            ).apply(i) { groups, cpus, channel ->
                StockSettings(groups.map { it.sane() }.distinctBy { it.id }.take(StockRules.MAX_GROUPS), cpus.coerceIn(1, AnServerConfig.stockManager.maxCpus), ChannelFilter.fromNbtInt(channel))
            }
        }
    }
}
