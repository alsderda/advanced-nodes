package alsderda.advancednodes.smoke

import alsderda.advancednodes.item.OldSets
import alsderda.advancednodes.smoke.LiveNetwork.Companion.LOG
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.entity.ExportChestBlockEntity
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.script.CraftingRecipeCache
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.RecipeIngredient
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.RecipeType
import java.lang.ref.WeakReference

/** What the Nodeworks patches change and only a running game can show. */
internal object NodeworksChecks {

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        oldSets(level)
        val net = LiveNetwork(server, level, origin)
        net.build(cpu = false)
        recipeCache(net)
        exportChest(net)
        net.clear()
    }

    /** Sets that don't say whether they are Metadata: Exact or Any, see [OldSets]. */
    private fun oldSets(level: ServerLevel) {
        fun set(substitutions: Boolean, any: Boolean, old: Boolean) = ItemStack(ModItems.PROCESSING_SET).also {
            ProcessingSet.setRecipe(
                it, "", listOf(RecipeIngredient(ItemStack(Items.RAW_IRON), 1)), listOf(RecipeIngredient(ItemStack(Items.IRON_INGOT), 1)),
                0, fuzzy = substitutions, registryAccess = level.registryAccess(), metadataAny = any,
            )
            if (old) CustomData.update(DataComponents.CUSTOM_DATA, it) { tag -> tag.remove("metadataAny") }
        }
        check("a new Processing Set is Exact", !ProcessingSet.isMetadataAny(ItemStack(ModItems.PROCESSING_SET)))
        for (substitutions in listOf(false, true)) for (any in listOf(false, true)) {
            check("a set keeps Metadata: ${if (any) "Any" else "Exact"}, substitutions $substitutions", ProcessingSet.isMetadataAny(set(substitutions, any, old = false)) == any)
        }
        check("a new world has no old sets", !OldSets.inWorld)
        check("where the setting existed, a set stays Exact", listOf(false, true).none { ProcessingSet.isMetadataAny(set(substitutions = it, any = false, old = true)) })
        OldSets.inWorld = true
        check("in a world from Nodeworks alone, an old set with substitutions is Any", ProcessingSet.isMetadataAny(set(substitutions = true, any = false, old = true)))
        check("one without substitutions is Exact", !ProcessingSet.isMetadataAny(set(substitutions = false, any = false, old = true)))
        check("and so is a new one", !ProcessingSet.isMetadataAny(set(substitutions = true, any = false, old = false)) && !ProcessingSet.isMetadataAny(ItemStack(ModItems.PROCESSING_SET)))
        OldSets.inWorld = false
    }

    @Suppress("UNCHECKED_CAST")
    private fun recipeCache(net: LiveNetwork) {
        val level = net.level
        fun grid(vararg items: Item) = List(9) { i -> items.getOrNull(i)?.let { ItemStack(it) } ?: ItemStack.EMPTY }
        fun real(grid: List<ItemStack>) = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(3, 3, grid), level).orElse(null)
        val logs = grid(LOG)
        val nothing = grid(Items.DIAMOND, Items.DIRT)

        CraftingRecipeCache.clear()
        val found = CraftingRecipeCache.find(level, logs)
        check("the cache finds the recipe", found != null && found === real(logs)) { found?.id() }
        check("and the same one again", CraftingRecipeCache.find(level, logs) === found)
        check("another grid isn't mixed up with it", CraftingRecipeCache.find(level, grid(Items.BIRCH_LOG)).let { it != null && it.id() != found?.id() })
        check("a grid without a recipe has none, also when remembered", List(2) { CraftingRecipeCache.find(level, nothing) }.all { it == null })

        // A wrong answer planted in its memory shows when that is used and when not.
        val type = CraftingRecipeCache::class.java
        val entries = type.getDeclaredField("entries").apply { isAccessible = true }.get(CraftingRecipeCache) as MutableMap<Any, Any>
        val owner = type.getDeclaredField("owner").apply { isAccessible = true }
        val entry = Class.forName("${type.name}\$Entry").declaredConstructors.first { it.parameterCount == 2 }.apply { isAccessible = true }
        fun plantMiss() {
            CraftingRecipeCache.clear()
            CraftingRecipeCache.find(level, logs)
            entries[entries.keys.single()] = entry.newInstance(null, level.gameTime)
        }
        plantMiss()
        net.run(90)
        check("a miss is remembered", CraftingRecipeCache.find(level, logs) == null)
        net.run(15)
        check("but only for a while", CraftingRecipeCache.find(level, logs) === found)
        plantMiss()
        owner.set(CraftingRecipeCache, WeakReference(Any()))
        check("reloaded recipes are looked up anew", CraftingRecipeCache.find(level, logs) === found)
        plantMiss()
        CraftingRecipeCache.clear()
        check("clearing forgets everything", entries.isEmpty() && CraftingRecipeCache.find(level, logs) === found)
    }

    private fun exportChest(net: LiveNetwork) {
        val level = net.level
        SmokeScenarios.place(level, net.freePos, ModBlocks.EXPORT_CHEST.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val chest = level.getBlockEntity(net.freePos) as ExportChestBlockEntity
        chest.tickInterval = 1
        val scanned = ExportChestBlockEntity::class.java.getDeclaredField("lastLiveScan").apply { isAccessible = true }
        fun cache() = NetworkInventoryCache.existing(NetworkDiscovery.discoverNetwork(level, net.freePos).networkId)
        fun state() = "${chest.count(Items.COBBLESTONE)} cobblestone, ${chest.count(Items.DIRT)} dirt, ${net.storage.count(Items.COBBLESTONE)} and ${net.storage.count(Items.DIRT)} in storage"
        fun empty() {
            chest.clearContent()
            net.storage.clearContent()
        }

        for (cached in listOf(false, true)) {
            val with = if (cached) "with an inventory cache" else "without an inventory cache"
            if (cached) NetworkInventoryCache.getOrCreate(level, net.freePos)
            check("the network runs $with", (cache() != null) == cached)
            empty()
            chest.filterRules = listOf("minecraft:cobblestone")
            net.storage.setItem(0, ItemStack(Items.DIRT, 64))
            // Long enough to be idle, and past the longest wait between scans.
            net.run(300)
            check("an idle Export Chest takes nothing $with", chest.isEmpty, ::state)
            net.storage.setItem(1, ItemStack(Items.COBBLESTONE, 32))
            check("it takes what arrives later $with", net.runUntil(120) { chest.count(Items.COBBLESTONE) == 32 }, ::state)

            // Not scanning is what the cache is for. Without one it waits longer between scans.
            net.run(150)
            val scans = HashSet<Long>()
            net.runUntil(100) { scans += scanned.getLong(chest); false }
            check("an idle Export Chest hardly scans $with", scans.size <= 3) { "${scans.size} scans in 100 ticks" }

            chest.filterRules = listOf("minecraft:dirt")
            net.run(30)
            check("a rule being typed doesn't act yet $with", chest.count(Items.DIRT) == 0, ::state)
            check("a changed rule takes effect $with", net.runUntil(100) { chest.count(Items.DIRT) == 64 }, ::state)

            empty()
            chest.filterRules = listOf("minecraft:cobblestone")
            for (i in 0 until 12) net.storage.setItem(i, ItemStack(Items.COBBLESTONE, 64))
            check("it fills up $with", net.runUntil(300) { chest.count(Items.COBBLESTONE) == 9 * 64 }, ::state)
            net.run(300)
            check("a full one leaves the rest in storage $with", net.storage.count(Items.COBBLESTONE) == 3 * 64, ::state)
            chest.clearContent()
            check("it goes on once there is room $with", net.runUntil(200) { chest.count(Items.COBBLESTONE) == 3 * 64 } && net.storage.isEmpty, ::state)
        }
        empty()
    }
}
