package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.CraftMode
import alsderda.advancednodes.card.CraftingCardRuntime
import alsderda.advancednodes.card.CraftingCardSettings
import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.card.TransferType
import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.handler.ParallelMode
import alsderda.advancednodes.meter.AdvancedMeter
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.stock.StockGroup
import alsderda.advancednodes.stock.StockManagerBlockEntity
import alsderda.advancednodes.stock.StockSettings
import alsderda.advancednodes.stock.StockState
import damien.nodeworks.block.ProcessingHandlerBlock
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.block.entity.StorageMeterBlockEntity
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.card.StorageCard
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.platform.FluidStacks
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.resource.FluidIds
import damien.nodeworks.screen.CraftQueueManager
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.screen.NodeBackedSource
import damien.nodeworks.screen.ProcessingSetOpenData
import damien.nodeworks.screen.ProcessingSetScreenHandler
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.RecipeIngredient
import damien.nodeworks.script.RuleOptions
import damien.nodeworks.script.ScriptEngine
import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.Holder
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.NbtOps
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ContainerSynchronizer
import net.minecraft.world.inventory.RemoteSlot
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.alchemy.Potion
import net.minecraft.world.item.alchemy.PotionContents
import net.minecraft.world.item.alchemy.Potions
import net.minecraft.world.level.material.Fluid
import net.minecraft.world.level.material.Fluids
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.transfer.fluid.FluidResource
import net.neoforged.neoforge.transfer.fluid.FluidStacksResourceHandler

/** Recipes that take and make fluids, in a running network whose machine has a tank and slots. */
internal object FluidCraftChecks {
    private val WATER: Fluid = Fluids.WATER
    private val LAVA: Fluid = Fluids.LAVA

    private lateinit var net: LiveNetwork
    private val machine get() = TestTanks.at(net.targetPos)
    private val tank get() = TestTanks.at(tankPos)
    private val tankPos get() = net.origin.east().below()
    private val setsPos get() = net.origin.south()
    private val cpu get() = net.level.getBlockEntity(net.origin.east(4)) as CraftingCoreBlockEntity

    private fun fluid(fluid: Fluid, amount: Int) = RecipeIngredient.of(FluidRules.resource(fluid), amount)
    private fun item(item: Item, count: Int) = RecipeIngredient(ItemStack(item), count)

    private fun recipe(slot: Int, inputs: List<RecipeIngredient>, outputs: List<RecipeIngredient>, substitutions: Boolean = false, anyData: Boolean = false): String {
        val sets = net.level.getBlockEntity(setsPos) as ProcessingStorageBlockEntity
        val set = ItemStack(AnItems.ADVANCED_PROCESSING_SET)
        ProcessingSet.setRecipe(set, "", inputs, outputs, 0, fuzzy = substitutions, registryAccess = net.level.registryAccess(), metadataAny = anyData)
        sets.setItem(slot, set)
        return ProcessingSet.computeRecipeId(set, net.level.registryAccess())
    }

    /** Recipes of the checks before would make the same things. */
    private fun noRecipes() = (net.level.getBlockEntity(setsPos) as ProcessingStorageBlockEntity).clearContent()

    private fun state() = with(TestTanks) {
        "network: water ${tank.count(WATER)}, lava ${tank.count(LAVA)}, ${items(net.storage)}; machine: water ${machine.count(WATER)}, lava ${machine.count(LAVA)}, ${items(net.target)}; " +
            "CPU ${cpu.bufferUsed} points ${cpu.bufferState.contentsByItemId()}; ${cpu.scheduler.currentFailureReason}"
    }

    private fun items(at: Container) = (0 until at.containerSize).map(at::getItem).filter { !it.isEmpty }

    private fun order(fluid: Fluid, amount: Int) =
        BlockCraftSubmitter.submit(net.level, net.nodePos, FluidRules.resource(fluid), amount, ChannelFilter.All)

    private fun order(item: Item, count: Int) =
        BlockCraftSubmitter.submit(net.level, net.nodePos, ItemStack(item), count, ChannelFilter.All)

    private val BlockCraftSubmitter.Result.done get() = (this as? BlockCraftSubmitter.Result.Submitted)?.pending?.let { it.isComplete && it.success } == true

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        net = LiveNetwork(server, level, origin)
        net.build()
        TestTanks.place(level, tankPos)
        (level.getBlockEntity(origin.east()) as NodeBlockEntity).setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        SmokeScenarios.place(level, setsPos, AnBlocks.ADVANCED_PROCESSING_STORAGE.defaultBlockState())
        TestTanks.place(level, net.targetPos, TestTanks.MACHINE)
        NodeConnectionHelper.propagateNetworkId(level, origin)
        net.run(30)
        card()
        orderers()
        variants()
        interchangeable()
        early()
        stockers()
        handler()
        brokenCpu()
        level.removeBlock(setsPos, false)
        net.clear()
    }

    /** What a broken CPU holds goes back into the tank it came from, which may take nothing new. */
    private fun brokenCpu() = with(TestTanks) {
        val stores = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        tank.empty()
        for ((what, card) in listOf("takes it" to ItemStack(ModItems.STORAGE_CARD), "keeps it out" to FluidChecks.storageCard("minecraft:cobblestone"))) {
            stores.setStack(Direction.DOWN, 0, card)
            net.run(25)
            tank.put(0, LAVA, 300)
            cpu.holdUntilRoom(FluidRules.resource(LAVA), 500)
            net.level.removeBlock(net.origin.east(4), false)
            check("fluid in a CPU that is broken goes into a tank whose card $what", tank.count(LAVA) == 800) { tank.count(LAVA) }
            net.placeCpu()
            net.run(5)
        }
        // An empty tank kept free for another fluid, asked first by its priority.
        val spare = net.origin.east().north()
        val other = place(net.level, spare)
        stores.setStack(Direction.DOWN, 0, FluidChecks.storageCard("minecraft:cobblestone"))
        stores.setStack(Direction.NORTH, 0, FluidChecks.storageCard("\$fluid:minecraft:water").also { StorageCard.setPriority(it, 5) })
        net.run(25)
        tank.put(0, LAVA, 300)
        cpu.holdUntilRoom(FluidRules.resource(LAVA), 500)
        net.level.removeBlock(net.origin.east(4), false)
        check("and goes where some of it is already first", tank.count(LAVA) == 800 && other.count(LAVA) == 0) { "${tank.count(LAVA)} and ${other.count(LAVA)}" }
        net.placeCpu()
        stores.setStack(Direction.NORTH, 0, ItemStack.EMPTY)
        net.level.removeBlock(spare, false)
        net.run(5)
        stores.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        tank.empty()
    }

    private fun handle(vararg names: String) {
        net.node.setStack(Direction.UP, 0, ItemStack(AnItems.CRAFTING_CARD).also { CraftingCardSettings.set(it, CraftingCardSettings(names.toList())) })
        net.run(30)
    }

    /** A Crafting Card: 1500 mB of lava and two cobblestone make an obsidian and 250 mB of water. */
    private fun card() = with(TestTanks) {
        val mixed = recipe(0, listOf(fluid(LAVA, 1500), item(Items.COBBLESTONE, 2)), listOf(item(Items.OBSIDIAN, 1), fluid(WATER, 250)))
        handle(mixed)
        val card = (net.node.runtime(Direction.UP, 0) as CraftingCardRuntime).handler
        check("a card on a machine with a tank has no problem", card.problem() == null) { card.problem() }

        tank.put(0, LAVA, 2000)
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 10))
        net.run(30)
        val short = order(Items.OBSIDIAN, 2)
        check("too little fluid is named with its amount", short is BlockCraftSubmitter.Result.Failed && "mB" in short.reason && short.isMissingIngredients) { "$short ${state()}" }

        tank.put(0, LAVA, 10_000)
        net.run(30)
        val job = order(Items.OBSIDIAN, 2)
        check("every started bucket takes one point", cpu.bufferUsed == 7L && cpu.getBufferCount("\$fluid:minecraft:lava") == 3000L && tank.count(LAVA) == 7000) { "$job ${state()}" }
        check("fluid and items go into the machine", net.runUntil(4000) { machine.count(LAVA) == 3000 && net.target.count(Items.COBBLESTONE) == 4 }, ::state)
        machine.empty()
        net.target.clearContent()
        net.target.setItem(0, ItemStack(Items.OBSIDIAN, 2))
        machine.put(0, WATER, 300)
        net.run(100)
        check("a result that isn't complete is waited for", !job.done, ::state)
        machine.put(0, WATER, machine.count(WATER) + 200)
        check("the results come back into storage", net.runUntil(4000) { job.done } && net.runUntil(100) { tank.count(WATER) == 500 && net.storage.count(Items.OBSIDIAN) == 2 }, ::state)
        check("nothing is left behind", cpu.bufferUsed == 0L && machine.count(WATER) == 0 && net.target.isEmpty && tank.count(LAVA) == 7000 && net.storage.count(Items.COBBLESTONE) == 6, ::state)

        handle(recipe(1, listOf(fluid(WATER, 1000)), listOf(fluid(LAVA, 500))))
        // Another ordered from the terminal, with the CPU loading anew while the machine works.
        val player = FakePlayerFactory.getMinecraft(net.level)
        val menu = InventoryTerminalMenu.createServer(98, player.inventory, net.level, NodeBackedSource(net.level.dimension(), net.nodePos), net.nodePos)
        tank.put(1, WATER, 5000)
        net.run(30)
        menu.handleCraftRequest(player, "\$fluid:minecraft:lava", 700)
        check("a terminal orders a fluid, in whole recipes", net.runUntil(4000) { machine.count(WATER) == 2000 }, ::state)
        net.reloadCpu()
        net.run(5)
        machine.empty()
        machine.put(0, LAVA, 1000)
        check("a craft with fluids goes on after a reload", net.runUntil(4000) { tank.count(LAVA) == 8000 && cpu.bufferUsed == 0L && cpu.scheduler.isIdle }, ::state)
        fun queued() = CraftQueueManager.getQueue(player.uuid).singleOrNull { it.itemId == "\$fluid:minecraft:lava" }
        val made = queued()
        check("a finished fluid waits in the terminal's crafting row", made != null && made.isComplete && made.availableCount == 1000) { made }
        net.run(100)
        check("and stays there while the tanks hold it", queued()?.availableCount == 1000) { queued() }
        menu.setCarried(ItemStack.EMPTY)
        menu.handleQueueExtract(player, made?.id ?: 0, 0)
        check("without a bucket it isn't taken", menu.carried.isEmpty && queued()?.availableCount == 1000 && tank.count(LAVA) == 8000) { "${queued()} ${state()}" }
        menu.setCarried(ItemStack(Items.BUCKET))
        menu.handleQueueExtract(player, made?.id ?: 0, 0)
        check("a click fills the carried bucket with it", menu.carried.`is`(Items.LAVA_BUCKET) && queued() == null && tank.count(LAVA) == 7000) { "${menu.carried} ${queued()} ${state()}" }
        check("and the open screen is told", CraftQueueManager.hasSyncPending(player.uuid))
        CraftQueueManager.clearSyncPending(player.uuid)
        buckets(menu, player)
        menu.removed(player)

        // No tank has room for what was made.
        tank.put(0, WATER, CAPACITY)
        tank.put(1, WATER, CAPACITY)
        net.run(30)
        val full = order(LAVA, 1500)
        check("the machine starts", net.runUntil(4000) { machine.count(WATER) == 3000 }) { "$full ${state()}" }
        tank.put(0, WATER, CAPACITY)
        machine.empty()
        machine.put(0, LAVA, 1500)
        net.run(400)
        check("a fluid without room stays, and none is lost", machine.count(LAVA) + cpu.getBufferCount("\$fluid:minecraft:lava") + tank.count(LAVA) == 1500L, ::state)
        tank.put(1, WATER, 0)
        check("and is stored once there is room", net.runUntil(4000) { tank.count(LAVA) == 1500 } && net.runUntil(400) { cpu.bufferUsed == 0L }, ::state)
        reset()
    }

    /** Right-clicks into the terminal's grid with a filled bucket. */
    private fun buckets(menu: InventoryTerminalMenu, player: Player) = with(TestTanks) {
        fun pour(stack: ItemStack) {
            menu.setCarried(stack)
            menu.handleGridClick(player, "", 8)
        }
        fun carries(item: Item) = menu.carried.`is`(item) && menu.carried.count == 1
        player.inventory.clearContent()
        tank.put(0, LAVA, 500)
        tank.put(1, WATER, CAPACITY - 1000)
        pour(ItemStack(Items.WATER_BUCKET))
        check("a bucket is emptied into the network", carries(Items.BUCKET) && tank.count(WATER) == CAPACITY) { "${menu.carried} ${state()}" }
        pour(ItemStack(Items.LAVA_BUCKET, 2))
        check("one of a stack at a time, the empty one goes to the inventory", carries(Items.LAVA_BUCKET) && tank.count(LAVA) == 1500 && player.inventory.countItem(Items.BUCKET) == 1) { "${menu.carried} ${state()}" }
        tank.put(0, LAVA, CAPACITY - 500)
        pour(ItemStack(Items.LAVA_BUCKET))
        check("a bucket that doesn't fit stays full", carries(Items.LAVA_BUCKET) && tank.count(LAVA) == CAPACITY - 500 && net.storage.count(Items.LAVA_BUCKET) == 0) { "${menu.carried} ${state()}" }
        pour(ItemStack(Items.STONE, 2))
        check("an item without a fluid isn't touched", menu.carried.count == 2)
        tank.put(1, WATER, 0)
        pour(ItemStack(Items.COD_BUCKET))
        check("a bucket with a fish in it isn't emptied", carries(Items.COD_BUCKET) && tank.count(WATER) == 0) { "${menu.carried} ${state()}" }
        menu.setCarried(ItemStack.EMPTY)
        player.inventory.clearContent()
    }

    /** Water with a potion in it, as mods have it. */
    private fun potion(potion: Holder<Potion>) =
        FluidStack(WATER, 1, DataComponentPatch.builder().set(DataComponents.POTION_CONTENTS, PotionContents(potion)).build())

    private fun FluidStacksResourceHandler.put(index: Int, fluid: FluidStack, amount: Int) = set(index, FluidResource.of(fluid), amount)

    private fun FluidStacksResourceHandler.count(fluid: FluidStack): Int =
        (0 until size()).sumOf { if (getResource(it) == FluidResource.of(fluid)) getAmountAsInt(it) else 0 }

    /** Fluids that differ only in their data, in amounts a menu can't send as one number. */
    private fun variants() = with(TestTanks) {
        val swift = potion(Potions.SWIFTNESS)
        val healing = potion(Potions.HEALING)
        val swiftId = FluidStacks.idOf(swift)
        val healingId = FluidStacks.idOf(healing)
        fun matches(id: String, rule: String) = FluidRules.matcher(rule, net.level.registryAccess())(id)
        fun variants() = "${tank.count(swift)} and ${tank.count(healing)} stored, ${machine.count(swift)} and ${machine.count(healing)} in the machine, ${cpu.bufferState.contentsByItemId()}, ${state()}"
        check("fluids with different data have ids of their own", setOf(swiftId, healingId, "minecraft:water").size == 3) { "$swiftId $healingId" }
        check("the data can be read back from the id alone", FluidIds.parse(swiftId.removePrefix("minecraft:water"), net.level.registryAccess()) == swift.componentsPatch) { swiftId }
        check("a rule with data matches that fluid only", matches(swiftId, "\$fluid:$swiftId") && !matches(healingId, "\$fluid:$swiftId") && !matches("minecraft:water", "\$fluid:$swiftId"))
        check("a rule without data matches them all", listOf("\$fluid:minecraft:water", "\$fluid:#minecraft:water", "\$fluid:/.*:water/", "\$fluid:*").all { matches(swiftId, it) && matches("minecraft:water", it) })
        val long = FluidStack(WATER, 1, DataComponentPatch.builder().set(DataComponents.CUSTOM_NAME, Component.literal("x".repeat(20_000))).build())
        check("data too long for an id still finds its fluid", FluidStacks.idOf(long).length < 100 && FluidStacks.of(FluidStacks.idOf(long), 1)?.componentsPatch == long.componentsPatch) { FluidStacks.idOf(long).take(100) }

        val swiftness = RecipeIngredient.of(FluidRules.resource(swiftId), 40_000)
        val result = RecipeIngredient.of(FluidRules.resource(healingId), 45_000)
        val name = recipe(2, listOf(swiftness, item(Items.COBBLESTONE, 1)), listOf(result))
        editor((net.level.getBlockEntity(setsPos) as ProcessingStorageBlockEntity).getItem(2))
        handle(name)
        tank.put(0, WATER, 50_000)
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 1))
        net.run(30)
        val plain = BlockCraftSubmitter.submit(net.level, net.nodePos, FluidRules.resource(healingId), 100, ChannelFilter.All)
        check("the plain fluid doesn't stand in for one with data", plain is BlockCraftSubmitter.Result.Failed && plain.isMissingIngredients) { "$plain ${variants()}" }
        tank.put(1, swift, 42_000)
        net.run(30)
        val job = BlockCraftSubmitter.submit(net.level, net.nodePos, FluidRules.resource(healingId), 100, ChannelFilter.All)
        check("the CPU takes the one with the right data", cpu.getBufferCount("\$fluid:$swiftId") == 40_000L && cpu.bufferUsed == 41L && tank.count(swift) == 2000 && tank.count(FluidStack(WATER, 1)) == 50_000) { "$job ${variants()}" }
        net.reloadCpu()
        check("the machine gets it with its data", net.runUntil(4000) { machine.count(swift) == 40_000 }) { "$job ${variants()}" }
        machine.empty()
        machine.put(0, healing, 45_000)
        tank.put(0, WATER, 0)
        check("the result is stored with its data", net.runUntil(4000) { tank.count(healing) == 45_000 } && cpu.bufferUsed == 0L && tank.count(swift) == 2000) { variants() }
        val cache = NetworkInventoryCache.getOrCreate(net.level, net.nodePos)
        check("the terminal lists them apart", net.runUntil(100) { cache.fluidAmount(healingId) == 45_000L && cache.fluidAmount(swiftId) == 2000L } && cache.fluidAmount("minecraft:water") == 0L) { cache.getAllFluidEntries().map { it.info } }

        net.node.setStack(Direction.UP, 0, TransferChecks.card(TransferSettings(TransferMode.STOCK, interval = 1, entries = listOf(TransferSettings.Entry(FluidRules.rule(healingId), 5000)), types = TransferType.entries.toSet())))
        check("a transfer card brings the one it lists", net.runUntil(100) { machine.count(healing) == 5000 } && machine.count(swift) == 0) { variants() }
        tank.put(1, swift, 0)
        reset()
    }

    private val TAG = "advanced_nodes_smoke:hot_or_cold"

    /** Inputs that take any fluid of a tag, or one with any data. */
    private fun interchangeable() = with(TestTanks) {
        val swift = potion(Potions.SWIFTNESS)
        val healing = potion(Potions.HEALING)
        val plain = FluidStack(WATER, 1)
        fun resource(stack: FluidStack) = FluidRules.resource(FluidStacks.idOf(stack))
        fun input(stack: FluidStack, amount: Int) = RecipeIngredient.of(resource(stack), amount)
        fun fluids(at: FluidStacksResourceHandler) = listOf(swift, healing, plain, FluidStack(LAVA, 1)).map { at.count(it) }
        fun state() = "stored ${fluids(tank)}, machine ${fluids(machine)}, ${this@FluidCraftChecks.state()}"
        fun stock(first: FluidStack, amount: Int, second: FluidStack = plain, more: Int = 0) {
            tank.put(0, first, amount)
            tank.put(1, second, more)
            net.run(30)
        }
        /** Waits for [amount] of one fluid in the machine and finishes that recipe. */
        fun work(amount: Int, made: Int): List<Int> {
            net.runUntil(4000) { fluids(machine).sum() == amount }
            val took = fluids(machine)
            machine.empty()
            net.target.setItem(0, ItemStack(Items.OBSIDIAN, made))
            return took
        }
        val obsidian = listOf(item(Items.OBSIDIAN, 1))
        noRecipes()

        val any = recipe(3, listOf(input(swift, 1000)), obsidian, anyData = true)
        handle(any)
        stock(healing, 1500, swift, 600)
        val tooMany = order(Items.OBSIDIAN, 2)
        check("fluids with different data are not mixed for one recipe", tooMany is BlockCraftSubmitter.Result.Failed && tooMany.isMissingIngredients) { "$tooMany ${state()}" }
        val other = order(Items.OBSIDIAN, 1)
        check("Metadata: Any takes a fluid with other data", cpu.bufferState.anyData("\$fluid:minecraft:water") == 1000L && fluids(tank) == listOf(600, 500, 0, 0)) { "$other ${state()}" }
        check("which goes into the machine as it is", work(1000, 1) == listOf(0, 1000, 0, 0) && net.runUntil(4000) { other.done }) { "$other ${state()}" }

        stock(swift, 1300, healing, 1200)
        val both = order(Items.OBSIDIAN, 2)
        check("several kinds are used for several recipes", cpu.bufferUsed == 2L && cpu.bufferState.types == 2) { "$both ${state()}" }
        net.reloadCpu()
        val runs = listOf(work(1000, 1), work(1000, 1))
        check("one at a time", runs.toSet() == setOf(listOf(1000, 0, 0, 0), listOf(0, 1000, 0, 0)) && net.runUntil(4000) { cpu.scheduler.isIdle } && fluids(tank) == listOf(300, 200, 0, 0)) { "$runs ${state()}" }

        stock(plain, 1000, healing, 5000)
        val first = order(Items.OBSIDIAN, 1)
        check("plain ones are used first", fluids(tank) == listOf(0, 5000, 0, 0) && work(1000, 1) == listOf(0, 0, 1000, 0) && net.runUntil(4000) { first.done }) { "$first ${state()}" }

        val exact = recipe(3, listOf(input(plain, 1000)), obsidian)
        handle(exact)
        val refused = order(Items.OBSIDIAN, 1)
        check("Metadata: Exact doesn't take it", refused is BlockCraftSubmitter.Result.Failed && refused.isMissingIngredients) { "$refused ${state()}" }

        val anew = recipe(3, listOf(input(plain, 1000)), obsidian, anyData = true)
        val brew = recipe(4, listOf(item(Items.COBBLESTONE, 1)), listOf(input(healing, 1000)))
        handle(anew, brew)
        stock(plain, 0)
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 1))
        net.run(30)
        val brewed = order(Items.OBSIDIAN, 1)
        check("one with other data is crafted too", net.runUntil(4000) { net.target.count(Items.COBBLESTONE) == 1 }) { "$brewed ${state()}" }
        net.target.clearContent()
        machine.put(1, healing, 1000)
        check("and used", net.runUntil(4000) { cpu.getBufferCount("\$fluid:" + FluidStacks.idOf(healing)) == 1000L || machine.count(healing) == 0 } && work(1000, 1) == listOf(0, 1000, 0, 0) && net.runUntil(4000) { brewed.done }) { "$brewed ${state()}" }
        (net.level.getBlockEntity(setsPos) as ProcessingStorageBlockEntity).setItem(4, ItemStack.EMPTY)

        // Tags.
        val tagged = input(plain, 1000).copy(tag = TAG)
        check("a tag lists what tanks hold", tagged.tagMembers() == listOf("\$fluid:minecraft:water", "\$fluid:minecraft:lava")) { tagged.tagMembers() }
        handle(recipe(3, listOf(tagged), obsidian))
        val set = (net.level.getBlockEntity(setsPos) as ProcessingStorageBlockEntity).getItem(3)
        check("a Set keeps the tag of a fluid", ProcessingSet.getInputs(set, net.level.registryAccess()).single() == tagged) { ProcessingSet.getInputs(set, net.level.registryAccess()) }
        editTag(set.copy())
        stock(FluidStack(LAVA, 1), 2000)
        val off = order(Items.OBSIDIAN, 1)
        check("without Substitutions only the one shown is used", off is BlockCraftSubmitter.Result.Failed && off.isMissingIngredients) { "$off ${state()}" }
        handle(recipe(3, listOf(tagged), obsidian, substitutions = true))
        val lava = order(Items.OBSIDIAN, 1)
        net.reloadCpu()
        check("Substitutions take another fluid of the tag", work(1000, 1) == listOf(0, 0, 0, 1000) && net.runUntil(4000) { cpu.scheduler.isIdle } && tank.count(LAVA) == 1000) { "$lava ${state()}" }
        stock(healing, 1000)
        handle(recipe(3, listOf(tagged), obsidian, substitutions = true, anyData = true))
        val mixed = order(Items.OBSIDIAN, 1)
        check("with any data as well", work(1000, 1) == listOf(0, 1000, 0, 0) && net.runUntil(4000) { mixed.done }) { "$mixed ${state()}" }
        reset()
    }

    private fun editTag(set: ItemStack) {
        val player = FakePlayerFactory.getMinecraft(net.level)
        val held = player.mainHandItem
        player.setItemInHand(InteractionHand.MAIN_HAND, set)
        fun edit(change: ProcessingSetScreenHandler.() -> Unit) = ProcessingSetScreenHandler.createHandheld(96, player.inventory, InteractionHand.MAIN_HAND, set).run {
            change()
            removed(player)
            ProcessingSet.getInputs(set, net.level.registryAccess()).single().tag
        }
        check("the editor keeps it", edit { setTimeout(5) } == TAG)
        check("a tag the fluid isn't in is refused", edit { setInputTag(0, "minecraft:lava") } == null)
        check("one it is in is taken", edit { setInputTag(0, TAG) } == TAG)
        check("and goes with the fluid", edit { setSlotResource(0, FluidRules.resource(LAVA), 1000) } == null)
        player.setItemInHand(InteractionHand.MAIN_HAND, held)
    }

    /** Scripts that keep a fluid in stock. */
    private fun stockers() = with(TestTanks) {
        noRecipes()
        handle(recipe(3, listOf(item(Items.COBBLESTONE, 1)), listOf(fluid(LAVA, 1000))))
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 10))
        net.node.setStack(Direction.UP, 1, ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("box")) })
        val out = ArrayList<String>()
        fun state() = "${this@FluidCraftChecks.state()}, printed $out"
        fun script(text: String, during: (run: (Int, () -> Boolean) -> Boolean) -> Unit) {
            out.clear()
            net.recount()
            val engine = ScriptEngine(net.level, net.nodePos, net.nodePos) { message, _ -> out += message }
            engine.start(mapOf("main" to text))
            during { max, done -> net.runUntil(max) { engine.tick(PlatformServices.modState.tickCount); done() } }
            engine.stop()
        }
        val lava = "\$fluid:minecraft:lava"
        tank.put(0, LAVA, 500)
        script("stocker:ensure('$lava'):to(network):keep(2000):every(5):start()") { run ->
            check("a stocker crafts the fluid that is missing", run(4000) { net.target.count(Items.COBBLESTONE) == 2 }) { state() }
            net.target.clearContent()
            machine.put(0, LAVA, 2000)
            check("which goes into the network", run(4000) { tank.count(LAVA) == 2500 && cpu.scheduler.isIdle }) { state() }
            run(200) { false }
            check("and then crafts no more", net.storage.count(Items.COBBLESTONE) == 8 && net.target.isEmpty && cpu.scheduler.isIdle) { state() }
        }
        tank.put(0, LAVA, 30_000)
        for (how in listOf("ensure('$lava')", "craft('$lava')", "from(network):filter('$lava')")) {
            machine.empty()
            tank.put(0, LAVA, 30_000)
            script("stocker:$how:to('box'):keep(20000):every(5):start()") { run ->
                run(100) { false }
                check("a stocker with $how fills a tank from stock, without crafting", machine.count(LAVA) == 20_000 && tank.count(LAVA) == 10_000 && net.storage.count(Items.COBBLESTONE) == 8) { state() }
            }
        }
        for (what in listOf("ensure", "craft")) {
            machine.empty()
            repeat(2) { machine.put(it, Fluids.WATER, 1000) }
            tank.put(0, LAVA, 5000)
            script("stocker:$what('$lava'):to('box'):keep(4000):every(5):start()") { run ->
                run(300) { false }
                check("a stocker with $what doesn't craft for a tank with no room for the fluid", tank.count(LAVA) == 5000 && net.storage.count(Items.COBBLESTONE) == 8 && cpu.scheduler.isIdle) { state() }
                tank.empty()
                run(300) { false }
                check("nor with none in stock", net.storage.count(Items.COBBLESTONE) == 8 && cpu.scheduler.isIdle) { state() }
                machine.empty()
                tank.put(0, LAVA, 5000)
                tank.gives = false
                run(300) { false }
                check("nor when the one in stock can't be taken out", net.storage.count(Items.COBBLESTONE) == 8 && cpu.scheduler.isIdle) { state() }
                tank.gives = true
                machine.empty()
                repeat(2) { tank.put(it, Fluids.WATER, TestTanks.CAPACITY) }
                run(300) { false }
                check("nor when network storage has no room for it on the way", net.storage.count(Items.COBBLESTONE) == 8 && cpu.scheduler.isIdle) { state() }
            }
            script("stocker:$what('$lava'):to(network):keep(4000):every(5):start()") { run ->
                run(300) { false }
                check("a stocker with $what doesn't craft for a network with no room for the fluid", net.storage.count(Items.COBBLESTONE) == 8 && cpu.scheduler.isIdle) { state() }
            }
            tank.empty()
            script("stocker:$what('$lava'):except('$lava'):to(network):keep(4000):every(5):start()") { run ->
                run(300) { false }
                check("nor one with $what that leaves out what it crafts", out.any { "leaves out" in it } && net.storage.count(Items.COBBLESTONE) == 8 && cpu.scheduler.isIdle) { state() }
            }
        }
        // A batch is bigger than the room there is.
        tank.put(0, LAVA, TestTanks.CAPACITY - 1000)
        tank.put(1, Fluids.WATER, TestTanks.CAPACITY)
        script("stocker:ensure('$lava'):to(network):keep(${TestTanks.CAPACITY}):batch(16000):every(5):start()") { run ->
            check("a batch of a fluid is only as big as the room for it", run(1000) { net.target.count(Items.COBBLESTONE) == 1 } && !run(100) { net.target.count(Items.COBBLESTONE) > 1 }) { state() }
            net.target.clearContent()
            machine.put(0, LAVA, 1000)
            run(1000) { cpu.scheduler.isIdle }
        }
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 8))
        // A recipe makes more than there is room for.
        tank.put(0, LAVA, TestTanks.CAPACITY - 300)
        tank.put(1, Fluids.WATER, TestTanks.CAPACITY)
        script("stocker:ensure('$lava'):to(network):keep(${TestTanks.CAPACITY}):every(5):start()") { run ->
            run(1000) { net.target.count(Items.COBBLESTONE) == 1 }
            net.target.clearContent()
            machine.put(0, LAVA, 1000)
            check("a craft that makes more than fits is held in the CPU", run(1000) { tank.count(LAVA) == TestTanks.CAPACITY && cpu.scheduler.isIdle } && cpu.getBufferCount(lava) == 700L) { state() }
            tank.put(0, LAVA, TestTanks.CAPACITY - 300)
            run(200) { false }
            check("and used up before more is crafted", net.storage.count(Items.COBBLESTONE) == 7 && tank.count(LAVA) == TestTanks.CAPACITY && cpu.getBufferCount(lava) == 400L) { state() }
        }
        tank.empty()
        net.runUntil(200) { cpu.getBufferCount(lava) == 0L }
        tank.empty()
        val stores = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        val storeCard = stores.getStack(Direction.DOWN, 0).copy()
        stores.setStack(Direction.DOWN, 0, FluidChecks.storageCard("minecraft:cobblestone"))
        machine.empty()
        net.run(25)
        script("stocker:ensure('$lava'):to('box'):keep(4000):every(5):start()") { run ->
            run(100) { false }
            check("a stocker says once that network storage has no tank for the fluid", out.count { "No Storage Card has a tank" in it } == 1 && cpu.scheduler.isIdle) { state() }
        }
        stores.setStack(Direction.DOWN, 0, storeCard)
        net.run(25)
        // The target is another block of the tank network storage has.
        machine.empty()
        tank.put(0, LAVA, 6000)
        TestTanks.sides[net.targetPos to Direction.DOWN] = tank
        script("stocker:ensure('$lava'):to('box'):keep(8000):every(5):start()") { run ->
            check("a tank isn't filled from itself, so what it lacks is crafted", run(1000) { net.target.count(Items.COBBLESTONE) == 2 }) { state() }
            TestTanks.sides.clear()
            net.target.clearContent()
            machine.put(0, LAVA, 2000)
            run(1000) { cpu.scheduler.isIdle }
        }
        net.node.setStack(Direction.UP, 1, ItemStack.EMPTY)
        net.storage.clearContent()
        reset()
    }

    /** What is done is handed over while the rest is made. */
    private fun early() = with(TestTanks) {
        val healing = potion(Potions.HEALING)
        val healingId = FluidStacks.idOf(healing)
        val player = FakePlayerFactory.getMinecraft(net.level)
        val menu = InventoryTerminalMenu.createServer(98, player.inventory, net.level, NodeBackedSource(net.level.dimension(), net.nodePos), net.nodePos)
        noRecipes()
        handle(recipe(3, listOf(fluid(LAVA, 1000)), listOf(RecipeIngredient.of(FluidRules.resource(healingId), 500))))
        tank.put(0, LAVA, 4000)
        net.run(30)
        menu.handleCraftRequest(player, "\$fluid:$healingId", 2000)
        fun queued() = CraftQueueManager.getQueue(player.uuid).singleOrNull { it.itemId == "\$fluid:$healingId" }
        fun state() = "${queued()} ${tank.count(healing)} stored, ${machine.count(healing)} in the machine, ${this@FluidCraftChecks.state()}"
        check("the machine has it all", net.runUntil(4000) { machine.count(LAVA) == 4000 }, ::state)
        machine.empty()
        machine.put(0, healing, 700)
        check("a part that is done is stored while the rest is made", net.runUntil(400) { tank.count(healing) == 700 } && !cpu.scheduler.isIdle && queued()?.let { !it.isComplete && it.availableCount == 700 } == true, ::state)
        machine.put(0, healing, 2300)
        check("a machine's extra fluid is stored too", net.runUntil(4000) { tank.count(healing) == 3000 } && machine.count(healing) == 0, ::state)
        net.runUntil(4000) { cpu.scheduler.isIdle }
        net.run(100)
        check("a fluid no bucket holds stays in the crafting row as well", queued()?.let { it.isComplete && it.availableCount == 2000 } == true, ::state)
        menu.setCarried(ItemStack(Items.BUCKET))
        menu.handleQueueExtract(player, queued()?.id ?: 0, 0)
        check("and a click does nothing to it", menu.carried.`is`(Items.BUCKET) && queued()?.availableCount == 2000 && tank.count(healing) == 3000, ::state)
        menu.setCarried(ItemStack.EMPTY)
        tank.empty()
        tank.put(0, LAVA, 1000)
        net.run(30)
        BlockCraftSubmitter.submit(net.level, net.nodePos, FluidRules.resource(healingId), 500, ChannelFilter.All)
        net.runUntil(4000) { machine.count(LAVA) == 1000 }
        machine.empty()
        machine.put(0, healing, 500)
        net.runUntil(400) { machine.count(healing) == 0 }
        machine.put(0, healing, 250)
        check("what comes out late is stored as well", net.runUntil(100) { machine.count(healing) == 0 } && net.runUntil(400) { tank.count(healing) == 750 }, ::state)
        menu.removed(player)
        CraftQueueManager.getQueue(player.uuid).clear()
        reset()
    }

    /** The Processing Set editor on both sides, with only what vanilla sends in between. */
    private fun editor(set: ItemStack) {
        val player = FakePlayerFactory.getMinecraft(net.level)
        val registries = net.level.registryAccess()
        val server = ProcessingSetScreenHandler.createHandheld(97, player.inventory, InteractionHand.MAIN_HAND, set)
        val data = ProcessingSetOpenData("", ProcessingSet.getInputs(set, registries), ProcessingSet.getInputPositions(set), ProcessingSet.getOutputs(set, registries), ProcessingSet.getOutputPositions(set), 0, false, false)
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), registries)
        ProcessingSetOpenData.STREAM_CODEC.encode(buf, data)
        val client = ProcessingSetScreenHandler.clientFactory(97, player.inventory, ProcessingSetOpenData.STREAM_CODEC.decode(buf))
        server.setSynchronizer(object : ContainerSynchronizer {
            override fun createSlot() = RemoteSlot.PLACEHOLDER
            override fun sendInitialData(menu: AbstractContainerMenu, items: List<ItemStack>, carried: ItemStack, data: IntArray) = data.forEachIndexed { i, n -> client.setData(i, n.toShort().toInt()) }
            override fun sendSlotChange(menu: AbstractContainerMenu, slot: Int, stack: ItemStack) = Unit
            override fun sendCarriedChange(menu: AbstractContainerMenu, stack: ItemStack) = Unit
            override fun sendDataChange(menu: AbstractContainerMenu, id: Int, value: Int) = client.setData(id, value.toShort().toInt())
        })
        check("the editor shows a large amount and the data", client.inputCounts[0] == 40_000 && client.outputCounts[0] == 45_000 && client.resources[0] == server.resources[0]) { "${client.inputCounts.toList()} ${client.resources.toList()}" }
        for (n in listOf(1, 32_768, 65_535, 65_536, 123_456_789, ProcessingSetScreenHandler.MAX_COUNT)) {
            server.setInputCount(1, n)
            server.broadcastChanges()
            check("$n arrives as it is", client.inputCounts[1] == n) { client.inputCounts[1] }
        }
    }

    private fun reset() = with(TestTanks) {
        net.runUntil(2000) { cpu.scheduler.isIdle }
        tank.empty()
        machine.empty()
        net.storage.clearContent()
        (net.level.getBlockEntity(net.targetPos) as? Container)?.clearContent()
        net.run(30)
    }

    /** What orders fluids: Stock Manager, Storage Meter and Transfer Card. Water makes half as much lava, the machine is instant. */
    private fun orderers() = with(TestTanks) {
        val level = net.level
        fun work() {
            val water = machine.count(WATER) / 1000 * 1000
            if (water == 0) return
            machine.put(0, WATER, 0)
            machine.put(1, LAVA, machine.count(LAVA) + water / 2)
        }
        fun until(max: Int, done: () -> Boolean) = net.runUntil(max) { work(); done() }
        tank.put(0, WATER, 30_000)

        SmokeScenarios.place(level, net.freePos, AnBlocks.STOCK_MANAGER.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val stock = level.getBlockEntity(net.freePos) as StockManagerBlockEntity
        val lava = CraftTarget(FluidRules.resource(LAVA))
        val settings = StockSettings(listOf(StockGroup(1, "Fluids", stock = 3, batch = 2, items = listOf(lava))))
        val ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        check("a group with a fluid survives saving", StockSettings.CODEC.parse(ops, StockSettings.CODEC.encodeStart(ops, settings).getOrThrow()).getOrThrow() == settings)
        stock.change(settings)
        check("a fluid is kept in stock, counted in buckets", until(6000) { tank.count(LAVA) >= 3000 && stock.status(lava)?.state == StockState.STOCKED } && tank.count(LAVA) == 4000 && tank.count(WATER) == 22_000) {
            "${stock.status(lava)?.state} ${stock.status(lava)?.problem} ${state()}"
        }
        level.removeBlock(net.freePos, false)
        net.run(5)

        SmokeScenarios.place(level, net.freePos, AnBlocks.ADVANCED_STORAGE_METER.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val meter = AdvancedMeter.of(level.getBlockEntity(net.freePos))!!
        meter.settings = meter.settings.of("minecraft:lava").copy(threshold = 5500, autocraft = true)
        check("a meter crafts its fluid", until(6000) { tank.count(LAVA) >= 5500 && !(level.getBlockEntity(net.freePos) as StorageMeterBlockEntity).hasActiveJob } && tank.count(LAVA) == 5500) {
            "${meter.entity.errorLines} ${state()}"
        }
        level.removeBlock(net.freePos, false)

        // A card on the same node's other side, into a tank of its own.
        val out = net.nodePos.below()
        val block = place(level, out)
        fun transfer(mode: CraftMode, amount: Int) = net.node.setStack(Direction.DOWN, 0, TransferChecks.card(TransferSettings(
            TransferMode.STOCK, mode, interval = 1, entries = listOf(FluidChecks.rule("\$fluid:minecraft:lava", amount)), types = setOf(TransferType.FLUID))))
        transfer(CraftMode.MISSING, 7000)
        check("a card crafts the fluid storage lacks", until(6000) { block.count(LAVA) == 7000 } && tank.count(LAVA) == 0) { "${block.count(LAVA)} in the block, ${net.node.runtime(Direction.DOWN, 0)?.problem()}, ${state()}" }
        block.empty()
        tank.put(1, LAVA, 2000)
        transfer(CraftMode.ALWAYS, 1000)
        check("always craft leaves what is stored", until(6000) { block.count(LAVA) == 1000 } && tank.count(LAVA) == 2000) { "${block.count(LAVA)} in the block, ${net.node.runtime(Direction.DOWN, 0)?.problem()}, ${state()}" }
        for (mode in listOf(CraftMode.MISSING, CraftMode.ALWAYS)) {
            net.node.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
            until(4000) { !cpu.isCrafting }
            block.empty()
            val lavaBefore = if (mode == CraftMode.MISSING) 0 else 2000
            tank.put(1, if (lavaBefore == 0) Fluids.EMPTY else LAVA, lavaBefore)
            net.run(25)
            val water = tank.count(WATER)
            net.node.setStack(Direction.DOWN, 0, TransferChecks.card(TransferSettings(TransferMode.STOCK, mode, interval = 1, types = setOf(TransferType.FLUID), entries = listOf(
                FluidChecks.rule("\$fluid:minecraft:lava", 1000), TransferSettings.Entry("\$fluid:minecraft:lava", 1, RuleOptions(except = true))))))
            until(600) { false }
            check("$mode makes no fluid that another rule leaves out", block.count(LAVA) == 0 && tank.count(LAVA) == lavaBefore && tank.count(WATER) == water) { "${block.count(LAVA)} in the block, ${state()}" }
        }
        net.node.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        for (mode in listOf(CraftMode.MISSING, CraftMode.ALWAYS)) {
            block.empty()
            block.put(0, LAVA, 500)
            tank.put(1, LAVA, 2000)
            net.run(25)
            net.node.setStack(Direction.DOWN, 0, TransferChecks.card(TransferSettings(TransferMode.STOCK, mode, interval = 1,
                types = setOf(TransferType.FLUID), entries = listOf(
                    TransferSettings.Entry("\$fluid:#minecraft:lava", 500, RuleOptions(keep = 2000)),
                    FluidChecks.rule("\$fluid:minecraft:lava", 1500)))))
            check("$mode crafts lava covered by a Keep rule", until(6000) { block.count(LAVA) == 1500 } && tank.count(LAVA) == 2000) {
                "${block.count(LAVA)} in the block, ${state()}"
            }
            net.node.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
            until(4000) { !cpu.isCrafting }
        }
        // The tank to fill is in storage too, through another of its blocks.
        val joined = net.origin.east().north()
        TestTanks.extend(level, out, joined)
        (level.getBlockEntity(net.origin.east()) as NodeBlockEntity).setStack(Direction.NORTH, 0, ItemStack(ModItems.STORAGE_CARD))
        block.put(0, LAVA, 4000)
        tank.put(1, LAVA, 3000)
        net.run(25)
        net.node.setStack(Direction.DOWN, 0, TransferChecks.card(TransferSettings(TransferMode.STOCK, CraftMode.MISSING, interval = 1, types = setOf(TransferType.FLUID),
            entries = listOf(TransferSettings.Entry("\$fluid:minecraft:lava", 5000, RuleOptions(keep = 3000))))))
        check("craft missing doesn't count the tank it fills", until(6000) { block.count(LAVA) == 5000 } && tank.count(LAVA) == 3000) { "${block.count(LAVA)} in the block, ${net.node.runtime(Direction.DOWN, 0)?.problem()}, ${state()}" }
        (level.getBlockEntity(net.origin.east()) as NodeBlockEntity).setStack(Direction.NORTH, 0, ItemStack.EMPTY)
        level.removeBlock(joined, false)
        net.node.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        reset()
        block.empty()
        TestTanks.set(tankPos, TestTanks.Tank(compartments = 3))
        val named = FluidStack(LAVA, 1, DataComponentPatch.builder().set(DataComponents.CUSTOM_NAME, Component.literal("keep")).build())
        tank.put(0, named, 2000)
        tank.put(1, WATER, 2000)
        net.run(30)
        transfer(CraftMode.ALWAYS, 1000)
        check("always craft takes only the lava the recipe makes",
            until(6000) { block.count(LAVA) == 1000 } && block.count(named) == 0 && tank.count(named) == 2000) {
            "${block.count(named)} named at target, ${net.node.runtime(Direction.DOWN, 0)?.problem()}, ${state()}"
        }
        net.node.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        reset()
        TestTanks.set(tankPos, TestTanks.Tank())
        (level.getBlockEntity(setsPos) as ProcessingStorageBlockEntity).setItem(1, ItemStack.EMPTY)
        block.empty()
        tank.put(0, LAVA, 2000)
        net.run(30)
        transfer(CraftMode.ALWAYS, 1000)
        net.run(400)
        check("always craft leaves stored lava alone without a recipe", tank.count(LAVA) == 2000 && block.count(LAVA) == 0, ::state)
        net.node.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        level.removeBlock(out, false)
        reset()
    }

    /** An Advanced Multi-Processing Handler whose own network has a machine for inputs and a tank for outputs. */
    private fun handler() = with(TestTanks) {
        val level = net.level
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.run(5)
        val pos = setsPos.south()
        val front = pos.south()
        val into = front.east()
        val outOf = front.west()
        SmokeScenarios.place(level, pos, AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER.defaultBlockState().setValue(ProcessingHandlerBlock.FACING, Direction.SOUTH))
        SmokeScenarios.place(level, front, ModBlocks.NODE.defaultBlockState())
        val input = place(level, into, MACHINE)
        val output = place(level, outOf)
        val node = level.getBlockEntity(front) as NodeBlockEntity
        fun card(color: DyeColor) = ItemStack(ModItems.STORAGE_CARD).also { CardChannel.set(it, color) }
        node.setStack(Direction.EAST, 0, card(DyeColor.BLUE))
        node.setStack(Direction.WEST, 0, card(DyeColor.RED))
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val handler = AdvancedHandler.of(level.getBlockEntity(pos))!!
        val slots = level.getBlockEntity(into) as Container
        val name = recipe(0, listOf(fluid(LAVA, 1500), item(Items.COBBLESTONE, 2)), listOf(fluid(WATER, 250)))
        handler.entity.bindSet(name)
        net.run(30)
        for (mode in ParallelMode.entries) {
            handler.setParallelMode(mode)
            tank.put(0, LAVA, 5000)
            net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 4))
            net.run(30)
            val job = order(WATER, 500)
            check("the Handler fills a machine with fluid and items ($mode)", net.runUntil(4000) { input.count(LAVA) == 3000 && slots.count(Items.COBBLESTONE) == 4 }) {
                "$job, machine ${input.count(LAVA)} ${items(slots)}, ${state()}"
            }
            input.empty()
            slots.clearContent()
            output.put(0, WATER, 500)
            check("and collects the fluid it makes ($mode)", net.runUntil(4000) { job.done } && net.runUntil(100) { tank.count(WATER) == 500 } && output.count(WATER) == 0, ::state)
            reset()
        }
        for (at in listOf(into, outOf, front, pos)) level.removeBlock(at, false)
    }
}
