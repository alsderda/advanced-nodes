package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.CraftingCardMenu
import alsderda.advancednodes.card.CraftingCardOpenData
import alsderda.advancednodes.card.CraftingCardSettings
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.registry.AnMenus
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.star.MicroStar
import alsderda.advancednodes.star.MicroStarMenu
import alsderda.advancednodes.star.StarLimit
import alsderda.advancednodes.star.StarOpenData
import alsderda.advancednodes.star.StarRules
import alsderda.advancednodes.star.StarSettings
import alsderda.advancednodes.star.StarView
import alsderda.advancednodes.stock.StockGroup
import alsderda.advancednodes.stock.StockSettings
import alsderda.advancednodes.tool.BuildTool
import alsderda.advancednodes.tool.ToolEnchantments
import alsderda.advancednodes.tool.ToolMenu
import alsderda.advancednodes.tool.ToolMining
import alsderda.advancednodes.tool.ToolOpenData
import alsderda.advancednodes.tool.ToolSettings
import damien.nodeworks.card.TransferCard
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.script.ServerPolicy
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.NbtOps
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.Mth
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.neoforged.neoforge.common.ModConfigSpec
import net.neoforged.neoforge.transfer.item.ItemResource
import net.neoforged.neoforge.transfer.transaction.Transaction
import net.neoforged.neoforge.common.util.FakePlayerFactory

/** What a modpack can change in our server config. */
internal object ConfigChecks {
    fun <R> with(vararg values: Pair<String, Any>, body: () -> R): R {
        val settings = values.map { (path, to) -> AnServerConfig.SPEC.values.get<ModConfigSpec.ConfigValue<Any>>(path) to to }
        try {
            for ((value, to) in settings) value.set(to)
            AnServerConfig.SPEC.save()
            return body()
        } finally {
            for ((value, _) in settings) value.set(value.default)
            AnServerConfig.SPEC.save()
        }
    }

    fun run(level: ServerLevel) {
        check("the defaults are in range", AnServerConfig.SPEC.values.valueMap().isNotEmpty() && AnServerConfig.microStar.maxSlots == 256)
        stars(level)
        cards(level)
        tools(level)
        stock()
        with("autocrafting.maxRecipeDepth" to 3, "autocrafting.maxPlanSteps" to 5000, "transferCard.itemsPerRun" to 7, "transferCard.fluidPerRun" to 1500) {
            val now = ServerPolicy.current
            check("the limits of the patches come from the config", now.maxCraftDepth == 3 && now.maxCraftPlanSteps == 5000 &&
                TransferCard.maxItemsPerRun() == 7L && TransferCard.maxFluidPerRun() == 1500L) { now }
        }
        check("and go back to what they were", ServerPolicy.current.maxCraftDepth == 20 && TransferCard.maxItemsPerRun() == 8192L && TransferCard.maxFluidPerRun() == Int.MAX_VALUE.toLong())
    }

    private fun stars(level: ServerLevel) {
        val player = FakePlayerFactory.getMinecraft(level)
        fun input(star: MicroStar) = MicroStarMenu(90, player.inventory, StarOpenData(BlockPos.ZERO, StarView.of(star), star.settings), star).getSlot(0)
        with(
            "microStarStorage.startingSlots" to 3, "microStarStorage.maxSlots" to 10, "microStarStorage.slotItem" to "minecraft:diamond",
            "microStarStorage.slotsPerSlotItem" to 2, "microStarStorage.slotsPerFluid" to 5, "microStarStorage.slotFactor64Bit" to 2,
        ) {
            val star = MicroStar()
            val slot = input(star)
            check("another item can add slots", slot.mayPlace(ItemStack(Items.DIAMOND)) && !slot.mayPlace(ItemStack(Items.NETHER_STAR)))
            slot.set(ItemStack(Items.DIAMOND, 6))
            check("several for each, up to the most", star.items.size() == 10 && slot.item.count == 2) { "${star.items.size()} slots, ${slot.item} left" }
            check("fluids and the 64-bit limit take what the config says", listOf(false, true).flatMap { f -> StarLimit.entries.map { StarRules.slotsEach(f, it) } } == listOf(1, 2, 5, 10))
        }
        with("microStarStorage.slotItem" to "missing:item") {
            check("without the item a Nether Star does it", input(MicroStar()).mayPlace(ItemStack(Items.NETHER_STAR)))
        }

        val ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        fun reloaded(star: MicroStar) = MicroStar.CODEC.parse(ops, MicroStar.CODEC.encodeStart(ops, star).getOrThrow()).getOrThrow()
        val lowered = with("microStarStorage.maxSlots" to 8) { reloaded(MicroStar(stars = 20)).also { check("fewer slots count at once", it.items.size() == 8) { it.items.size() } }.let(::reloaded) }
        check("and all are back when more are allowed again", reloaded(lowered).items.size() == 24) { reloaded(lowered).items.size() }

        val live = MicroStar(stars = 20)
        val stone = ItemResource.of(Items.STONE)
        live.items.list(stone, 15)
        Transaction.openRoot().use {
            live.items.insert(stone, 37, it)
            it.commit()
        }
        with("microStarStorage.maxSlots" to 8) {
            live.tick(1)
            check("a lower limit keeps occupied slots in place", live.items.room == 8 && live.items.getAmountAsLong(15) == 37L)
        }
        live.tick(2)
        check("the slots return without reloading the world", live.items.size() == 24 && live.items.countOf(stone) == 37L)

        val wide = StarSettings(limit = StarLimit.BITS_64)
        with("microStarStorage.allow64Bit" to false) {
            val star = MicroStar(stars = 60)
            star.settings = wide
            check("64-bit can't be chosen when it is off", star.settings.limit == StarLimit.BITS_32)
            val before = MicroStar(stars = 60, settings = wide)
            before.settings = wide.copy(priority = 3)
            check("one that has it keeps it", before.settings == wide.copy(priority = 3)) { before.settings }
        }
        with("microStarStorage.energyPerTickAt1Item" to 10L, "microStarStorage.energyPerTickAt32Bit" to 100L, "microStarStorage.energyBufferTicks" to 50, "microStarStorage.energyRestartTicks" to 80) {
            check("the cost follows the config", StarRules.cost(1) == 10L && StarRules.cost(Int.MAX_VALUE.toLong()) == 100L && StarRules.cost(Long.MAX_VALUE) == 50_000_000L)
            check("a full one always starts", StarRules.capacity(10, 0) == 500L && StarRules.restartAt(10) == 500L)
        }
        with("microStarStorage.needsEnergy" to false) {
            val star = MicroStar()
            star.tick(1)
            check("it can run without FE", star.running && star.cost == 0L && star.capacity == 0L) { star }
            star.tick(2)
            check("and goes on", star.running)
        }
    }

    private fun cards(level: ServerLevel) {
        val player = FakePlayerFactory.getMinecraft(level)
        val card = ItemStack(ModItems.TRANSFER_CARD)
        with("transferCard.minIntervalTicks" to 40, "advancedTransferCard.minIntervalTicks" to 30) {
            check("a blank card respects the minimum too", TransferCard.getTickInterval(card) == 40)
            TransferCard.setTickInterval(card, 5)
            check("a Transfer Card keeps to the shortest interval", TransferCard.getTickInterval(card) == 40) { TransferCard.getTickInterval(card) }
            check("so does an Advanced one, by its own", TransferSettings(interval = 5).runInterval == 30)
        }

        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack(AnItems.ADVANCED_CRAFTING_CARD))
        val menu = CraftingCardMenu(AnMenus.CRAFTING_CARD, 91, player.inventory, InteractionHand.MAIN_HAND,
            CraftingCardOpenData(CraftingCardSettings(), true, emptyList(), emptyList(), null))
        fun recipes() = CraftingCardSettings.of(player.mainHandItem).recipes.size
        fun choose(count: Int) = menu.apply(player, CraftingCardSettings(List(count) { "recipe_$it" }))
        choose(100)
        check("a Crafting Card takes 64 recipes", recipes() == 64) { recipes() }
        with("advancedCraftingCard.maxRecipes" to 3) {
            choose(63)
            check("one with more than allowed can lose some", recipes() == 63) { recipes() }
            choose(100)
            check("but gets no new ones", recipes() == 63) { recipes() }
        }
        with("advancedCraftingCard.maxRecipes" to 200) {
            choose(150)
            check("more can be allowed", recipes() == 150) { recipes() }
        }
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY)
    }

    private fun tools(level: ServerLevel) {
        val player = FakePlayerFactory.getMinecraft(level)
        val registry = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
        fun tool(capacity: Int = 0, item: Item = AnItems.ADVANCED_BUILDING_TOOL) = ItemStack(item).also {
            if (capacity > 0) it.enchant(registry.getOrThrow(ToolEnchantments.SLOT_CAPACITY), capacity)
            it.enchant(registry.getOrThrow(ToolEnchantments.PICKUP), 1)
        }
        with("buildingTools.slots" to 5, "buildingTools.slotsPerCapacityLevel" to 4, "buildingTools.maxCapacityLevel" to 3) {
            val slots = listOf(0, 1, 3, 9).map { ToolEnchantments.slots(tool(it)) }
            check("a tool has the slots the config says", slots == listOf(5, 9, 17, 17)) { slots }
        }
        with("buildingTools.slots" to 40, "buildingTools.slotsPerCapacityLevel" to 10) {
            check("but no more than fit on the screen", ToolEnchantments.slots(tool(9)) == ToolEnchantments.MAX_SLOTS)
        }

        val blocks = listOf(Items.STONE, Items.OAK_LOG, Items.DIRT).map { ItemStackTemplate(it) }
        val held = tool()
        ToolSettings.set(held, ToolSettings(slots = blocks.withIndex().associate { (i, b) -> i to b }, selected = blocks[0], instant = true))
        val building = held.item as BuildTool
        with("buildingTools.deniedBlocks" to listOf("minecraft:stone", "#minecraft:logs"), "buildingTools.allowInstantPlacing" to false) {
            val now = ToolSettings.of(held)
            check("denied blocks are gone from a tool", building.options(now) == blocks.drop(2) && building.selected(now) == blocks[2]) { now }
            check("instant placing is off", !now.instant)
            check("they can't be put in one either", blocks.map { building.takes(it, level.registryAccess()) } == listOf(false, false, true))
            val network = AnItems.ADVANCED_NETWORK_TOOL as BuildTool
            check("the network tool doesn't care", network.takes(ItemStackTemplate(ModBlocks.NODE.asItem()), level.registryAccess()))
            val other = tool()
            player.setItemInHand(InteractionHand.MAIN_HAND, other)
            ToolMenu(92, player.inventory, ToolOpenData(building, ToolSettings(), 9, "")).apply(player, ToolSettings(instant = true, slots = mapOf(0 to blocks[0], 1 to blocks[2])))
            check("nor turned on", ToolSettings.of(other).let { !it.instant && it.slots == mapOf(1 to blocks[2]) } && other.get(ToolSettings.COMPONENT)?.instant == false) { ToolSettings.of(other) }
        }
        check("all is back without them", building.options(ToolSettings.of(held)) == blocks && ToolSettings.of(held).instant)

        val at = BlockPos(0, 240, 0)
        SmokeScenarios.place(level, at, Blocks.STONE.defaultBlockState())
        player.setPos(at.x + 0.5, at.y.toDouble(), at.z - 1.5)
        player.setItemInHand(InteractionHand.MAIN_HAND, held)
        /** The ticks between two blocks: one to start on it, those that break it and the pause. One that breaks as it starts has neither. */
        fun ticks(setting: Int) = with("buildingTools.pickupTicksPerBlock" to setting) {
            val each = level.getBlockState(at).getDestroyProgress(player, level, at)
            if (each >= 1f) 1 else 1 + Mth.ceil(1 / each) + ToolMining.pause()
        }
        val settings = listOf(1, 2, 3, 4, 5, 6, 10, 20, 200)
        val took = settings.map(::ticks)
        check("Pickup takes the ticks the config says", took == listOf(1, 3, 3, 4, 5, 6, 10, 20, 200)) { took }
        level.removeBlock(at, false)
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY)
    }

    private fun stock() {
        with("stockManager.maxKeep" to 500, "stockManager.maxBatch" to 50, "stockManager.maxGroups" to 2) {
            val group = StockGroup(1, "a", stock = 1000, batch = 1000).sane()
            check("Keep and Batch stay below what the config allows", group.stock == 500 && group.batch == 50) { group }
            val three = StockSettings(List(3) { StockGroup(it + 1, "g$it") })
            check("groups that are there stay, new ones don't fit", three.withNewGroup("new") === three && StockSettings().withNewGroup("a").withNewGroup("b").withNewGroup("c").groups.size == 2)
        }
        val most = StockGroup(1, "a", stock = Int.MAX_VALUE, batch = Int.MAX_VALUE).sane()
        check("without it a billion is the most", most.stock == 1_000_000_000 && most.batch == 1_000_000_000) { most }
    }
}
