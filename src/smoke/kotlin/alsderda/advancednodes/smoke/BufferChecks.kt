package alsderda.advancednodes.smoke

import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.craft.BufferTier
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.smoke.LiveNetwork.Companion.LOG
import alsderda.advancednodes.smoke.SmokeScenarios.check
import com.mojang.serialization.JsonOps
import damien.nodeworks.block.CraftingStorageBlock
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.script.CraftingHelper
import net.minecraft.core.BlockPos
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.Recipe
import net.minecraft.world.item.crafting.RecipeType
import net.neoforged.neoforge.common.ModConfigSpec

/** The Crafting Buffer of each [BufferTier]: its recipe, and in the Crafting CPU of a running network. */
internal object BufferChecks {
    private val MATERIALS = listOf(Items.COPPER_BLOCK, Items.IRON_BLOCK, Items.GOLD_BLOCK, Items.DIAMOND_BLOCK, Items.EMERALD_BLOCK, Items.NETHERITE_BLOCK)

    /** As after a restart with just [tiers] turned on. */
    private fun with(server: MinecraftServer, tiers: Collection<BufferTier>, multiplier: Number = 2.0, heat: Int = 1, body: () -> Unit) {
        fun restart() {
            AnServerConfig.SPEC.resetCaches(ModConfigSpec.RestartType.WORLD)
            server.recipeManager.finalizeRecipeLoading(server.worldData.enabledFeatures())
        }
        fun value(name: String) = AnServerConfig.SPEC.values.get<ModConfigSpec.ConfigValue<Any>>("craftingBuffers.$name")
        val values = BufferTier.entries.associate { value(it.name.lowercase()) to (it in tiers) } +
            mapOf(value("capacityMultiplier") to multiplier, value("extraHeatPerTier") to heat)
        try {
            for ((value, to) in values) value.set(to)
            restart()
            body()
        } finally {
            for (value in values.keys) value.set(value.default)
            restart()
        }
    }

    private fun item(tier: BufferTier?) = (tier?.let(AnBlocks.CRAFTING_BUFFERS::getValue) ?: ModBlocks.CRAFTING_STORAGE).asItem()

    private fun made(server: MinecraftServer, level: ServerLevel, tier: BufferTier, from: BufferTier?): Boolean {
        val grid = CraftingInput.of(3, 3, List(9) { ItemStack(if (it == 4) item(from) else MATERIALS[tier.ordinal]) })
        return server.recipeManager.getRecipeFor(RecipeType.CRAFTING, grid, level).map { it.value().assemble(grid).let { made -> made.item === item(tier) && made.count == 1 } }.orElse(false)
    }

    /** Each tier that is on is made from the one before it that is on, and from nothing else. */
    private fun recipes(server: MinecraftServer, level: ServerLevel, tiers: List<BufferTier>) {
        for (tier in BufferTier.entries) {
            val from = (listOf(null) + BufferTier.entries).filter { made(server, level, tier, it) }
            val expected = if (tier in tiers) listOf(tiers.lastOrNull { it < tier }) else emptyList()
            check("with $tiers, $tier is made from $expected", from == expected) { from }
        }
    }

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val byDefault = BufferTier.entries - BufferTier.COPPER
        check("every tier but Copper is on by default", BufferTier.entries.filter { it.enabled } == byDefault)
        recipes(server, level, byDefault)
        val iron = server.recipeManager.recipeMap().values().single { it.id().identifier().toString() == "advanced_nodes:iron_crafting_buffer" }
        val ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE)
        val encoded = Recipe.CODEC.encodeStart(ops, iron.value())
        check("the Iron upgrade can be saved with the normal buffer as its ingredient", encoded.result().orElse(null)?.asJsonObject
            ?.getAsJsonObject("key")?.get("B")?.asString == "nodeworks:crafting_storage") { encoded }
        with(server, BufferTier.entries) {
            recipes(server, level, BufferTier.entries)
            check("with every tier each doubles", BufferTier.entries.map { it.capacity(512) } == listOf(1024L, 2048L, 4096L, 8192L, 16384L, 32768L)) { BufferTier.entries.map { it.capacity(512) } }
            check("with every tier each makes one more heat", BufferTier.entries.map { it.extraHeat } == listOf(1, 2, 3, 4, 5, 6)) { BufferTier.entries.map { it.extraHeat } }
        }
        val some = listOf(BufferTier.IRON, BufferTier.NETHERITE)
        with(server, some) {
            recipes(server, level, some)
            check("a tier that is off holds as much as the one before it", BufferTier.entries.map { it.capacity(512) } == listOf(512L, 1024L, 1024L, 1024L, 1024L, 2048L)) { BufferTier.entries.map { it.capacity(512) } }
        }
        with(server, some, multiplier = 3, heat = 0) {
            check("the config sets how much more each tier holds and its heat", BufferTier.entries.map { it.capacity(512) to it.extraHeat } ==
                listOf(512L to 0, 1536L to 0, 1536L to 0, 1536L to 0, 1536L to 0, 4608L to 0)) { BufferTier.entries.map { it.capacity(512) to it.extraHeat } }
        }
        for ((multiplier, holds) in listOf(1.5 to listOf(768L, 1152L, 1728L, 2592L, 3888L, 5832L), 2.1 to listOf(1075L, 2258L, 4742L, 9957L, 20911L, 43912L))) {
            with(server, BufferTier.entries, multiplier = multiplier) {
                check("the multiplier can be $multiplier", BufferTier.entries.map { it.capacity(512) } == holds) { BufferTier.entries.map { it.capacity(512) } }
            }
        }
        with(server, BufferTier.entries, multiplier = 100, heat = 5) {
            check("the largest multiplier fits", BufferTier.NETHERITE.capacity(512) == 512_000_000_000_000L && BufferTier.NETHERITE.extraHeat == 30) { BufferTier.NETHERITE.capacity(512) }
        }
        with(server, emptyList()) { recipes(server, level, emptyList()) }
        recipes(server, level, byDefault)

        val net = LiveNetwork(server, level, origin)
        net.build()
        net.run(5)
        val core = origin.east(4)
        val buffer = origin.east(5)
        fun cpu() = level.getBlockEntity(core) as CraftingCoreBlockEntity
        val items = cpu().bufferCapacity
        val types = cpu().bufferTypesCapacity
        val heat = cpu().heatGenerated
        check("the normal buffer adds 512 items", items == 256L + 512L) { items }
        for ((tier, times) in byDefault.zip(listOf(2, 4, 8, 16, 32))) {
            val more = byDefault.indexOf(tier) + 1
            SmokeScenarios.place(level, buffer, AnBlocks.CRAFTING_BUFFERS.getValue(tier).defaultBlockState())
            net.run(5)
            check("a $tier buffer holds $times times as many items", cpu().isFormed && cpu().bufferCapacity == 256L + 512L * times) { cpu().bufferCapacity }
            check("a $tier buffer has the slots of a normal one and $more more heat", cpu().bufferTypesCapacity == types && cpu().heatGenerated == heat + more) {
                "${cpu().bufferTypesCapacity} ${cpu().heatGenerated}"
            }
            check("a $tier buffer lights up", level.getBlockState(buffer).getValue(CraftingStorageBlock.FORMED))
            net.storage.clearContent()
            net.storage.setItem(0, ItemStack(LOG, 1))
            net.recount()
            val craft = CraftingHelper.submit("minecraft:oak_planks", 4, level, NetworkDiscovery.discoverNetwork(level, origin))
            check("a CPU with a $tier buffer crafts", craft.result != null) { craft.reason }
            net.runUntil(3000) { cpu().scheduler.isIdle && !cpu().isCrafting }
            net.reload(buffer)
            net.run(5)
            check("a $tier buffer is kept over a reload", level.getBlockEntity(buffer)?.type === AnBlockEntities.CRAFTING_BUFFER &&
                cpu().bufferCapacity == 256L + 512L * times) { cpu().bufferCapacity }
        }
        net.clear()
    }
}
