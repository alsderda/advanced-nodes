package alsderda.advancednodes.smoke

import alsderda.advancednodes.item.OldSets
import alsderda.advancednodes.smoke.LiveNetwork.Companion.LOG
import alsderda.advancednodes.smoke.LiveNetwork.Companion.PLANKS
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.entity.CraftRequesterBlockEntity
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.ExportChestBlockEntity
import damien.nodeworks.block.entity.InstructionStorageBlockEntity
import damien.nodeworks.block.entity.MonitorBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.block.entity.StorageMeterBlockEntity
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.card.TransferCard
import damien.nodeworks.item.CardProgrammerItem
import damien.nodeworks.item.PortableInventoryTerminalItem
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.CardProgrammerMenu
import damien.nodeworks.screen.CraftQueueManager
import damien.nodeworks.screen.InstructionSetScreenHandler
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.screen.NodeBackedSource
import damien.nodeworks.screen.ProcessingSetScreenHandler
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.CraftingRecipeCache
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.RecipeIngredient
import java.lang.ref.WeakReference
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.NonNullList
import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.ListTag
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.ProblemReporter
import net.minecraft.world.Container
import net.minecraft.world.ContainerHelper
import net.minecraft.world.InteractionHand
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.RecipeType
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.storage.TagValueOutput
import net.neoforged.neoforge.common.util.FakePlayerFactory

/** What the Nodeworks patches change and only a running game can show. */
internal object NodeworksChecks {

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        oldSets(level)
        val net = LiveNetwork(server, level, origin)
        net.build(cpu = false)
        savedCards(net)
        recipeCache(net)
        exportChest(net)
        level.removeBlock(net.freePos, false)
        hugeNumber(net)
        fullInventory(net)
        swappedInHand(net)
        whiteChannel()
        net.placeCpu()
        NodeConnectionHelper.propagateNetworkId(level, origin)
        net.run(5)
        bigOrder(net)
        craftRequester(net)
        ownFailure(net)
        reloadedRequester(net)
        circularRecipes(net)
        monitor(server, net)
        lostController(net)
        lostCallback(net)
        net.clear()
    }

    /** What a block full of cards saves is remembered, so it has to notice every change. */
    private fun savedCards(net: LiveNetwork) {
        val level = net.level
        val registries = level.registryAccess()
        val instructions = level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity
        SmokeScenarios.place(level, net.freePos, ModBlocks.PROCESSING_STORAGE.defaultBlockState())
        val processing = level.getBlockEntity(net.freePos) as ProcessingStorageBlockEntity
        processing.setItem(0, ItemStack(ModItems.PROCESSING_SET).also {
            ProcessingSet.setRecipe(
                it, "", listOf(RecipeIngredient(ItemStack(Items.COBBLESTONE), 3)), listOf(RecipeIngredient(ItemStack(Items.STONE), 3)), 0,
                registryAccess = registries,
            )
        })
        val node = level.getBlockEntity(net.origin.east()) as NodeBlockEntity

        fun <T> check(name: String, block: T) where T : BlockEntity, T : Container {
            fun saved() = block.saveWithoutMetadata(registries).getListOrEmpty("Items")
            fun plain(): ListTag = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, registries).also { output ->
                ContainerHelper.saveAllItems(output, NonNullList.withSize(block.containerSize, ItemStack.EMPTY).also { for (i in it.indices) it[i] = block.getItem(i) })
            }.buildResult().getListOrEmpty("Items")
            fun same(what: String) = check("$name saves $what", saved() == plain()) { "${saved()} instead of ${plain()}" }

            val slot = (0 until block.containerSize).first { !block.getItem(it).isEmpty }
            val original = block.getItem(slot).copy()
            same("its cards")
            check("$name has cards to save", saved().size > 0)
            // As /data does. Nobody else may see it.
            saved().getCompoundOrEmpty(0).putInt("Slot", 77)
            same("its cards after someone edited what it saved")
            block.getItem(slot).set(DataComponents.CUSTOM_NAME, Component.literal("Renamed"))
            same("a card renamed in place")
            block.getItem(slot).remove(DataComponents.CUSTOM_NAME)
            same("a card with its name taken off in place")
            block.getItem(slot).grow(2)
            same("a stack that grew in place")
            block.setItem(slot, ItemStack.EMPTY)
            same("nothing for an empty slot")
            block.setItem(slot, original)
            same("a card that was put back")
        }
        check("an Instruction Storage", instructions)
        check("a Processing Storage", processing)
        check("a Node", node)
        level.removeBlock(net.freePos, false)
    }

    private fun hugeNumber(net: LiveNetwork) {
        val card = (net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity).getItem(Direction.UP.ordinal * NodeBlockEntity.SLOTS_PER_SIDE)
        card.set(DataComponents.CUSTOM_NAME, Component.literal("stock_99999999999"))
        NetworkDiscovery.changed(net.level, net.origin.east())
        val name = NetworkDiscovery.discoverNetwork(net.level, net.origin).storageCards.single().alias
        check("a card's name can end in any number", name == "stock_99999999999") { name }
        card.remove(DataComponents.CUSTOM_NAME)
        NetworkDiscovery.changed(net.level, net.origin.east())
    }

    private fun fullInventory(net: LiveNetwork) {
        val level = net.level
        SmokeScenarios.place(level, net.freePos, ModBlocks.INVENTORY_TERMINAL.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val player = FakePlayerFactory.getMinecraft(level)
        player.inventory.clearContent()
        for (i in 0 until 36) player.inventory.setItem(i, ItemStack(Items.STONE, 64))
        player.inventory.setItem(0, ItemStack(LOG, 60))
        val menu = InventoryTerminalMenu.createServer(94, player.inventory, level, NodeBackedSource(level.dimension(), net.freePos), net.freePos)
        val grid = InventoryTerminalMenu.CRAFT_INPUT_START
        menu.slots[grid].set(ItemStack(LOG, 10))
        menu.quickMoveStack(player, grid)
        check("a stack that half fits a full inventory isn't doubled", player.inventory.countItem(LOG) == 64 && menu.slots[grid].item.count == 6) {
            "${player.inventory.countItem(LOG)} and ${menu.slots[grid].item}"
        }
        menu.slots[grid].set(ItemStack.EMPTY)

        player.inventory.clearContent()
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.STONE_SWORD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("mine")) })
        net.storage.setItem(1, ItemStack(Items.STONE_SWORD))
        net.recount()
        val networkId = NetworkDiscovery.discoverNetwork(level, net.origin).networkId
        val crafted = CraftQueueManager.addEntry(player.uuid, networkId, "minecraft:stone_sword", "Stone Sword", 1)
        CraftQueueManager.finishEntry(player.uuid, crafted, true)
        menu.handleQueueExtract(player, crafted.id, 0)
        check("a finished craft hands over the plain item it made", menu.carried.item == Items.STONE_SWORD && !menu.carried.has(DataComponents.CUSTOM_NAME)) { menu.carried }
        menu.carried = ItemStack.EMPTY
        net.storage.clearContent()

        net.storage.setItem(0, ItemStack(LOG, 64))
        net.recount()
        val logs = CraftQueueManager.addEntry(player.uuid, networkId, "minecraft:oak_log", "Oak Log", 64)
        CraftQueueManager.finishEntry(player.uuid, logs, true)
        menu.carried = ItemStack(LOG, 40)
        menu.handleQueueExtract(player, logs.id, 0)
        check("what a hand has no room for of a finished craft stays theirs", menu.carried.count == 64 && logs.availableCount == 40 && net.storage.count(LOG) == 40) {
            "${menu.carried}, ${logs.availableCount} left, ${net.storage.count(LOG)} in storage"
        }
        CraftQueueManager.getQueue(player.uuid).clear()
        net.storage.clearContent()

        fun single() = ItemStack(Items.DIRT).also { it.set(DataComponents.MAX_STACK_SIZE, 1) }
        for (i in 0..2) player.inventory.setItem(i, single())
        menu.carried = single()
        menu.handleCollect(player, "minecraft:dirt")
        check("a double-click gathers no more than stack", menu.carried.count == 1 && player.inventory.countItem(Items.DIRT) == 3) { menu.carried }
        menu.carried = ItemStack.EMPTY

        menu.removed(player)
        player.inventory.clearContent()
        level.removeBlock(net.freePos, false)
    }

    private fun bigOrder(net: LiveNetwork) {
        val player = FakePlayerFactory.getMinecraft(net.level)
        val menu = InventoryTerminalMenu.createServer(93, player.inventory, net.level, NodeBackedSource(net.level.dimension(), net.nodePos), net.nodePos)
        menu.handleCraftRequest(player, "minecraft:oak_planks", 5000)
        val large = CraftingHelper.submit("minecraft:oak_planks", 5000, net.level, NetworkDiscovery.discoverNetwork(net.level, net.nodePos))
        check("an order for thousands says what is missing", "1250" in large.reason.orEmpty()) { large.reason }
        menu.removed(player)
    }

    /** A hotbar key puts another one of the same item into the hand while its screen is open. */
    private fun swappedInHand(net: LiveNetwork) {
        val player = FakePlayerFactory.getMinecraft(net.level)
        val inventory = player.inventory
        inventory.clearContent()
        inventory.selectedSlot = 0
        val cards = listOf(Items.AIR, ModItems.IO_CARD).map { card ->
            ItemStack(ModItems.CARD_PROGRAMMER).also { CardProgrammerItem.setTemplate(it, ItemStack(card)) }
        }
        inventory.setItem(0, cards[1])
        inventory.setItem(9, cards[0])
        val programmer = CardProgrammerMenu(95, inventory, InteractionHand.MAIN_HAND)
        programmer.clicked(programmer.slots.indexOfFirst { it.container === inventory && it.containerSlot == 9 }, 0, ContainerInput.SWAP, player)
        programmer.removed(player)
        val templates = listOf(0, 9).map { CardProgrammerItem.getTemplate(inventory.getItem(it)).item }
        check("a template card stays in its own Card Programmer", templates == listOf(Items.AIR, ModItems.IO_CARD)) { templates }

        inventory.clearContent()
        inventory.setItem(0, ItemStack(ModItems.PORTABLE_INVENTORY_TERMINAL).also {
            PortableInventoryTerminalItem.setInstalledCrystal(it, ItemStack(ModItems.LINK_CRYSTAL))
        })
        val terminal = InventoryTerminalMenu.createServer(96, inventory, net.level, null, null, true) { inventory.getItem(0) }
        terminal.slots[InventoryTerminalMenu.CRAFT_INPUT_START].set(ItemStack(ModItems.PORTABLE_INVENTORY_TERMINAL))
        terminal.clicked(InventoryTerminalMenu.CRAFT_INPUT_START, 0, ContainerInput.SWAP, player)
        terminal.clicked(InventoryTerminalMenu.CRYSTAL_SLOT, 0, ContainerInput.PICKUP, player)
        val crystals = listOf(terminal.carried, PortableInventoryTerminalItem.getInstalledCrystal(terminal.slots[InventoryTerminalMenu.CRAFT_INPUT_START].item))
        check("a Link Crystal stays in its own terminal", crystals.count { it.item == ModItems.LINK_CRYSTAL } == 1) { crystals }
        terminal.slots[InventoryTerminalMenu.CRAFT_INPUT_START].set(ItemStack.EMPTY)
        terminal.carried = ItemStack.EMPTY
        terminal.removed(player)
        inventory.clearContent()

        for (set in listOf(ModItems.INSTRUCTION_SET, ModItems.PROCESSING_SET)) {
            val (opened, other) = List(2) { ItemStack(set) }
            inventory.setItem(0, opened)
            inventory.setItem(9, other)
            val menu = if (set == ModItems.INSTRUCTION_SET) {
                InstructionSetScreenHandler.createHandheld(97, inventory, InteractionHand.MAIN_HAND, opened)
                    .also { it.setRecipeFromStacks(listOf(ItemStack(LOG))) }
            } else {
                ProcessingSetScreenHandler.createHandheld(97, inventory, InteractionHand.MAIN_HAND, opened)
                    .also { it.carried = ItemStack(LOG) }.also { it.applyGhostClick(0, false, false) }.also { it.carried = ItemStack.EMPTY }
            }
            menu.clicked(menu.slots.indexOfFirst { it.container === inventory && it.containerSlot == 9 }, 0, ContainerInput.SWAP, player)
            menu.removed(player)
            val changed = listOf(0, 9).map { !inventory.getItem(it).componentsPatch.isEmpty }
            check("a recipe is saved into the $set it was opened from", changed == listOf(false, true)) { changed }
            inventory.clearContent()
        }
    }

    private fun whiteChannel() {
        val card = ItemStack(ModItems.TRANSFER_CARD)
        TransferCard.setChannelFilter(card, ChannelFilter.Color(DyeColor.WHITE))
        check("a Transfer Card can use the white channel", TransferCard.getChannelFilter(card) == ChannelFilter.Color(DyeColor.WHITE)) { TransferCard.getChannelFilter(card).toNbtInt() }
        TransferCard.setChannelFilter(card, ChannelFilter.All)
        check("and any channel again", TransferCard.getChannelFilter(card) == ChannelFilter.All)
    }

    private fun craftRequester(net: LiveNetwork) {
        val level = net.level
        SmokeScenarios.place(level, net.freePos, ModBlocks.CRAFT_REQUESTER.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val requester = level.getBlockEntity(net.freePos) as CraftRequesterBlockEntity
        requester.target = ItemStack(PLANKS)
        requester.batchSize = 4
        net.storage.setItem(0, ItemStack(LOG, 32))
        net.run(30)
        fun press() {
            level.setBlockAndUpdate(net.freePos.above(), Blocks.REDSTONE_BLOCK.defaultBlockState())
            net.run(13)
            level.removeBlock(net.freePos.above(), false)
        }
        for (i in 1..4) {
            press()
            check("a short signal orders one craft", net.runUntil(3000) { net.storage.count(PLANKS) >= 4 * i } && net.runUntil(3000) { !requester.hasActiveJob }) { "${net.storage.count(PLANKS)} after $i" }
            // Another moment within the second each time.
            net.run(47)
            check("and only one", net.storage.count(PLANKS) == 4 * i && !requester.hasActiveJob) { "${net.storage.count(PLANKS)} after $i" }
        }
        press()
        check("the next is on its way", net.runUntil(40) { requester.hasActiveJob })
        net.reloadCpu()
        check("a craft whose CPU loads anew is finished", net.runUntil(3000) { net.storage.count(PLANKS) == 20 }) { net.storage.count(PLANKS) }
        check("and no longer waited for", net.runUntil(3000) { !requester.hasActiveJob })
        net.run(47)
        press()
        check("so the next can be ordered", net.runUntil(3000) { net.storage.count(PLANKS) == 24 }) { net.storage.count(PLANKS) }
        level.removeBlock(net.freePos, false)
        net.storage.clearContent()
        net.run(40)
    }

    /** Another craft can't be planned while the one of the block under test is stopped. */
    private fun ownFailure(net: LiveNetwork) {
        val level = net.level
        val cpu = level.getBlockEntity(net.origin.east(4)) as CraftingCoreBlockEntity
        fun fails(what: String, active: () -> Boolean, errors: () -> List<String>) {
            check("$what orders", net.runUntil(200, active), errors)
            CraftingHelper.submit("minecraft:bedrock", 1, level, NetworkDiscovery.discoverNetwork(level, net.nodePos))
            cpu.cancelJob()
            check("$what says why its own craft failed", net.runUntil(5) { errors().isNotEmpty() } && errors().single().let { "Cancelled" in it && "bedrock" !in it }, errors)
            level.removeBlock(net.freePos.above(), false)
            level.removeBlock(net.freePos, false)
            net.run(5)
        }
        // The CPU is busy for a while after it delivered.
        net.runUntil(3000) { cpu.scheduler.currentPlan == null }
        net.storage.setItem(0, ItemStack(LOG, 32))
        net.run(30)

        SmokeScenarios.place(level, net.freePos, ModBlocks.CRAFT_REQUESTER.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val requester = level.getBlockEntity(net.freePos) as CraftRequesterBlockEntity
        requester.target = ItemStack(PLANKS)
        requester.batchSize = 64
        level.setBlockAndUpdate(net.freePos.above(), Blocks.REDSTONE_BLOCK.defaultBlockState())
        fails("a Craft Requester", { requester.hasActiveJob }) { requester.errorLines }

        SmokeScenarios.place(level, net.freePos, ModBlocks.STORAGE_METER.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val meter = level.getBlockEntity(net.freePos) as StorageMeterBlockEntity
        meter.target = ItemStack(PLANKS)
        meter.threshold = 64
        fails("a Storage Meter", { meter.hasActiveJob }) { meter.errorLines }

        net.runUntil(3000) { cpu.scheduler.currentPlan == null }
        SmokeScenarios.place(level, net.freePos, ModBlocks.STORAGE_METER.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val stopped = level.getBlockEntity(net.freePos) as StorageMeterBlockEntity
        stopped.target = ItemStack(PLANKS)
        stopped.threshold = 64
        check("another Storage Meter orders", net.runUntil(200) { stopped.hasActiveJob }) { stopped.errorLines }
        stopped.threshold = 0
        net.run(1)
        check("switched off it no longer says that it is crafting", !stopped.hasActiveJob)
        net.runUntil(3000) { cpu.scheduler.currentPlan == null }
        stopped.autocraftEnabled = false
        stopped.threshold = 1
        check("and forgets the CPU of the finished craft when it is on again", net.runUntil(60) { !stopped.saveWithoutMetadata(level.registryAccess()).contains("jobCpu") } && !stopped.hasActiveJob)
        net.runUntil(3000) { cpu.scheduler.currentPlan == null }
        level.removeBlock(net.freePos, false)
        net.storage.clearContent()
        net.run(40)
    }

    private fun reloadedRequester(net: LiveNetwork) {
        val level = net.level
        SmokeScenarios.place(level, net.freePos, ModBlocks.CRAFT_REQUESTER.defaultBlockState())
        // Another CPU, free to take a second order.
        val second = net.origin.south()
        SmokeScenarios.place(level, second, ModBlocks.CRAFTING_CORE.defaultBlockState())
        SmokeScenarios.place(level, second.south(), ModBlocks.CRAFTING_STORAGE.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        fun requester() = level.getBlockEntity(net.freePos) as CraftRequesterBlockEntity
        fun orders() = listOf(net.origin.east(4), second).map { (level.getBlockEntity(it) as CraftingCoreBlockEntity).scheduler }
            .sumOf { listOfNotNull(it.currentPlan).size + it.queuedPlans.size }
        requester().target = ItemStack(PLANKS)
        requester().batchSize = 8
        net.runUntil(3000) { orders() == 0 }
        net.storage.setItem(0, ItemStack(LOG, 32))
        net.run(30)
        for (signal in listOf(true, false)) {
            val with = if (signal) "with its signal on" else "without a signal"
            val before = net.storage.count(PLANKS)
            level.setBlockAndUpdate(net.freePos.above(), Blocks.REDSTONE_BLOCK.defaultBlockState())
            check("a Craft Requester orders before it reloads $with", net.runUntil(100) { requester().hasActiveJob }) { "${requester().errorLines}, signal ${requester().signalActive}, ${orders()} orders" }
            if (!signal) level.removeBlock(net.freePos.above(), false)
            net.reload(net.freePos)
            var most = 0
            check("the craft is finished after a reload $with", net.runUntil(3000) { most = maxOf(most, orders()); net.storage.count(PLANKS) >= before + 8 }) { net.storage.count(PLANKS) }
            check("and only that one was ordered $with", most == 1) { "$most at once" }
            level.removeBlock(net.freePos.above(), false)
            check("the Craft Requester sees that it is done $with", net.runUntil(3000) { !requester().hasActiveJob && orders() == 0 }) { "active ${requester().hasActiveJob}, ${orders()} orders" }
            net.run(60)
        }
        for (pos in listOf(second.south(), second, net.freePos)) level.removeBlock(pos, false)
        net.storage.clearContent()
        net.run(40)
    }

    private fun circularRecipes(net: LiveNetwork) {
        val sets = net.level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity
        fun set(slot: Int, grid: List<String>, output: String, count: Int) =
            sets.setItem(slot, ItemStack(ModItems.INSTRUCTION_SET).also { InstructionSet.setRecipe(it, grid, output, outputCount = count) })
        set(1, List(9) { "minecraft:iron_nugget" }, "minecraft:iron_ingot", 1)
        set(2, listOf("minecraft:iron_ingot") + List(8) { "" }, "minecraft:iron_nugget", 9)
        net.run(5)
        var failure: CraftingHelper.Submission.Rejected? = null
        fun order(item: String, count: Int): Boolean {
            val attempt = CraftingHelper.submit(item, count, net.level, NetworkDiscovery.discoverNetwork(net.level, net.nodePos))
            failure = attempt as? CraftingHelper.Submission.Rejected
            return attempt.result != null
        }
        for (item in listOf("minecraft:iron_ingot", "minecraft:iron_nugget")) {
            check("$item isn't made from itself", !order(item, 1) && failure?.kind == CraftingHelper.Refusal.MISSING) { failure?.reason }
        }
        net.storage.setItem(0, ItemStack(Items.IRON_NUGGET, 5))
        check("a part of what it takes isn't enough either", !order("minecraft:iron_ingot", 1)) { failure?.reason }
        net.storage.setItem(0, ItemStack(Items.IRON_INGOT))
        check("with the other in storage it is made", order("minecraft:iron_nugget", 9) && net.runUntil(3000) { net.storage.count(Items.IRON_NUGGET) == 9 }) { failure?.reason }
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.IRON_BLOCK, 2))
        check("without another recipe there is nothing to make it from", !order("minecraft:iron_ingot", 9)) { failure?.reason }
        set(3, listOf("minecraft:iron_block") + List(8) { "" }, "minecraft:iron_ingot", 9)
        net.run(5)
        net.runUntil(1000) { cpu(net).scheduler.isIdle && !cpu(net).isCrafting }
        check("a later recipe is used when the first can't be made", order("minecraft:iron_ingot", 9) && net.runUntil(3000) { net.storage.count(Items.IRON_INGOT) == 9 }) { failure?.reason }
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.IRON_BLOCK, 1))
        net.runUntil(1000) { cpu(net).scheduler.isIdle && !cpu(net).isCrafting }
        check("so are those of its ingredients", order("minecraft:iron_nugget", 81) && net.runUntil(3000) { net.storage.count(Items.IRON_NUGGET) == 81 }) { failure?.reason }
        for (slot in 1..3) sets.setItem(slot, ItemStack.EMPTY)
        net.storage.clearContent()
        net.run(40)
    }

    private fun cpu(net: LiveNetwork) = net.level.getBlockEntity(net.origin.east(4)) as CraftingCoreBlockEntity

    private fun monitor(server: MinecraftServer, net: LiveNetwork) {
        SmokeScenarios.place(net.level, net.freePos, ModBlocks.MONITOR.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(net.level, net.origin)
        val monitor = net.level.getBlockEntity(net.freePos) as MonitorBlockEntity
        monitor.setTrackedItem("minecraft:cobblestone")
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 5))
        check("a Monitor counts", net.runUntil(100) { monitor.displayCount == 5L }) { monitor.displayCount }
        val showing = net.level.getChunkAt(net.freePos)
        showing.tryMarkSaved()
        monitor.updateDisplayCount(6L)
        check("a Monitor's new count doesn't have its chunk saved", monitor.displayCount == 6L && !showing.isUnsaved)
        // The same coordinates in the Nether are air.
        val nether = server.getLevel(Level.NETHER)!!
        val chunk = ChunkPos.containing(net.freePos)
        nether.setChunkForced(chunk.x, chunk.z, true)
        nether.getChunk(chunk.x, chunk.z)
        check("the Nether is loaded there", nether.isLoaded(net.freePos) && nether.getBlockEntity(net.freePos) == null)
        net.run(45)
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 9))
        check("and goes on while another dimension is loaded", net.runUntil(100) { monitor.displayCount == 9L }) { monitor.displayCount }
        nether.setChunkForced(chunk.x, chunk.z, false)
        net.level.removeBlock(net.freePos, false)
        net.storage.clearContent()
    }

    /** A script's craft that is done, but whose callback a reload lost. */
    private fun lostCallback(net: LiveNetwork) {
        val at = net.origin.east(4)
        fun cpu() = net.level.getBlockEntity(at) as CraftingCoreBlockEntity
        net.runUntil(3000) { !cpu().isCrafting }
        cpu().addToBuffer(ItemStack(PLANKS), 4)
        cpu().setCrafting(true, "planks")
        net.run(50)
        check("a finished craft waits for its script", cpu().isCrafting && net.storage.count(PLANKS) == 0)
        net.reloadCpu()
        check("one whose script is gone puts its items away", net.runUntil(50) { !cpu().isCrafting && net.storage.count(PLANKS) == 4 }) { "${cpu().isCrafting}, ${net.storage.count(PLANKS)}" }
        net.storage.clearContent()
    }

    private fun lostController(net: LiveNetwork) {
        val level = net.level
        fun cpu() = level.getBlockEntity(net.origin.east(4)) as CraftingCoreBlockEntity
        fun waits(what: String, change: () -> Unit, back: () -> Unit) {
            net.storage.clearContent()
            net.storage.setItem(0, ItemStack(LOG))
            net.recount()
            net.runUntil(3000) { !cpu().isCrafting }
            val started = CraftingHelper.submit("minecraft:oak_planks", 4, level, NetworkDiscovery.discoverNetwork(level, net.nodePos))
            check("a craft starts before $what", started.result != null) { started.reason }
            change()
            net.run(3000) // longer than the craft takes
            check("the craft waits when $what", cpu().isCrafting && net.storage.count(PLANKS) == 0) { "${cpu().lastFailureReason}, ${net.storage.count(PLANKS)}" }
            back()
            check("and goes on after $what", net.runUntil(3000) { net.storage.count(PLANKS) == 4 && !cpu().isCrafting }) { "${cpu().lastFailureReason}, ${net.storage.count(PLANKS)}" }
        }
        waits("the controller is taken away", { level.removeBlock(net.origin, false) }) {
            SmokeScenarios.place(level, net.origin, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
            NodeConnectionHelper.propagateNetworkId(level, net.origin)
        }
        waits("a second controller is added", {
            SmokeScenarios.place(level, net.freePos, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
            NodeConnectionHelper.propagateNetworkId(level, net.freePos)
        }) {
            level.removeBlock(net.freePos, false)
            NodeConnectionHelper.propagateNetworkId(level, net.origin)
        }
        net.storage.clearContent()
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
        fun cache() = NetworkInventoryCache.existing(NetworkDiscovery.discoverNetwork(level, net.freePos))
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

        // The bottom of a furnace gives out what it made and takes nothing back.
        val barrel = level.getBlockState(net.storagePos)
        level.removeBlock(net.storagePos, false)
        SmokeScenarios.place(level, net.storagePos, Blocks.FURNACE.defaultBlockState())
        chest.filterRules = listOf("*")
        for (slot in 0 until 9) chest.setItem(slot, ItemStack(Items.COBBLESTONE, 60))
        net.storage.setItem(2, ItemStack(Items.IRON_INGOT, 20))
        net.run(200)
        check("it leaves what it has no room for in a furnace", net.storage.count(Items.IRON_INGOT) == 20) { "${net.storage.count(Items.IRON_INGOT)} left" }
        chest.setItem(0, ItemStack.EMPTY)
        check("and takes it once it has", net.runUntil(200) { chest.count(Items.IRON_INGOT) == 20 } && net.storage.isEmpty)
        empty()
        level.removeBlock(net.storagePos, false)
        level.setBlockAndUpdate(net.storagePos, barrel)
    }
}
