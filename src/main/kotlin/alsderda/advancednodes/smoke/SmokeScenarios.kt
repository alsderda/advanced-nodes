package alsderda.advancednodes.smoke

import alsderda.advancednodes.block.AdvancedMultiProcessingHandlerBlockEntity
import alsderda.advancednodes.block.AdvancedProcessingStorageBlockEntity
import alsderda.advancednodes.handler.AdvancedHandlerServerLogic
import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.migration.BlockUpgrade
import alsderda.advancednodes.migration.MigrationRules
import alsderda.advancednodes.policy.CpuOrder
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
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
import damien.nodeworks.script.cpu.CpuSelection
import damien.nodeworks.script.cpu.MachineDispatch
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
        scenario("CPU order") { cpuOrder() }
        if (level.getBlockEntity(persisted.east()) is AdvancedProcessingStorageBlockEntity) {
            // A second run on the same world: only check what the first one saved.
            scenario("reload") { reloadCheck(level, persisted) }
        } else {
            scenario("set edit keeps foreign keys") { setEditKeepsTag(level) }
            scenario("storage upgrade") { storageUpgrade(level, base) }
            scenario("legacy handler upgrade") { handlerUpgrade(level, base.offset(0, 0, 4)) }
            scenario("tag routing") { tagRouting(level, base.offset(0, 0, 8)) }
            scenario("reload setup") { reloadSetup(level, persisted) }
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

    private fun check(what: String, ok: Boolean, detail: () -> Any? = { null }) {
        if (ok) {
            passed++
            logger.info("SMOKE PASS {}", what)
        } else {
            failed++
            logger.error("SMOKE FAIL {} ({})", what, detail())
        }
    }

    private fun recipe(level: ServerLevel, item: Item, input: Item, output: Item, tag: String? = null): ItemStack {
        val stack = ItemStack(item)
        ProcessingSet.setRecipe(
            stack, "", listOf(RecipeIngredient(ItemStack(input), 1)), listOf(RecipeIngredient(ItemStack(output), 1)),
            0, registryAccess = level.registryAccess(),
        )
        if (tag != null) AdvancedProcessingSet.setRecipeTag(stack, tag)
        return stack
    }

    private fun place(level: ServerLevel, pos: BlockPos, state: BlockState) {
        check("placed ${state.block} at $pos", level.setBlock(pos, state, Block.UPDATE_ALL))
    }

    private fun cpuOrder() {
        check("smallest-first CPU order is installed", CpuSelection.order === CpuOrder.SMALLEST_FIRST)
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
        val now = level.getBlockEntity(pos)
        check("block entity is advanced storage", now is AdvancedProcessingStorageBlockEntity) { now }
        now as AdvancedProcessingStorageBlockEntity
        val s0 = now.getItem(0)
        val s1 = now.getItem(1)
        check("tagged set became advanced", s0.item is AdvancedProcessingSet) { s0 }
        check("tag kept", AdvancedProcessingSet.getRecipeTag(s0) == "smelting")
        check("recipe id unchanged", ProcessingSet.computeRecipeId(s0, level.registryAccess()) == legacyId)
        check("untagged set stays ordinary", s1.item === ModItems.PROCESSING_SET) { s1 }
        check("tag index", now.tagIndex() == listOf(TagResolution.Copy(legacyId, "smelting"))) { now.tagIndex() }
        check("ordinary and advanced sets both discovered", now.getProcessingApis().size == 2) { now.getProcessingApis() }
        check("no items dropped", level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity::class.java, net.minecraft.world.phys.AABB(pos).inflate(3.0)).isEmpty())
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
        val now = level.getBlockEntity(pos)
        check("block entity is advanced handler", now is AdvancedMultiProcessingHandlerBlockEntity) { now }
        now as AdvancedMultiProcessingHandlerBlockEntity
        check("facing kept", level.getBlockState(pos).getValue(ProcessingHandlerBlock.FACING) == Direction.EAST)
        check("tag mode kept", now.tagMode && now.boundTag == "smelting") { "${now.tagMode} ${now.boundTag}" }
        check("distributed off kept", !now.distributed && now.machineDispatch == MachineDispatch.FILL_IDLE_FIRST) { now.machineDispatch }
        check("ticked recipes kept", now.savedSetNames().contains("some_recipe")) { now.savedSetNames() }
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

        val storage = level.getBlockEntity(storagePos) as AdvancedProcessingStorageBlockEntity
        val handler = level.getBlockEntity(handlerPos) as AdvancedMultiProcessingHandlerBlockEntity
        val named = level.getBlockEntity(namedPos) as MultiProcessingHandlerBlockEntity
        val rival = level.getBlockEntity(rivalPos) as AdvancedMultiProcessingHandlerBlockEntity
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

        // Duplicate claims: a second Advanced Handler can't own the same tag.
        rival.setTagMode(true)
        val snapshot = NetworkDiscovery.discoverNetwork(level, rivalPos.relative(rival.backFace))
        check("second handler is refused the tag", AdvancedHandlerServerLogic.tagClaimedBy(rival, "smelting", snapshot) != null)
        check("a free tag is not refused", AdvancedHandlerServerLogic.tagClaimedBy(rival, "blasting", snapshot) == null)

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
        val storage = level.getBlockEntity(origin.east()) as AdvancedProcessingStorageBlockEntity
        storage.setItem(0, recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_IRON, Items.IRON_INGOT, "smelting"))
        storage.setChanged()
        val handler = level.getBlockEntity(origin.east(2)) as AdvancedMultiProcessingHandlerBlockEntity
        handler.setTagMode(true)
        handler.setBoundTag("smelting")
        handler.setDistributed(false)
        check("reload setup resolved", handler.resolvedSetNames().size == 1) { handler.resolvedSetNames() }
        logger.info("SMOKE reload setup saved at {}, run again without deleting run/smoke/world to check it", origin)
    }

    private fun reloadCheck(level: ServerLevel, origin: BlockPos) {
        val storage = level.getBlockEntity(origin.east()) as AdvancedProcessingStorageBlockEntity
        val handler = level.getBlockEntity(origin.east(2)) as AdvancedMultiProcessingHandlerBlockEntity
        val set = storage.getItem(0)
        check("reload: set and tag kept", set.item is AdvancedProcessingSet && AdvancedProcessingSet.getRecipeTag(set) == "smelting") { set }
        check("reload: handler settings kept", handler.tagMode && handler.boundTag == "smelting" && !handler.distributed) { "${handler.tagMode} ${handler.boundTag} ${handler.distributed}" }
        val id = ProcessingSet.computeRecipeId(set, level.registryAccess())
        // The tracker, not this check, re-resolves loaded handlers.
        alsderda.advancednodes.handler.AdvancedHandlerTracker.tick(0)
        check("reload: tracker re-resolves the tag", BlockHandlerRegistry.find(handler.networkId, id) == handler.blockPos) { handler.resolvedSetNames() }
    }
}
