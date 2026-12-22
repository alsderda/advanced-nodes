package alsderda.advancednodes.smoke

import alsderda.advancednodes.bridge.AdvancedStateHolder
import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.handler.ParallelMode
import alsderda.advancednodes.handler.AdvancedHandlerServerLogic
import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.migration.BlockUpgrade
import alsderda.advancednodes.migration.LegacyMigration
import alsderda.advancednodes.migration.MigrationRules
import alsderda.advancednodes.policy.CpuOrder
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.storage.AdvancedStorage
import alsderda.advancednodes.tag.TagResolution
import damien.nodeworks.block.ProcessingHandlerBlock
import damien.nodeworks.block.entity.MultiProcessingHandlerBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.script.RecipeIngredient
import damien.nodeworks.script.cpu.BlockHandlerRegistry
import damien.nodeworks.script.cpu.CpuFeasibility
import damien.nodeworks.script.cpu.CpuSelection
import damien.nodeworks.screen.ProcessingHandlerServerLogic
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.ProblemReporter
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.TagValueInput
import org.slf4j.LoggerFactory

/**
 * In-world checks run by `./gradlew runSmokeServer` (system property
 * `advanced_nodes.smoke=true`) on the throwaway world in `run/smoke`, before the server
 * stops. Each check logs `SMOKE PASS` or `SMOKE FAIL`, and the last line is
 * `SMOKE RESULT: <passed> passed, <failed> failed`. Never runs in a normal game.
 */
object SmokeScenarios {
    private val logger = LoggerFactory.getLogger("advanced_nodes-smoke")
    private var passed = 0
    private var failed = 0

    fun run(server: MinecraftServer): Boolean {
        passed = 0
        failed = 0
        val level = server.overworld()
        // High in the air at spawn, away from anything the flat world generates.
        val base = BlockPos(0, 200, 0)
        val persisted = base.offset(0, 0, 12)
        scenario("mixins applied") { mixinsApplied() }
        scenario("CPU order") { cpuOrder() }
        scenario("parallel") {
            val counts = ParallelChecks.run(level, base.offset(20, 0, 0))
            check("one recipe per input card, fourth waits for release", counts == listOf(1, 1, 2)) { counts }
        }
        scenario("fill-first machine bank") { MachineBankChecks.run(level, base.offset(0, 0, -6), ::place, ::check) }
        if (AdvancedStorage.of(level.getBlockEntity(persisted.east())) != null) {
            // A second run on the same world: only check what the first one saved.
            scenario("automatic migration") { checkLegacy(level, base.offset(6, 0, 0)) }
            scenario("reload") { reloadCheck(level, persisted) }
            scenario("node reload") { NodeChecks.reloaded(level, base.offset(0, 0, 40)) }
            scenario("terminal reload") { TerminalChecks.reloaded(level, base.offset(0, 0, 28)) }
            scenario("antenna reload") { AntennaChecks.reloaded(level, base.offset(0, 0, 88)) }
            scenario("running order reload") { StockChecks.reloaded(server, level, base.offset(0, 0, 72)) }
        } else {
            scenario("set edit keeps foreign keys") { setEditKeepsTag(level) }
            scenario("set tooltips") { setTooltips(level) }
            scenario("storage upgrade") { storageUpgrade(level, base) }
            scenario("legacy handler upgrade") { handlerUpgrade(level, base.offset(0, 0, 4)) }
            scenario("tag routing") { tagRouting(level, base.offset(0, 0, 8)) }
            scenario("survival mining") { mining(level, base.offset(0, 0, 20)) }
            scenario("inline recipe tags") { recipeTagMenu(level) }
            scenario("ghost slots") { TerminalChecks.ghostSlots() }
            scenario("advanced terminal") { TerminalChecks.run(level, base.offset(0, 0, 28)) }
            scenario("ordering a new recipe") { TerminalChecks.orderNewRecipe(server, level, base.offset(0, 0, 96)) }
            scenario("advanced node") { NodeChecks.run(level, base.offset(0, 0, 40)) }
            scenario("transfer card") { TransferChecks.run(server, level, base.offset(0, 0, 48)) }
            scenario("crafting card") { CraftingCardChecks.run(server, level, base.offset(0, 0, 56)) }
            scenario("stock manager") { StockChecks.run(server, level, base.offset(0, 0, 64)) }
            scenario("advanced antenna") { AntennaChecks.run(server, level, base.offset(0, 0, 80)) }
            scenario("antenna reload setup") { AntennaChecks.leave(level, base.offset(0, 0, 88)) }
            scenario("storage and terminal upgrades") { simpleUpgrades(level, base.offset(0, 0, 34)) }
            scenario("legacy setup") { saveLegacy(level, base.offset(6, 0, 0)) }
            scenario("reload setup") { reloadSetup(level, persisted) }
            // Last, so its order is still running when the server stops.
            scenario("running order setup") { StockChecks.leaveRunning(server, level, base.offset(0, 0, 72)) }
        }
        logger.info("SMOKE RESULT: {} passed, {} failed", passed, failed)
        return failed == 0
    }

    private fun scenario(name: String, body: () -> Unit) {
        try {
            body()
        } catch (e: Throwable) {
            failed++
            logger.error("SMOKE FAIL [{}] threw", name, e)
        }
    }

    internal fun check(what: String, ok: Boolean, detail: () -> Any? = { null }) {
        if (ok) {
            passed++
            logger.info("SMOKE PASS {}", what)
        } else {
            failed++
            logger.error("SMOKE FAIL {} ({})", what, detail())
        }
    }

    internal fun recipe(level: ServerLevel, item: Item, input: Item, output: Item, tag: String? = null): ItemStack {
        val stack = ItemStack(item)
        ProcessingSet.setRecipe(
            stack, "", listOf(RecipeIngredient(ItemStack(input), 1)), listOf(RecipeIngredient(ItemStack(output), 1)),
            0, registryAccess = level.registryAccess(),
        )
        if (tag != null) AdvancedProcessingSet.setRecipeTag(stack, tag)
        return stack
    }

    internal fun place(level: ServerLevel, pos: BlockPos, state: BlockState) {
        check("placed ${state.block} at $pos", level.setBlock(pos, state, Block.UPDATE_ALL))
    }

    private fun mixinsApplied() {
        // Load every class Advanced Nodes' Mixins target: a Mixin that can't apply stops
        // the game here (defaultRequire = 1) instead of on the first craft.
        for (owner in alsderda.advancednodes.ForkCheck.REQUIRED.keys) {
            val name = owner.replace('/', '.')
            check("loaded $name", runCatching { Class.forName(name, false, javaClass.classLoader) }.isSuccess)
        }
        check("handler block entity carries Advanced state", AdvancedStateHolder::class.java.isAssignableFrom(MultiProcessingHandlerBlockEntity::class.java))
        check("storage block entity carries Advanced state", AdvancedStateHolder::class.java.isAssignableFrom(ProcessingStorageBlockEntity::class.java))
        check("Advanced blocks are Nodeworks' classes", AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER is damien.nodeworks.block.MultiProcessingHandlerBlock &&
            AnBlocks.ADVANCED_PROCESSING_STORAGE is damien.nodeworks.block.ProcessingStorageBlock && AnItems.ADVANCED_PROCESSING_SET is ProcessingSet)
    }

    private fun cpu(name: String, buffer: Long, throttle: Float = 1.0f, pos: Long = 0L, accepting: Boolean = true, ticking: Boolean = true) =
        CpuSelection.Candidate(name, CpuSelection.Stats(buffer, throttle, 1, pos), 64, 0L, 0, accepting, ticking)

    private fun needs(count: Long): (Long, Int) -> CpuFeasibility.Result = { cap, _ ->
        if (count > cap) CpuFeasibility.Result(false, "needs $count, holds $cap") else CpuFeasibility.Result(true)
    }

    private fun cpuOrder() {
        check("smallest-first is on from the server config", CpuOrder.smallestFirst)
        val cpus = listOf(cpu("huge", 300_000), cpu("tiny", 32), cpu("small", 1_000))
        check("select takes the smallest CPU that fits", CpuSelection.select(cpus, needs(64)) == CpuSelection.Outcome.Chosen("small")) { CpuSelection.select(cpus, needs(64)) }
        val equal = listOf(cpu("slow", 1_000, throttle = 0.7f, pos = 1), cpu("fast", 1_000, throttle = 1.3f, pos = 2))
        check("equal buffers go to the faster CPU", CpuSelection.select(equal, needs(64)) == CpuSelection.Outcome.Chosen("fast"))
        val busySmall = listOf(cpu("small", 1_000, accepting = false), cpu("big", 300_000))
        check("busy small CPU falls through to the next size", CpuSelection.select(busySmall, needs(64)) == CpuSelection.Outcome.Chosen("big"))
        val far = listOf(cpu("farSmall", 1_000, ticking = false), cpu("big", 300_000))
        check("Nodeworks still skips non-ticking CPUs", CpuSelection.select(far, needs(64)) == CpuSelection.Outcome.Chosen("big"))
        CpuOrder.apply(false)
        try {
            check("off restores Nodeworks' largest-first order", CpuSelection.select(cpus, needs(64)) == CpuSelection.Outcome.Chosen("huge"))
        } finally {
            CpuOrder.apply(true)
        }
    }

    private fun setEditKeepsTag(level: ServerLevel) {
        val stack = recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_IRON, Items.IRON_INGOT, "smelting")
        // Re-save through the fork's editor path: the tag must survive.
        ProcessingSet.setRecipe(
            stack, "", listOf(RecipeIngredient(ItemStack(Items.RAW_GOLD), 1)), listOf(RecipeIngredient(ItemStack(Items.GOLD_INGOT), 1)),
            0, registryAccess = level.registryAccess(),
        )
        check("tag survives a recipe edit", AdvancedProcessingSet.getRecipeTag(stack) == "smelting") { AdvancedProcessingSet.getRecipeTag(stack) }
    }

    private fun tooltipKeys(stack: ItemStack): List<String> {
        val lines = ArrayList<net.minecraft.network.chat.Component>()
        @Suppress("DEPRECATION")
        stack.item.appendHoverText(stack, Item.TooltipContext.EMPTY, net.minecraft.world.item.component.TooltipDisplay.DEFAULT, { lines += it }, net.minecraft.world.item.TooltipFlag.NORMAL)
        return lines.mapNotNull { (it.contents as? net.minecraft.network.chat.contents.TranslatableContents)?.key }
    }

    private fun setTooltips(level: ServerLevel) {
        val tagged = recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_IRON, Items.IRON_INGOT, "smelting")
        val untagged = recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_GOLD, Items.GOLD_INGOT)
        val legacy = recipe(level, ModItems.PROCESSING_SET, Items.RAW_IRON, Items.IRON_INGOT, "smelting")
        val plain = recipe(level, ModItems.PROCESSING_SET, Items.SAND, Items.GLASS)
        check("Advanced set tooltip shows its tag", "tooltip.advanced_nodes.tag" in tooltipKeys(tagged)) { tooltipKeys(tagged) }
        check("untagged Advanced set says so", "tooltip.advanced_nodes.no_tag" in tooltipKeys(untagged)) { tooltipKeys(untagged) }
        check("ordinary set shows a kept old tag", "tooltip.advanced_nodes.legacy_tag" in tooltipKeys(legacy)) { tooltipKeys(legacy) }
        check("ordinary set without a tag is untouched", tooltipKeys(plain).none { it.startsWith("tooltip.advanced_nodes") }) { tooltipKeys(plain) }
    }

    private fun recipeTagMenu(level: ServerLevel) {
        val player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level)
        val hand = net.minecraft.world.InteractionHand.MAIN_HAND
        val blanks = ItemStack(AnItems.ADVANCED_PROCESSING_SET, 3)
        player.setItemInHand(hand, blanks)
        val editor = damien.nodeworks.screen.ProcessingSetScreenHandler.createHandheld(42, player.inventory, hand, blanks)
        player.containerMenu = editor
        editor.setTimeout(180)
        editor.setSlotFromStack(0, ItemStack(Items.RAW_IRON))
        editor.setSlotFromStack(27, ItemStack(Items.IRON_INGOT))
        AdvancedProcessingSet.applyTag(player, 42, "Smelting")
        check("tag stays pending until close", AdvancedProcessingSet.getRecipeTag(blanks).isEmpty())
        player.closeContainer()
        val copies = (0 until player.inventory.containerSize).map { player.inventory.getItem(it) }
        val edited = copies.single { AdvancedProcessingSet.isAdvanced(it) && it.count == 1 }
        check("tag on the configured copy", ProcessingSet.getTimeout(edited) == 180 &&
            AdvancedProcessingSet.getRecipeTag(edited) == "smelting" &&
            ProcessingSet.getOutputs(edited, level.registryAccess()).single().stack.item === Items.IRON_INGOT)
        check("other blanks untouched", ItemStack.matches(player.mainHandItem, ItemStack(AnItems.ADVANCED_PROCESSING_SET, 2)))
        player.setItemInHand(hand, edited.copy())
        player.containerMenu = damien.nodeworks.screen.ProcessingSetScreenHandler.createHandheld(43, player.inventory, hand, player.mainHandItem)
        AdvancedProcessingSet.applyTag(player, 42, "stale")
        player.closeContainer()
        check("stale tag edit ignored", AdvancedProcessingSet.getRecipeTag(player.mainHandItem) == "smelting")
        player.containerMenu = damien.nodeworks.screen.ProcessingSetScreenHandler.createHandheld(44, player.inventory, hand, player.mainHandItem)
        AdvancedProcessingSet.applyTag(player, 44, "")
        player.closeContainer()
        check("clearing tag keeps recipe", AdvancedProcessingSet.getRecipeTag(player.mainHandItem).isEmpty() &&
            ProcessingSet.getTimeout(player.mainHandItem) == 180)
    }

    private fun mining(level: ServerLevel, base: BlockPos) {
        val player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level)
        check("miner is in survival", player.gameMode.gameModeForPlayer == net.minecraft.world.level.GameType.SURVIVAL)
        for ((index, pair) in listOf(
            AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER to ModBlocks.MULTI_PROCESSING_HANDLER,
            AnBlocks.ADVANCED_PROCESSING_STORAGE to ModBlocks.PROCESSING_STORAGE,
            AnBlocks.ADVANCED_INSTRUCTION_STORAGE to ModBlocks.INSTRUCTION_STORAGE,
            AnBlocks.ADVANCED_TERMINAL to ModBlocks.INVENTORY_TERMINAL,
            AnBlocks.ADVANCED_NODE to ModBlocks.NODE,
            AnBlocks.ADVANCED_BROADCAST_ANTENNA to ModBlocks.BROADCAST_ANTENNA,
        ).withIndex()) {
            val (block, original) = pair
            val pos = base.east(index * 3)
            place(level, pos, block.defaultBlockState())
            val state = level.getBlockState(pos)
            val pick = ItemStack(Items.IRON_PICKAXE)
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, pick)
            check("$block requires a stone pickaxe or better", !ItemStack(Items.WOODEN_PICKAXE).isCorrectToolForDrops(state)
                && ItemStack(Items.STONE_PICKAXE).isCorrectToolForDrops(state) && pick.isCorrectToolForDrops(state))
            check("$block matches original mining speed", state.getDestroyProgress(player, level, pos) ==
                original.defaultBlockState().getDestroyProgress(player, level, pos))
            // Seen as they spawn: a new world's chunk may not show its entities yet.
            val drops = ArrayList<ItemStack>()
            val listener = java.util.function.Consumer<net.neoforged.neoforge.event.entity.EntityJoinLevelEvent> { event ->
                (event.entity as? net.minecraft.world.entity.item.ItemEntity)?.let { drops += it.item.copy() }
            }
            val bus = net.neoforged.neoforge.common.NeoForge.EVENT_BUS
            bus.addListener(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent::class.java, listener)
            try {
                check("$block breaks in survival", player.gameMode.destroyBlock(pos))
            } finally {
                bus.unregister(listener)
            }
            check("$block drops exactly one copy", drops.singleOrNull()?.let {
                it.item === block.asItem() && it.count == 1
            } == true) { drops }
        }
    }

    private fun oldSet(level: ServerLevel): ItemStack {
        val stack = ItemStack(ModItems.PROCESSING_SET, 3)
        ProcessingSet.setRecipe(stack, "Old recipe", listOf(RecipeIngredient(ItemStack(Items.RAW_IRON), 2)),
            listOf(RecipeIngredient(ItemStack(Items.IRON_INGOT), 2)), 420, serial = true,
            inputPositions = intArrayOf(4), registryAccess = level.registryAccess(), metadataAny = true)
        // Write the fork #20 key directly, independently of the add-on tag editor.
        net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
            stack) { it.putString("recipeTag", "old_smelting") }
        return stack
    }

    private fun saveLegacy(level: ServerLevel, pos: BlockPos) {
        val plain = recipe(level, ModItems.PROCESSING_SET, Items.COBBLESTONE, Items.STONE)
        place(level, pos, ModBlocks.PROCESSING_STORAGE.defaultBlockState())
        val mixed = level.getBlockEntity(pos) as ProcessingStorageBlockEntity
        mixed.setItem(7, oldSet(level))
        mixed.setItem(1, plain.copy())
        place(level, pos.east(), ModBlocks.PROCESSING_STORAGE.defaultBlockState())
        (level.getBlockEntity(pos.east()) as ProcessingStorageBlockEntity).setItem(2, plain)
        place(level, pos.south(), ModBlocks.MULTI_PROCESSING_HANDLER.defaultBlockState())
        val carried = net.minecraft.world.SimpleContainer(oldSet(level), plain.copy())
        LegacyMigration.convertSets(carried)
        check("loose set conversion keeps data", ItemStack.matches(carried.getItem(0),
            oldSet(level).transmuteCopy(AnItems.ADVANCED_PROCESSING_SET, 3)) && ItemStack.matches(carried.getItem(1), plain))
    }

    private fun checkLegacy(level: ServerLevel, pos: BlockPos) {
        val original = level.getBlockEntity(pos)
        val plain = level.getBlockEntity(pos.east())
        val handler = level.getBlockEntity(pos.south())
        LegacyMigration.tick()
        val upgraded = AdvancedStorage.of(level.getBlockEntity(pos))!!
        check("legacy stack and all recipe components preserved", ItemStack.matches(upgraded.entity.getItem(7),
            oldSet(level).transmuteCopy(AnItems.ADVANCED_PROCESSING_SET, 3)))
        check("mixed storage retains ordinary slot", ItemStack.matches(upgraded.entity.getItem(1),
            recipe(level, ModItems.PROCESSING_SET, Items.COBBLESTONE, Items.STONE)))
        check("migrated tag indexed", upgraded.tagIndex().single().tag == "old_smelting")
        check("untagged neighbor stays ordinary", plain === level.getBlockEntity(pos.east()) &&
            plain?.blockState?.block === ModBlocks.PROCESSING_STORAGE)
        check("handler stays ordinary", handler === level.getBlockEntity(pos.south()) &&
            handler?.blockState?.block === ModBlocks.MULTI_PROCESSING_HANDLER)
        LegacyMigration.tick()
        check("migration is idempotent", level.getBlockEntity(pos) === upgraded.entity &&
            (AdvancedStorage.of(original) == null || original === upgraded.entity))
        check("migration drops nothing", level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity::class.java,
            net.minecraft.world.phys.AABB(pos).inflate(2.0)).isEmpty())
    }

    private fun storageUpgrade(level: ServerLevel, pos: BlockPos) {
        place(level, pos, ModBlocks.PROCESSING_STORAGE.defaultBlockState())
        val old = level.getBlockEntity(pos) as ProcessingStorageBlockEntity
        // An ordinary set carrying the key an earlier fork build wrote, and an untagged one.
        val legacy = recipe(level, ModItems.PROCESSING_SET, Items.RAW_IRON, Items.IRON_INGOT, "smelting")
        val plain = recipe(level, ModItems.PROCESSING_SET, Items.COBBLESTONE, Items.STONE)
        val legacyId = ProcessingSet.computeRecipeId(legacy, level.registryAccess())
        old.setItem(0, legacy)
        old.setItem(1, plain)

        val rejected = BlockUpgrade.replace(level, pos) { false }
        check("rejected upgrade restores both sets", rejected == BlockUpgrade.Result.Failed &&
            level.getBlockEntity(pos) === old && ItemStack.matches(old.getItem(0), legacy) &&
            ItemStack.matches(old.getItem(1), plain))

        val result = BlockUpgrade.upgrade(level, pos)
        check("storage upgrade reports one set", result == BlockUpgrade.Result.Upgraded(MigrationRules.Target.PROCESSING_STORAGE, 1)) { result }
        val nowEntity = level.getBlockEntity(pos)
        val advanced = AdvancedStorage.of(nowEntity)
        check("block entity is advanced storage", advanced != null && nowEntity?.type === AnBlockEntities.ADVANCED_PROCESSING_STORAGE) { nowEntity?.type }
        advanced!!
        val now = advanced.entity
        val s0 = now.getItem(0)
        val s1 = now.getItem(1)
        check("tagged set became advanced", AdvancedProcessingSet.isAdvanced(s0)) { s0 }
        check("tag kept", AdvancedProcessingSet.getRecipeTag(s0) == "smelting")
        check("recipe id unchanged", ProcessingSet.computeRecipeId(s0, level.registryAccess()) == legacyId)
        check("untagged set stays ordinary", s1.item === ModItems.PROCESSING_SET) { s1 }
        check("tag index", advanced.tagIndex() == listOf(TagResolution.Copy(legacyId, "smelting"))) { advanced.tagIndex() }
        check("ordinary and advanced sets both discovered", now.getProcessingApis().size == 2) { now.getProcessingApis() }
        check("no items dropped", level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity::class.java, net.minecraft.world.phys.AABB(pos).inflate(3.0)).isEmpty())
    }

    /** The kit on blocks whose saved data simply moves over. */
    private fun simpleUpgrades(level: ServerLevel, pos: BlockPos) {
        place(level, pos, ModBlocks.INSTRUCTION_STORAGE.defaultBlockState())
        val stack = ItemStack(ModItems.INSTRUCTION_SET)
        damien.nodeworks.card.InstructionSet.setRecipe(stack, List(9) { if (it == 0) "minecraft:oak_log" else "" }, "minecraft:oak_planks", 4, true)
        (level.getBlockEntity(pos) as net.minecraft.world.Container).setItem(3, stack.copy())
        check("instruction storage upgrade", BlockUpgrade.upgrade(level, pos) == BlockUpgrade.Result.Upgraded(MigrationRules.Target.INSTRUCTION_STORAGE, 0))
        val now = level.getBlockEntity(pos)
        check("instruction storage upgrade keeps its sets", now?.type === AnBlockEntities.ADVANCED_INSTRUCTION_STORAGE &&
            ItemStack.matches((now as net.minecraft.world.Container).getItem(3), stack))
        place(level, pos.east(4), ModBlocks.INVENTORY_TERMINAL.defaultBlockState())
        check("terminal upgrade", BlockUpgrade.upgrade(level, pos.east(4)) is BlockUpgrade.Result.Upgraded &&
            level.getBlockEntity(pos.east(4))?.type === AnBlockEntities.ADVANCED_TERMINAL)
        check("upgrades drop nothing", level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity::class.java,
            net.minecraft.world.phys.AABB(pos).inflate(4.0, 2.0, 2.0)).isEmpty())
    }

    private fun handlerUpgrade(level: ServerLevel, pos: BlockPos) {
        place(level, pos, ModBlocks.MULTI_PROCESSING_HANDLER.defaultBlockState().setValue(ProcessingHandlerBlock.FACING, Direction.EAST))
        val old = level.getBlockEntity(pos) as MultiProcessingHandlerBlockEntity
        old.bindSet("some_recipe")
        // What an earlier fork build saved for a Handler in Tags mode with Distributed off.
        val saved: CompoundTag = old.saveWithoutMetadata(level.registryAccess())
        saved.putBoolean(MultiProcessingHandlerBlockEntity.KEY_TAG_MODE, true)
        saved.putString(MultiProcessingHandlerBlockEntity.KEY_RECIPE_TAG, "smelting")
        saved.putBoolean(MultiProcessingHandlerBlockEntity.KEY_DISTRIBUTED, false)
        ProblemReporter.ScopedCollector(old.problemPath(), logger).use {
            old.loadWithComponents(TagValueInput.create(it, level.registryAccess(), saved))
        }
        check("legacy Tags-mode handler is dormant", !old.handles("some_recipe") && old.boundSetNames().isEmpty())
        check("legacy tag is shown", old.legacyTag == "smelting") { old.legacyTag }
        check("legacy keys survive a save", old.saveWithoutMetadata(level.registryAccess()).getStringOr(MultiProcessingHandlerBlockEntity.KEY_RECIPE_TAG, "") == "smelting")

        val result = BlockUpgrade.upgrade(level, pos)
        check("handler upgrade", result is BlockUpgrade.Result.Upgraded) { result }
        val nowEntity = level.getBlockEntity(pos)
        val now = AdvancedHandler.of(nowEntity)
        check("block entity is advanced handler", now != null && nowEntity?.type === AnBlockEntities.ADVANCED_MULTI_PROCESSING_HANDLER) { nowEntity?.type }
        now!!
        check("facing kept", level.getBlockState(pos).getValue(ProcessingHandlerBlock.FACING) == Direction.EAST)
        check("tag mode kept", now.tagMode && now.boundTag == "smelting") { "${now.tagMode} ${now.boundTag}" }
        check("distributed off kept", !now.distributed) { now.distributed }
        check("ticked recipes kept", now.savedSetNames().contains("some_recipe")) { now.savedSetNames() }
        check("legacy copy cleared on the Advanced block", now.entity.legacyTag.isEmpty()) { now.entity.legacyTag }
        val resaved = now.entity.saveWithoutMetadata(level.registryAccess())
        check("Advanced settings saved under the old keys", resaved.getBooleanOr(AdvancedHandler.KEY_TAG_MODE, false) &&
            resaved.getStringOr(AdvancedHandler.KEY_RECIPE_TAG, "") == "smelting" && !resaved.getBooleanOr(AdvancedHandler.KEY_DISTRIBUTED, true)) { resaved }
    }

    private fun tagRouting(level: ServerLevel, origin: BlockPos) {
        val controllerPos = origin
        val storagePos = origin.east()
        val handlerPos = storagePos.east()
        val namedPos = storagePos.above()
        val rivalPos = storagePos.below()
        place(level, controllerPos, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
        place(level, storagePos, AnBlocks.ADVANCED_PROCESSING_STORAGE.defaultBlockState())
        // Back faces touch the storage.
        place(level, handlerPos, AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER.defaultBlockState().setValue(ProcessingHandlerBlock.FACING, Direction.EAST))
        place(level, namedPos, ModBlocks.MULTI_PROCESSING_HANDLER.defaultBlockState().setValue(ProcessingHandlerBlock.FACING, Direction.UP))
        place(level, rivalPos, AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER.defaultBlockState().setValue(ProcessingHandlerBlock.FACING, Direction.DOWN))
        NodeConnectionHelper.propagateNetworkId(level, controllerPos)

        val storage = AdvancedStorage.of(level.getBlockEntity(storagePos))!!.entity
        val handler = AdvancedHandler.of(level.getBlockEntity(handlerPos))!!
        val named = level.getBlockEntity(namedPos) as MultiProcessingHandlerBlockEntity
        check("an ordinary Handler is not Advanced", AdvancedHandler.of(named) == null)
        val rival = AdvancedHandler.of(level.getBlockEntity(rivalPos))!!
        val net = handler.networkId
        check("handler joined the network", net != null && net == storage.networkId && net == named.networkId) { "$net ${storage.networkId} ${named.networkId}" }

        val iron = recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_IRON, Items.IRON_INGOT, "smelting")
        val gold = recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_GOLD, Items.GOLD_INGOT, "smelting")
        val copper = recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_COPPER, Items.COPPER_INGOT, "blasting")
        val plain = recipe(level, ModItems.PROCESSING_SET, Items.SAND, Items.GLASS)
        val reg = level.registryAccess()
        val ironId = ProcessingSet.computeRecipeId(iron, reg)
        val goldId = ProcessingSet.computeRecipeId(gold, reg)
        val copperId = ProcessingSet.computeRecipeId(copper, reg)
        val plainId = ProcessingSet.computeRecipeId(plain, reg)
        storage.setItem(0, iron)
        storage.setItem(1, gold)
        storage.setItem(2, copper)
        storage.setItem(3, plain)
        storage.setChanged()

        handler.setTagMode(true)
        handler.setBoundTag("smelting")
        check("tag resolves to its sets", handler.resolvedSetNames().toSet() == setOf(ironId, goldId)) { handler.resolvedSetNames() }
        check("registry routes tagged sets to the handler", BlockHandlerRegistry.find(net, ironId) == handlerPos && BlockHandlerRegistry.find(net, goldId) == handlerPos)
        check("other tags and untagged sets are not taken", BlockHandlerRegistry.find(net, copperId) == null && BlockHandlerRegistry.find(net, plainId) == null)
        check("Nodeworks asks the handler and it runs the tagged sets", handler.entity.handles(ironId) && !handler.entity.handles(copperId) && handler.entity.boundSetNames().isEmpty())
        check("handlersOnNetwork lists tag claims", BlockHandlerRegistry.handlersOnNetwork(net)[ironId] == handlerPos)
        val claim = ProcessingHandlerServerLogic.claimedBy(level, named, ironId, NetworkDiscovery.discoverNetwork(level, namedPos.relative(named.backFace)))
        check("claim label names the tag", claim == "a handler at ${handlerPos.x}, ${handlerPos.y}, ${handlerPos.z} (tag smelting)") { claim }

        val diagnosticNames = alsderda.advancednodes.AnHooks.diagnosticNames(handler.entity, handler.entity.boundSetNames())
        val diagnosticLine = alsderda.advancednodes.AnHooks.diagnosticDetail("Not bound")
        check("Diagnostic Tool lists the tag's sets and names the tag", diagnosticNames.toSet() == setOf(ironId, goldId) && diagnosticLine == "Tag: smelting (2 sets)") { "$diagnosticNames $diagnosticLine" }
        check("Diagnostic Tool leaves other lines alone", alsderda.advancednodes.AnHooks.diagnosticDetail("Recipes: 3") == "Recipes: 3")

        // Duplicate claims: a second Advanced Handler can't own the same tag.
        rival.setTagMode(true)
        val snapshot = NetworkDiscovery.discoverNetwork(level, rivalPos.relative(rival.entity.backFace))
        check("second handler is refused the tag", AdvancedHandlerServerLogic.tagClaimedBy(rival, "smelting", snapshot) != null)
        check("a free tag is not refused", AdvancedHandlerServerLogic.tagClaimedBy(rival, "blasting", snapshot) == null)

        // Both have it anyway, as when two networks are joined: the first keeps it, and the other takes over from it.
        rival.setBoundTag("smelting")
        check("a tag another handler has gives nothing", rival.resolvedSetNames().isEmpty() && BlockHandlerRegistry.find(net, ironId) == handlerPos) { rival.resolvedSetNames() }
        handler.setBoundTag("")
        rival.refreshDerived(fresh = true)
        check("the other handler takes over once it is free", BlockHandlerRegistry.find(net, ironId) == rivalPos) { BlockHandlerRegistry.find(net, ironId) }
        rival.setBoundTag("")
        handler.setBoundTag("smelting")

        // A name binding elsewhere wins over the tag.
        check("a name binding made elsewhere is accepted", named.bindSet(goldId))
        handler.refreshDerived(fresh = true)
        check("named set leaves the tag's resolution", handler.resolvedSetNames() == listOf(ironId)) { handler.resolvedSetNames() }
        check("registry routes the named set to its binder", BlockHandlerRegistry.find(net, goldId) == namedPos)

        // Retag and removal.
        val retagged = storage.getItem(0).copy()
        AdvancedProcessingSet.setRecipeTag(retagged, "blasting")
        storage.setItem(0, retagged)
        storage.setChanged()
        handler.refreshDerived(fresh = true)
        check("retagged set leaves the tag", handler.resolvedSetNames().isEmpty() && BlockHandlerRegistry.find(net, ironId) == null) { handler.resolvedSetNames() }
        AdvancedProcessingSet.setRecipeTag(retagged.also { storage.setItem(0, it) }, "smelting")
        storage.setChanged()
        handler.refreshDerived(fresh = true)
        check("set tagged back returns", handler.resolvedSetNames() == listOf(ironId)) { handler.resolvedSetNames() }
        storage.setItem(0, ItemStack.EMPTY)
        storage.setChanged()
        handler.refreshDerived(fresh = true)
        check("removed set is released", handler.resolvedSetNames().isEmpty() && BlockHandlerRegistry.find(net, ironId) == null) { handler.resolvedSetNames() }

        // Switching back to Recipes mode drops the derived claims.
        storage.setItem(0, iron)
        storage.setChanged()
        handler.refreshDerived(fresh = true)
        handler.setTagMode(false)
        check("recipes mode drops tag claims", BlockHandlerRegistry.find(net, ironId) == null)

        // Removing the handler frees everything it held.
        handler.setTagMode(true)
        check("tag mode restores claims", BlockHandlerRegistry.find(net, ironId) == handlerPos)
        level.removeBlock(handlerPos, false)
        check("removed handler frees its claims", BlockHandlerRegistry.find(net, ironId) == null)
    }

    private fun reloadSetup(level: ServerLevel, origin: BlockPos) {
        place(level, origin, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
        place(level, origin.east(), AnBlocks.ADVANCED_PROCESSING_STORAGE.defaultBlockState())
        place(level, origin.east(2), AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER.defaultBlockState().setValue(ProcessingHandlerBlock.FACING, Direction.EAST))
        NodeConnectionHelper.propagateNetworkId(level, origin)
        val storage = AdvancedStorage.of(level.getBlockEntity(origin.east()))!!.entity
        storage.setItem(0, recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_IRON, Items.IRON_INGOT, "smelting"))
        storage.setChanged()
        val handler = AdvancedHandler.of(level.getBlockEntity(origin.east(2)))!!
        handler.setTagMode(true)
        handler.setBoundTag("smelting")
        handler.setDistributed(false)
        handler.setParallelMode(ParallelMode.PER_INPUT_CARD)
        check("reload setup resolved", handler.resolvedSetNames().size == 1) { handler.resolvedSetNames() }
        logger.info("SMOKE reload setup saved at {}, run again without deleting run/smoke/world to check it", origin)
    }

    private fun reloadCheck(level: ServerLevel, origin: BlockPos) {
        val storage = AdvancedStorage.of(level.getBlockEntity(origin.east()))!!.entity
        val handlerEntity = level.getBlockEntity(origin.east(2))
        check("reload: block entities reload as Advanced", handlerEntity?.type === AnBlockEntities.ADVANCED_MULTI_PROCESSING_HANDLER &&
            storage.type === AnBlockEntities.ADVANCED_PROCESSING_STORAGE) { handlerEntity?.type }
        val handler = AdvancedHandler.of(handlerEntity)!!
        val set = storage.getItem(0)
        check("reload: set and tag kept", AdvancedProcessingSet.isAdvanced(set) && AdvancedProcessingSet.getRecipeTag(set) == "smelting") { set }
        check("reload: per input card kept", handler.parallelMode == ParallelMode.PER_INPUT_CARD) { handler.parallelMode }
        check("reload: handler settings kept", handler.tagMode && handler.boundTag == "smelting" && !handler.distributed) { "${handler.tagMode} ${handler.boundTag} ${handler.distributed}" }
        val id = ProcessingSet.computeRecipeId(set, level.registryAccess())
        // The tracker, not this check, re-resolves loaded handlers.
        alsderda.advancednodes.handler.AdvancedHandlerTracker.tick(0)
        check("reload: tracker re-resolves the tag", BlockHandlerRegistry.find(handler.networkId, id) == handler.blockPos) { handler.resolvedSetNames() }
    }
}
