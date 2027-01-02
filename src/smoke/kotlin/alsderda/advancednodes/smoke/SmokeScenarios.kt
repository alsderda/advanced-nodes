package alsderda.advancednodes.smoke

import alsderda.advancednodes.antenna.AntennaLinks
import alsderda.advancednodes.bridge.AdvancedStateHolder
import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.handler.AdvancedHandlerServerLogic
import alsderda.advancednodes.handler.ParallelMode
import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.network.AnNetwork
import alsderda.advancednodes.policy.CpuOrder
import alsderda.advancednodes.policy.smallestCpuFirst
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.screen.AdvancedHandlerMenu
import alsderda.advancednodes.storage.AdvancedStorage
import alsderda.advancednodes.tag.RecipeTags
import alsderda.advancednodes.tag.TagResolution
import alsderda.advancednodes.upgrade.BlockUpgrade
import alsderda.advancednodes.upgrade.UpgradeTarget
import damien.nodeworks.block.ProcessingHandlerBlock
import damien.nodeworks.block.entity.MultiProcessingHandlerBlockEntity
import damien.nodeworks.block.entity.NetworkControllerBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.config.NodeworksServerConfig
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.MultiProcessingHandlerOpenData
import damien.nodeworks.screen.ProcessingHandlerServerLogic
import damien.nodeworks.script.RecipeIngredient
import damien.nodeworks.script.ServerPolicy
import damien.nodeworks.script.cpu.BlockHandlerRegistry
import damien.nodeworks.script.cpu.CpuFeasibility
import damien.nodeworks.script.cpu.CpuSelection
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.contents.TranslatableContents
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.gamerules.GameRules
import net.neoforged.neoforge.common.util.FakePlayerFactory
import org.slf4j.LoggerFactory

/**
 * In-world checks run by `./gradlew runSmokeServer` on the throwaway world in `run/smoke`,
 * before the server stops. Each check logs `SMOKE PASS` or `SMOKE FAIL`, and the last line is
 * `SMOKE RESULT: <passed> passed, <failed> failed`.
 */
object SmokeScenarios {
    private val logger = LoggerFactory.getLogger("advanced_nodes-smoke")
    private var passed = 0
    private var failed = 0

    fun run(server: MinecraftServer): Boolean {
        passed = 0
        failed = 0
        val level = server.overworld()
        // Every kept walk is compared with a new one a tick later, so a change that nothing
        // reported fails the run even when no scenario trips over it.
        NetworkDiscovery.recheckTicks = 1
        // The world is a new random one each time. In a cold biome, water left in the open would now and then freeze.
        level.gameRules.set(GameRules.RANDOM_TICK_SPEED, 0, server)
        // High in the air at spawn, away from anything the flat world generates.
        val base = BlockPos(0, 200, 0)
        val persisted = base.offset(0, 0, 12)
        if (RandomChecks.alone) {
            scenario("random networks") { RandomChecks.run(server, level, base.offset(0, 0, 200)) }
            return result()
        }
        scenario("mixins applied") { mixinsApplied() }
        scenario("server config") { serverConfig() }
        scenario("CPU order") { cpuOrder() }
        scenario("parallel") {
            val counts = ParallelChecks.run(level, base.offset(20, 0, 0))
            check("one recipe per input card, fourth waits for release", counts == listOf(1, 1, 2)) { counts }
            val slow = ParallelChecks.slowTanks(level, base.offset(20, 0, 0), AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER)
            check("batches spread evenly over machines that take a little at a time", slow == listOf(20, 20, 20)) { slow }
            val viaInterface = ParallelChecks.slowTanks(level, base.offset(20, 0, 0), AnBlocks.ADVANCED_INTERFACE_HANDLER)
            check("Interface Handler spreads batches evenly over slow tanks", viaInterface == listOf(20, 20, 20)) { viaInterface }
            for (block in listOf(AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER, AnBlocks.ADVANCED_INTERFACE_HANDLER)) {
                val fluids = ParallelChecks.twoFluids(level, base.offset(20, 0, 0), block)
                check("a fluid never takes the tank another one of the recipe needs ($block)", fluids == listOf(8_000L, 4_000L, 4_000L, 2_000L)) { fluids }
            }
        }
        scenario("Handlers working in batches") { BatchChecks.run(level, base.offset(0, 0, -12)) }
        scenario("fill-first machine bank") { MachineBankChecks.run(level, base.offset(0, 0, -6), ::place, ::check) }
        if (AdvancedStorage.of(level.getBlockEntity(persisted.east())) != null) {
            // A second run on the same world: only check what the first one saved.
            scenario("reload") { reloadCheck(level, persisted) }
            scenario("node reload") { NodeChecks.reloaded(level, base.offset(0, 0, 40)) }
            scenario("terminal reload") { TerminalChecks.reloaded(level, base.offset(0, 0, 28)) }
            scenario("antenna reload") { AntennaChecks.reloaded(level, base.offset(0, 0, 88)) }
            scenario("micro star reload") { StarChecks.reloaded(server, level, base.offset(0, 0, 312)) }
            scenario("Interface Handler reload") { InterfaceChecks.reloaded(server, level, base.offset(0, 0, 356)) }
            scenario("running order reload") { StockChecks.reloaded(server, level, base.offset(0, 0, 72)) }
        } else {
            scenario("config") { ConfigChecks.run(level) }
            scenario("CPU order setting") { CpuOrderChecks.run(server, level, base.offset(0, 0, 160)) }
            scenario("larger Crafting Buffers") { BufferChecks.run(server, level, base.offset(0, 0, 160)) }
            scenario("set edit keeps foreign keys") { setEditKeepsTag(level) }
            scenario("set tooltips") { setTooltips(level) }
            scenario("storage upgrade") { storageUpgrade(level, base) }
            scenario("handler upgrade") { handlerUpgrade(level, base.offset(0, 0, 4)) }
            scenario("tag routing") { tagRouting(level, base.offset(0, 0, 8)) }
            scenario("survival mining") { mining(level, base.offset(0, 0, 20)) }
            scenario("inline recipe tags") { recipeTagMenu(level) }
            scenario("terminal item list") { TerminalChecks.itemList() }
            scenario("ghost slots") { TerminalChecks.ghostSlots() }
            scenario("patched Nodeworks") { NodeworksChecks.run(server, level, base.offset(0, 0, 104)) }
            scenario("scripts") { ScriptChecks.run(server, level, base.offset(0, 0, 144)) }
            scenario("devices") { DeviceChecks.run(server, level, base.offset(0, 0, 152)) }
            scenario("network state") { NetworkStateChecks.run(server, level, base.offset(0, 0, 120), base.offset(1600, 0, 0)) }
            scenario("advanced terminal") { TerminalChecks.run(level, base.offset(0, 0, 28)) }
            scenario("ordering a new recipe") { TerminalChecks.orderNewRecipe(server, level, base.offset(0, 0, 96)) }
            scenario("reports of failed crafts") { FailedCraftChecks.run(server, level, base.offset(0, 0, 96)) }
            scenario("ghosts in the crafting grid") { TerminalChecks.gridGhosts(server, level, base.offset(0, 0, 96)) }
            scenario("advanced node") { NodeChecks.run(level, base.offset(0, 0, 40)) }
            scenario("cards as items") { CardItemChecks.run(level) }
            scenario("changes to stock") { TransferChecks.stockChanges(server, level, base.offset(0, 0, 256)) }
            scenario("transfer card") { TransferChecks.run(server, level, base.offset(0, 0, 48)) }
            scenario("transfer card, one item") { TransferFocusChecks.run(server, level, base.offset(0, 0, 192)) }
            scenario("transfer card safety") { TransferSafetyChecks.run(server, level, base.offset(0, 0, 240)) }
            scenario("transfer card fluids") { FluidChecks.run(server, level, base.offset(0, 0, 120)) }
            scenario("rule options") { RuleOptionsChecks.run(server, level, base.offset(0, 0, 272)) }
            scenario("crafting with fluids") { FluidCraftChecks.run(server, level, base.offset(0, 0, 136)) }
            scenario("storage meter") { MeterChecks.run(server, level, base.offset(0, 0, 128)) }
            scenario("crafting card") { CraftingCardChecks.run(server, level, base.offset(0, 0, 56)) }
            scenario("Interface Handler") { InterfaceChecks.run(server, level, base.offset(0, 0, 340)) }
            scenario("full storage") { FullStorageChecks.run(server, level, base.offset(0, 0, 168)) }
            scenario("stock manager") { StockChecks.run(server, level, base.offset(0, 0, 64)) }
            scenario("recipe manager") { RecipeManagerChecks.run(server, level, base.offset(0, 0, 328)) }
            scenario("advanced antenna") { AntennaChecks.run(server, level, base.offset(0, 0, 80)) }
            scenario("micro star storage") { StarChecks.run(server, level, base.offset(0, 0, 296)) }
            scenario("network tool") { ToolChecks.run(server, level, base.offset(0, 0, 176)) }
            if (AntennaLinks.available) scenario("ME network as storage") { Ae2StorageChecks.run(server, level, base.offset(0, 0, 112)) }
            if (AntennaLinks.available) scenario("one item of an ME network") { Ae2StorageChecks.oneItemOfMany(server, level, base.offset(0, 0, 192)) }
            if (AntennaLinks.available) scenario("full ME network") { Ae2StorageChecks.fullCell(server, level, base.offset(0, 0, 184)) }
            scenario("random networks") { RandomChecks.run(server, level, base.offset(0, 0, 200)) }
            scenario("antenna reload setup") { AntennaChecks.leave(level, base.offset(0, 0, 88)) }
            scenario("storage and terminal upgrades") { simpleUpgrades(level, base.offset(0, 0, 34)) }
            scenario("reload setup") { reloadSetup(level, persisted) }
            scenario("micro star reload setup") { StarChecks.leave(server, level, base.offset(0, 0, 312)) }
            scenario("Interface Handler reload setup") { InterfaceChecks.leave(server, level, base.offset(0, 0, 356)) }
            // Last, so its order is still running when the server stops.
            scenario("running order setup") { StockChecks.leaveRunning(server, level, base.offset(0, 0, 72)) }
        }
        check("every change to a network was noticed", NetworkDiscovery.missedChanges == NetworkStateChecks.expectedMisses) { NetworkDiscovery.missedChanges }
        return result()
    }

    private fun result(): Boolean {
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

    /** The language key of [text], null for one that isn't translated. */
    internal fun keyOf(text: Component): String? = (text.contents as? TranslatableContents)?.key

    internal fun recipe(level: ServerLevel, item: Item, input: Item, output: Item, tag: String? = null, timeout: Int = 0): ItemStack {
        val stack = ItemStack(item)
        ProcessingSet.setRecipe(
            stack, "", listOf(RecipeIngredient(ItemStack(input), 1)), listOf(RecipeIngredient(ItemStack(output), 1)),
            timeout, registryAccess = level.registryAccess(),
        )
        if (tag != null) AdvancedProcessingSet.setRecipeTag(stack, tag)
        return stack
    }

    internal fun place(level: ServerLevel, pos: BlockPos, state: BlockState) {
        check("placed ${state.block} at $pos", level.setBlock(pos, state, Block.UPDATE_ALL))
    }

    private fun mixinsApplied() {
        // What a dedicated server, or a run without the optional mods, doesn't have.
        ClassChecks.run(absent = listOf("net/minecraft/client", "com/mojang/blaze3d", "mezz/jei", "appeng", "top/theillusivec4"), ::check)
        check("handler block entity carries Advanced state", AdvancedStateHolder::class.java.isAssignableFrom(MultiProcessingHandlerBlockEntity::class.java))
        check("storage block entity carries Advanced state", AdvancedStateHolder::class.java.isAssignableFrom(ProcessingStorageBlockEntity::class.java))
        check("Advanced blocks are Nodeworks' classes", AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER is damien.nodeworks.block.MultiProcessingHandlerBlock &&
            AnBlocks.ADVANCED_PROCESSING_STORAGE is damien.nodeworks.block.ProcessingStorageBlock && AnItems.ADVANCED_PROCESSING_SET is ProcessingSet)
    }

    private fun serverConfig() {
        val value = AnServerConfig.refusedItemRetry
        val before = value.get()
        try {
            value.set(1234)
            AnServerConfig.SPEC.save()
            check("a change in our server config applies", ServerPolicy.current.refusedItemRetryTicks == 1234) { ServerPolicy.current }
            check("Nodeworks reloading its config keeps ours", NodeworksServerConfig.snapshot().refusedItemRetryTicks == 1234)
        } finally {
            value.set(before)
            AnServerConfig.SPEC.save()
        }
    }

    private fun cpu(name: String, buffer: Long, throttle: Float = 1.0f, pos: Long = 0L, accepting: Boolean = true, ticking: Boolean = true) =
        CpuSelection.Candidate(name, CpuSelection.Stats(buffer, throttle, 1, pos), 64, 0L, 0, accepting, ticking)

    private fun needs(count: Long): (Long, Int) -> CpuFeasibility.Result = { cap, _ ->
        if (count > cap) CpuFeasibility.Result(false, "needs $count, holds $cap") else CpuFeasibility.Result(true)
    }

    private fun cpuOrder() {
        fun pick(cpus: List<CpuSelection.Candidate<String>>) = CpuOrder.picking(true) { CpuSelection.select(cpus, needs(64)) }
        val cpus = listOf(cpu("huge", 300_000), cpu("tiny", 32), cpu("small", 1_000))
        check("select takes the smallest CPU that fits", pick(cpus) == CpuSelection.Outcome.Chosen("small")) { pick(cpus) }
        val equal = listOf(cpu("slow", 1_000, throttle = 0.7f, pos = 1), cpu("fast", 1_000, throttle = 1.3f, pos = 2))
        check("equal buffers go to the faster CPU", pick(equal) == CpuSelection.Outcome.Chosen("fast"))
        val busySmall = listOf(cpu("small", 1_000, accepting = false), cpu("big", 300_000))
        check("busy small CPU falls through to the next size", pick(busySmall) == CpuSelection.Outcome.Chosen("big"))
        val far = listOf(cpu("farSmall", 1_000, ticking = false), cpu("big", 300_000))
        check("Nodeworks still skips non-ticking CPUs", pick(far) == CpuSelection.Outcome.Chosen("big"))
        check("off keeps Nodeworks' largest-first order", CpuSelection.select(cpus, needs(64)) == CpuSelection.Outcome.Chosen("huge"))
    }

    private fun setEditKeepsTag(level: ServerLevel) {
        val stack = recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_IRON, Items.IRON_INGOT, "smelting")
        // Re-save through Nodeworks' editor path: the tag must survive.
        ProcessingSet.setRecipe(
            stack, "", listOf(RecipeIngredient(ItemStack(Items.RAW_GOLD), 1)), listOf(RecipeIngredient(ItemStack(Items.GOLD_INGOT), 1)),
            0, registryAccess = level.registryAccess(),
        )
        check("tag survives a recipe edit", AdvancedProcessingSet.getRecipeTag(stack) == "smelting") { AdvancedProcessingSet.getRecipeTag(stack) }
    }

    private fun tooltipKeys(stack: ItemStack): List<String> {
        val lines = ArrayList<Component>()
        @Suppress("DEPRECATION")
        stack.item.appendHoverText(stack, Item.TooltipContext.EMPTY, net.minecraft.world.item.component.TooltipDisplay.DEFAULT, { lines += it }, net.minecraft.world.item.TooltipFlag.NORMAL)
        return lines.mapNotNull { (it.contents as? TranslatableContents)?.key }
    }

    private fun setTooltips(level: ServerLevel) {
        val tagged = recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_IRON, Items.IRON_INGOT, "smelting")
        val untagged = recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_GOLD, Items.GOLD_INGOT)
        val plain = recipe(level, ModItems.PROCESSING_SET, Items.SAND, Items.GLASS)
        check("Advanced set tooltip shows its tag", "tooltip.advanced_nodes.tag" in tooltipKeys(tagged)) { tooltipKeys(tagged) }
        check("untagged Advanced set says so", "tooltip.advanced_nodes.no_tag" in tooltipKeys(untagged)) { tooltipKeys(untagged) }
        check("ordinary set is untouched", tooltipKeys(plain).none { it.startsWith("tooltip.advanced_nodes") }) { tooltipKeys(plain) }
    }

    private fun recipeTagMenu(level: ServerLevel) {
        val player = FakePlayerFactory.getMinecraft(level)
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
        val player = FakePlayerFactory.getMinecraft(level)
        check("miner is in survival", player.gameMode.gameModeForPlayer == net.minecraft.world.level.GameType.SURVIVAL)
        for ((index, pair) in listOf(
            AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER to ModBlocks.MULTI_PROCESSING_HANDLER,
            AnBlocks.ADVANCED_PROCESSING_STORAGE to ModBlocks.PROCESSING_STORAGE,
            AnBlocks.ADVANCED_INSTRUCTION_STORAGE to ModBlocks.INSTRUCTION_STORAGE,
            AnBlocks.ADVANCED_TERMINAL to ModBlocks.INVENTORY_TERMINAL,
            AnBlocks.ADVANCED_NODE to ModBlocks.NODE,
            AnBlocks.ADVANCED_BROADCAST_ANTENNA to ModBlocks.BROADCAST_ANTENNA,
        ).plus(AnBlocks.CRAFTING_BUFFERS.values.map { it to ModBlocks.CRAFTING_STORAGE }).withIndex()) {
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

    private fun storageUpgrade(level: ServerLevel, pos: BlockPos) {
        place(level, pos, ModBlocks.PROCESSING_STORAGE.defaultBlockState())
        val old = level.getBlockEntity(pos) as ProcessingStorageBlockEntity
        val tagged = recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_IRON, Items.IRON_INGOT, "smelting")
        val plain = recipe(level, ModItems.PROCESSING_SET, Items.COBBLESTONE, Items.STONE)
        val taggedId = ProcessingSet.computeRecipeId(tagged, level.registryAccess())
        old.setItem(0, tagged.copy())
        old.setItem(1, plain.copy())

        val rejected = BlockUpgrade.replace(level, pos) { false }
        check("rejected upgrade restores both sets", rejected == BlockUpgrade.Result.Failed &&
            level.getBlockEntity(pos) === old && ItemStack.matches(old.getItem(0), tagged) &&
            ItemStack.matches(old.getItem(1), plain))

        val result = BlockUpgrade.upgrade(level, pos)
        check("storage upgrade", result == BlockUpgrade.Result.Upgraded(UpgradeTarget.PROCESSING_STORAGE)) { result }
        val nowEntity = level.getBlockEntity(pos)
        val advanced = AdvancedStorage.of(nowEntity)
        check("block entity is advanced storage", advanced != null && nowEntity?.type === AnBlockEntities.ADVANCED_PROCESSING_STORAGE) { nowEntity?.type }
        advanced!!
        val now = advanced.entity
        check("storage upgrade keeps its sets", ItemStack.matches(now.getItem(0), tagged) && ItemStack.matches(now.getItem(1), plain))
        check("tag index", advanced.tagIndex() == listOf(TagResolution.Copy(taggedId, "smelting"))) { advanced.tagIndex() }
        check("ordinary and advanced sets both discovered", now.getProcessingApis().size == 2) { now.getProcessingApis() }
        check("no items dropped", level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity::class.java, net.minecraft.world.phys.AABB(pos).inflate(3.0)).isEmpty())
    }

    /** The kit on blocks whose saved data simply moves over. */
    private fun simpleUpgrades(level: ServerLevel, pos: BlockPos) {
        place(level, pos, ModBlocks.INSTRUCTION_STORAGE.defaultBlockState())
        val stack = ItemStack(ModItems.INSTRUCTION_SET)
        damien.nodeworks.card.InstructionSet.setRecipe(stack, List(9) { if (it == 0) "minecraft:oak_log" else "" }, "minecraft:oak_planks", 4, true)
        (level.getBlockEntity(pos) as net.minecraft.world.Container).setItem(3, stack.copy())
        check("instruction storage upgrade", BlockUpgrade.upgrade(level, pos) == BlockUpgrade.Result.Upgraded(UpgradeTarget.INSTRUCTION_STORAGE))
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
        val result = BlockUpgrade.upgrade(level, pos)
        check("handler upgrade", result is BlockUpgrade.Result.Upgraded) { result }
        val nowEntity = level.getBlockEntity(pos)
        val now = AdvancedHandler.of(nowEntity)
        check("block entity is advanced handler", now != null && nowEntity?.type === AnBlockEntities.ADVANCED_MULTI_PROCESSING_HANDLER) { nowEntity?.type }
        now!!
        check("facing kept", level.getBlockState(pos).getValue(ProcessingHandlerBlock.FACING) == Direction.EAST)
        check("ticked recipes kept", now.savedSetNames().contains("some_recipe")) { now.savedSetNames() }
        now.setTagMode(true)
        check("ticked recipes are kept in Tags mode", now.savedSetNames() == listOf("some_recipe") && now.entity.boundSetNames().isEmpty()) { now.savedSetNames() }
        now.setTagMode(false)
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
        check("claim label names the tag", claim == "a handler at ${handlerPos.x}, ${handlerPos.y}, ${handlerPos.z} (label smelting)") { claim }

        fun tagCopper(tag: String) {
            storage.setItem(2, copper.copy().also { AdvancedProcessingSet.setRecipeTag(it, tag) })
            storage.setChanged()
        }
        val longTag = "a".repeat(RecipeTags.MAX_LENGTH)
        tagCopper(longTag)
        handler.setBoundTag(longTag)
        val longClaim = ProcessingHandlerServerLogic.claimedBy(level, named, copperId, NetworkDiscovery.discoverNetwork(level, namedPos.relative(named.backFace)))
        check("a long tag's claim label fits Nodeworks' packets", longClaim != null && "(label aaa" in longClaim && longClaim.length <= MultiProcessingHandlerOpenData.MAX_CLAIM) { longClaim }
        tagCopper("blasting")
        handler.setBoundTag("smelting")

        val diagnosticNames = alsderda.advancednodes.AnHooks.diagnosticNames(handler.entity, handler.entity.boundSetNames())
        val diagnosticLine = alsderda.advancednodes.AnHooks.diagnosticDetail("Not bound")
        check("Diagnostic Tool lists the tag's sets and names the tag", diagnosticNames.toSet() == setOf(ironId, goldId) && diagnosticLine == "Label: smelting (2 sets)") { "$diagnosticNames $diagnosticLine" }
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
        rival.refreshDerived()
        check("the other handler takes over once it is free", BlockHandlerRegistry.find(net, ironId) == rivalPos) { BlockHandlerRegistry.find(net, ironId) }
        rival.setBoundTag("")
        handler.setBoundTag("smelting")

        // A name binding elsewhere wins over the tag.
        check("a name binding made elsewhere is accepted", named.bindSet(goldId))
        handler.refreshDerived()
        check("named set leaves the tag's resolution", handler.resolvedSetNames() == listOf(ironId)) { handler.resolvedSetNames() }
        check("registry routes the named set to its binder", BlockHandlerRegistry.find(net, goldId) == namedPos)

        // Retag and removal.
        val retagged = storage.getItem(0).copy()
        AdvancedProcessingSet.setRecipeTag(retagged, "blasting")
        storage.setItem(0, retagged)
        storage.setChanged()
        handler.refreshDerived()
        check("retagged set leaves the tag", handler.resolvedSetNames().isEmpty() && BlockHandlerRegistry.find(net, ironId) == null) { handler.resolvedSetNames() }
        AdvancedProcessingSet.setRecipeTag(retagged.also { storage.setItem(0, it) }, "smelting")
        storage.setChanged()
        handler.refreshDerived()
        check("set tagged back returns", handler.resolvedSetNames() == listOf(ironId)) { handler.resolvedSetNames() }
        storage.setItem(0, ItemStack.EMPTY)
        storage.setChanged()
        handler.refreshDerived()
        check("removed set is released", handler.resolvedSetNames().isEmpty() && BlockHandlerRegistry.find(net, ironId) == null) { handler.resolvedSetNames() }

        // Switching back to Recipes mode drops the derived claims.
        storage.setItem(0, iron)
        storage.setChanged()
        handler.refreshDerived()
        handler.setTagMode(false)
        check("recipes mode drops tag claims", BlockHandlerRegistry.find(net, ironId) == null)

        handler.setTagMode(true)
        check("tag mode restores claims", BlockHandlerRegistry.find(net, ironId) == handlerPos)

        // A Handler at the same place in another dimension.
        val nether = level.server.getLevel(Level.NETHER)!!
        place(nether, handlerPos, AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER.defaultBlockState())
        nether.removeBlock(handlerPos, false)
        check("a Handler removed at the same place in the Nether frees nothing here", BlockHandlerRegistry.find(net, ironId) == handlerPos)

        val player = FakePlayerFactory.getMinecraft(level)
        player.setPos(handlerPos.center)
        player.containerMenu = player.inventoryMenu
        check("a Handler can't be changed without its screen open", AnNetwork.openHandler(player, handlerPos) == null)
        player.containerMenu = AdvancedHandlerMenu.createServer(98, player.inventory, handler)
        check("it can with it open", AnNetwork.openHandler(player, handlerPos) === handler)
        check("but not another one", AnNetwork.openHandler(player, rivalPos) == null)
        player.setPos(handlerPos.center.add(50.0, 0.0, 0.0))
        check("nor from far away", AnNetwork.openHandler(player, handlerPos) == null)
        player.setPos(handlerPos.center)

        // Removing the handler frees everything it held.
        level.removeBlock(handlerPos, false)
        check("the screen closes with the block", !player.containerMenu.stillValid(player))
        player.containerMenu = player.inventoryMenu
        check("removed handler frees its claims", BlockHandlerRegistry.find(net, ironId) == null)
    }

    private fun reloadSetup(level: ServerLevel, origin: BlockPos) {
        place(level, origin, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
        place(level, origin.east(), AnBlocks.ADVANCED_PROCESSING_STORAGE.defaultBlockState())
        place(level, origin.east(2), AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER.defaultBlockState().setValue(ProcessingHandlerBlock.FACING, Direction.EAST))
        NodeConnectionHelper.propagateNetworkId(level, origin)
        (level.getBlockEntity(origin) as NetworkControllerBlockEntity).smallestCpuFirst = false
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
        check("reload: CPU order kept", !(level.getBlockEntity(origin) as NetworkControllerBlockEntity).smallestCpuFirst)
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
