package alsderda.advancednodes.config

import alsderda.advancednodes.card.CraftingCardSettings
import alsderda.advancednodes.craft.BufferTier
import alsderda.advancednodes.stock.StockRules
import alsderda.advancednodes.tool.ToolEnchantments
import damien.nodeworks.card.TransferCard
import damien.nodeworks.script.ServerPolicy
import damien.nodeworks.script.ServerSafetySettings
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.neoforged.fml.event.config.ModConfigEvent
import net.neoforged.neoforge.common.ModConfigSpec
import kotlin.properties.ReadOnlyProperty

/** `config/advanced_nodes-server.toml`, which clients get from the server: what a modpack can change about our items
 *  and blocks, and the limits our patches add to [ServerSafetySettings], which Nodeworks' own config doesn't have. */
object AnServerConfig {
    private val defaults = ServerSafetySettings.Defaults
    private val builder = ModConfigSpec.Builder()

    private val storageCheckInterval = builder
        .comment(
            " How often, in ticks, a network that is in use reads all its storage again. 20",
            " ticks is one second. Stock counts, automatic crafts and monitors decide from",
            " what was read last. Nodeworks' own moves count at once, this is how late changes",
            " by players, hoppers and other mods are noticed. The work is spread over the",
            " interval, and storage too big for that takes longer.",
        )
        .defineInRange("storageCheckIntervalTicks", defaults.storageCheckIntervalTicks, 1, 1200)

    private val storageCheckIntervalTerminalOpen = builder
        .comment(
            " The same for a network a player has a terminal open on, so the numbers on",
            " screen keep up. 0 means no faster than storageCheckIntervalTicks.",
        )
        .defineInRange("storageCheckIntervalTerminalOpenTicks", defaults.storageCheckIntervalTerminalOpenTicks, 0, 1200)

    val refusedItemRetry: ModConfigSpec.IntValue = builder
        .comment(
            " The longest a Transfer Card waits, in ticks, before it offers its block an item",
            " the block has kept refusing. 600 ticks is 30 seconds. This is how late it can",
            " notice a new drawer for such an item. Lower values cost more time when a rule",
            " matches many items the block never takes. 0 offers everything on each run.",
        )
        .defineInRange("refusedItemRetryTicks", defaults.refusedItemRetryTicks, 0, 72_000)

    private val transferCardSearch = builder
        .comment(
            " Microseconds a tick one Transfer Card may spend looking for items its block takes.",
            " 1000 is one millisecond. A card that isn't through goes on in the next tick, so",
            " with a lower value it takes longer to find something among a great many items.",
            " Moving what it found isn't counted, maxItemMoveMsPerTickPerNetwork in the",
            " Nodeworks server config limits that.",
        )
        .defineInRange("transferCardSearchMicrosPerTick", defaults.transferCardSearchMicrosPerTick, 10, 50_000)

    val microStar = section("microStarStorage", ::MicroStar)
    val transferCard = section("transferCard", ::Transfers)
    val advancedTransferCard = section("advancedTransferCard", ::Transfers)
    val craftingCard = section("craftingCard", ::Recipes)
    val advancedCraftingCard = section("advancedCraftingCard", ::LabelledRecipes)
    val advancedHandler = section("advancedHandler", ::Handler)
    val buildingTools = section("buildingTools", ::Tools)
    val autocrafting = section("autocrafting", ::Crafting)
    val craftingBuffers = section(
        "craftingBuffers", ::Buffers,
        " The Crafting Buffers there are. Each one that is on is made from the one before it that",
        " is on, holds more items and generates more heat. The first one goes by a normal Crafting",
        " Buffer. One that is already in a world when you turn it off keeps working, but as the",
        " one before it. Changes need a restart.",
    )
    val stockManager = section("stockManager", ::Stock)

    val SPEC: ModConfigSpec = builder.build()

    class MicroStar internal constructor(b: ModConfigSpec.Builder) {
        val startingSlots by b.number("startingSlots", 4, 1..MAX_STAR_SLOTS, " Slots a new storage has.")

        val maxSlots by b.number(
            "maxSlots", 256, 1..MAX_STAR_SLOTS,
            " The most slots a storage can have.",
            " Careful when you lower this in an existing world: a storage that has more keeps",
            " everything in it, but takes no new types until a slot is free. It remembers",
            " what was put in for its slots, so they come back when you raise this again.",
        )

        private val slotItemId by b.comment(" The item that adds slots. It is used up. Nether Stars do it if the item doesn't exist.")
            .define("slotItem", "minecraft:nether_star", ::isId).now()

        val slotsPerItem by b.number("slotsPerSlotItem", 1, 1..MAX_STAR_SLOTS, " How many slots one of them adds.")
        val slotsPerFluid by b.number("slotsPerFluid", 4, 1..MAX_STAR_SLOTS, " Slots each kind of fluid takes. Each kind of item takes one.")

        val allow64Bit by b.flag(
            "allow64Bit", true,
            " Whether a storage can be set to the 64-bit limit, about 9 quintillion of each item",
            " instead of about 2 billion. A storage that is already set to it stays that way.",
        )
        val slotFactor64Bit by b.number("slotFactor64Bit", 16, 1..MAX_STAR_SLOTS, " With the 64-bit limit, everything takes this many times the slots.")

        val allowPull by b.flag("allowPull", true, " Whether a storage can take what is on its list out of the network's other storage.")

        val needsEnergy by b.flag("needsEnergy", true, " Whether a storage needs FE to run. Without it, the energy settings below do nothing.")
        val energyAtOne by b.amount(
            "energyPerTickAt1Item", 5L,
            " FE per tick for a storage with one item in it. The cost goes up evenly from here to",
            " the next two values, a bit with every doubling of the largest amount in it.",
        )
        val energyAt32Bit by b.amount("energyPerTickAt32Bit", 50_000L, " FE per tick with about 2 billion of one item.")
        val energyAt64Bit by b.amount("energyPerTickAt64Bit", 50_000_000L, " FE per tick with about 9 quintillion of one item.")
        val bufferTicks by b.number("energyBufferTicks", 1000, 1..72_000, " How many ticks the FE last that fit in.")
        val restartTicks by b.number(
            "energyRestartTicks", 100, 1..72_000,
            " A storage that ran out of FE starts again when it has enough for this many ticks,",
            " or when it is full.",
        )

        /** The Nether Star also when the item isn't there. */
        val slotItem: Item get() = Identifier.tryParse(slotItemId)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) } ?: Items.NETHER_STAR
    }

    class Transfers internal constructor(b: ModConfigSpec.Builder) {
        val itemsPerRun by b.number(
            "itemsPerRun", 0, 0..Int.MAX_VALUE,
            " The most items one card moves per run. 0 uses maxItemsPerPresetRun of the Nodeworks",
            " server config, which also applies to importers and stockers.",
        )
        val fluidPerRun by b.number("fluidPerRun", Int.MAX_VALUE, 1..Int.MAX_VALUE, " The most fluid one card moves per run, in mB.")
        val minInterval by b.number(
            "minIntervalTicks", 1, 1..TransferCard.MAX_TICK_INTERVAL,
            " The shortest time between two runs a player can set, in ticks. Cards that are set",
            " to less run this often.",
        )
    }

    class Recipes internal constructor(b: ModConfigSpec.Builder) {
        val maxRecipes by b.maxRecipes()
    }

    class LabelledRecipes internal constructor(b: ModConfigSpec.Builder) {
        val maxRecipes by b.maxRecipes()
        val maxByLabel by b.maxByLabel()
    }

    class Handler internal constructor(b: ModConfigSpec.Builder) {
        val maxByLabel by b.maxByLabel()
    }

    class Tools internal constructor(b: ModConfigSpec.Builder) {
        val slots by b.number("slots", 9, 1..ToolEnchantments.MAX_SLOTS, " Block slots of the building tools.")
        val slotsPerLevel by b.number(
            "slotsPerCapacityLevel", 3, 0..ToolEnchantments.MAX_SLOTS,
            " Block slots each level of the Slot Capacity enchantment adds. A tool has",
            " ${ToolEnchantments.MAX_SLOTS} at most, whatever is set here.",
        )
        val maxLevel by b.number("maxCapacityLevel", 9, 0..255, " The highest level of Slot Capacity that adds slots.")
        val pickupTicks by b.number(
            "pickupTicksPerBlock", 5, 1..200,
            " How many ticks each block takes that a tool with the Pickup enchantment breaks. 20",
            " ticks is one second. 1 breaks a block every tick, 2 is the same as 3.",
        )
        val allowInstant by b.flag("allowInstantPlacing", true, " Whether players can turn on instant placing.")
        val deniedBlocks: List<String> by b
            .comment(
                " Blocks the Advanced Building Tool can't place, by id or by tag, such as",
                " [\"minecraft:beacon\", \"#c:ores\"].",
            )
            .defineListAllowEmpty("deniedBlocks", emptyList<String>(), { "" }) { block: Any? -> block is String && isId(block.removePrefix("#")) }.now()
    }

    class Crafting internal constructor(b: ModConfigSpec.Builder) {
        val maxDepth by b.number(
            "maxRecipeDepth", defaults.maxCraftDepth, 1..100,
            " How many recipes in a row a craft can need, each making an ingredient of the one",
            " before. What is even further down has to be in storage.",
        )
        val maxSteps by b.number(
            "maxPlanSteps", defaults.maxCraftPlanSteps, 3_000..1_000_000,
            " A craft that takes more steps than this to plan is refused. Every ingredient of every",
            " recipe is a step. The server stands still while it plans, so with a very high value",
            " one large craft can cause a lag spike.",
        )
    }

    class Buffers internal constructor(b: ModConfigSpec.Builder) {
        private val tiers = BufferTier.entries.associateWith { b.worldRestart().define(it.name.lowercase(), it.byDefault) }

        // At most 100, so that a CPU full of the highest tier still fits in a Long.
        val capacityMultiplier by b.worldRestart()
            .comment(" How many times as many items each one holds as the one before it. Can be a decimal, such as 1.5.")
            .defineInRange("capacityMultiplier", 2.0, 1.0, 100.0).now()
        val extraHeat by b.worldRestart().number("extraHeatPerTier", 1, 0..100, " How much more heat each one generates than the one before it.")

        fun has(tier: BufferTier): Boolean = tiers.getValue(tier).let { if (SPEC.isLoaded) it.get() else tier.byDefault }
    }

    class Stock internal constructor(b: ModConfigSpec.Builder) {
        val maxKeep by b.number("maxKeep", 1_000_000_000, 1..Int.MAX_VALUE, " The highest number for Keep. In buckets for fluids.")
        val maxBatch by b.number("maxBatch", 1_000_000_000, 1..Int.MAX_VALUE, " The highest number for Batch. In buckets for fluids.")
        val maxCpus by b.number("maxCpus", 64, 1..1024, " The most crafts one Stock Manager can be set to run at the same time.")
        val maxGroups by b.number(
            "maxGroups", 64, 1..StockRules.MAX_GROUPS,
            " The most groups one Stock Manager can have. Groups that are already there stay.",
        )
        val maxItems by b.number(
            "maxItemsPerGroup", 128, 1..StockRules.MAX_ITEMS,
            " The most items one group can have. Items that are already in a group stay.",
        )
    }

    /** [settings] with the values of this config. Nodeworks may load its config first, then they are still the defaults
     *  and [onConfigEvent] fills them in. */
    @JvmStatic
    fun applyTo(settings: ServerSafetySettings): ServerSafetySettings =
        if (!SPEC.isLoaded) settings
        else settings.copy(
            storageCheckIntervalTicks = storageCheckInterval.get(),
            storageCheckIntervalTerminalOpenTicks = storageCheckIntervalTerminalOpen.get(),
            refusedItemRetryTicks = refusedItemRetry.get(),
            transferCardSearchMicrosPerTick = transferCardSearch.get(),
            transferCardItemsPerRun = transferCard.itemsPerRun,
            transferCardFluidPerRun = transferCard.fluidPerRun,
            transferCardMinIntervalTicks = transferCard.minInterval,
            maxCraftDepth = autocrafting.maxDepth,
            maxCraftPlanSteps = autocrafting.maxSteps,
        )

    @Volatile
    var revision = 0L
        private set

    fun onConfigEvent(event: ModConfigEvent) {
        if (event is ModConfigEvent.Unloading || event.config.spec !== SPEC) return
        ServerPolicy.update(applyTo(ServerPolicy.current))
        revision++
    }

    private const val MAX_STAR_SLOTS = 4096

    /** Null when the file doesn't have the value yet. */
    private fun isId(value: Any?) = value is String && Identifier.tryParse(value) != null

    private fun <T> section(name: String, define: (ModConfigSpec.Builder) -> T, vararg comment: String): T {
        if (comment.isNotEmpty()) builder.comment(*comment)
        builder.push(name)
        return define(builder).also { builder.pop() }
    }

    private fun ModConfigSpec.Builder.number(name: String, default: Int, range: IntRange, vararg comment: String) =
        comment(*comment).defineInRange(name, default, range.first, range.last).now()

    private fun ModConfigSpec.Builder.amount(name: String, default: Long, vararg comment: String) =
        comment(*comment).defineInRange(name, default, 1L, 1_000_000_000_000L).now()

    private fun ModConfigSpec.Builder.flag(name: String, default: Boolean, vararg comment: String) = comment(*comment).define(name, default).now()

    private fun ModConfigSpec.Builder.maxRecipes() = number(
        "maxRecipes", 64, 1..CraftingCardSettings.MAX_RECIPES,
        " The most recipes one card can have. A card that has more keeps them, but only the",
        " first ones work.",
    )

    private fun ModConfigSpec.Builder.maxByLabel() = number(
        "maxRecipesByLabel", 0, 0..100_000,
        " The most recipes it takes by their labels, the first ones by name. 0 means all of them.",
    )

    /** The value, or its default while no world is loaded, as in the main menu or a test. */
    private fun <T : Any> ModConfigSpec.ConfigValue<out T>.now() = ReadOnlyProperty<Any?, T> { _, _ -> if (SPEC.isLoaded) get() else default }
}
