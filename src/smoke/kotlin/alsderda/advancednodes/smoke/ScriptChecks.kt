package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.smoke.LiveNetwork.Companion.PLANKS
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.NetworkControllerBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.block.entity.TerminalBlockEntity
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.card.StorageCard
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.TerminalOpenData
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.BufferKey
import damien.nodeworks.script.BufferSource
import damien.nodeworks.script.CardHandle
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.ItemsHandle
import damien.nodeworks.script.NetworkRateLimits
import damien.nodeworks.script.ProcessingJob
import damien.nodeworks.script.RecipeIngredient
import damien.nodeworks.script.ResumeScheduler
import damien.nodeworks.script.ScriptEngine
import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.alchemy.PotionContents
import net.minecraft.world.item.alchemy.Potions
import net.minecraft.world.item.component.Fireworks
import net.minecraft.world.item.component.ItemContainerContents
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.material.Fluids

/** Scripts moving items in a running network. */
internal object ScriptChecks {
    private const val STRENGTH = """minecraft:potion[minecraft:potion_contents={potion:"minecraft:strength"}]"""

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build()
        store(net, ItemStack(ModItems.STORAGE_CARD))
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("box")) })
        variants(net)
        refusedInsert(net)
        roomForInsert(net)
        craftedIntoCard(net)
        craftedOntoItsStack(net)
        withinStorage(net)
        roomBehindTwoCards(net)
        shapeless(net)
        longTimeout(net)
        busyMachine(net)
        net.clear()
    }

    private fun store(net: LiveNetwork, card: ItemStack) {
        card.set(DataComponents.CUSTOM_NAME, Component.literal("store"))
        (net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity).setStack(Direction.UP, 0, card)
    }

    /** What the script prints. */
    private fun script(net: LiveNetwork, text: String): List<String> {
        // Independent cases run in one server tick and would share its item-moving time limit.
        NetworkRateLimits.clearAll()
        val out = ArrayList<String>()
        val engine = ScriptEngine(net.level, net.nodePos, net.nodePos) { message, _ -> out += message }
        engine.start(mapOf("main" to text))
        engine.stop()
        return out
    }

    private fun potion(kind: net.minecraft.core.Holder<net.minecraft.world.item.alchemy.Potion>) = PotionContents.createItemStack(Items.POTION, kind)
    private fun Container.holds(kind: net.minecraft.core.Holder<net.minecraft.world.item.alchemy.Potion>) =
        (0 until containerSize).sumOf { i -> getItem(i).takeIf { ItemStack.isSameItemSameComponents(it, potion(kind)) }?.count ?: 0 }

    private fun variants(net: LiveNetwork) {
        fun state(out: List<String>) = "healing ${net.target.holds(Potions.HEALING)} and ${net.storage.holds(Potions.HEALING)}, strength ${net.target.holds(Potions.STRENGTH)} and ${net.storage.holds(Potions.STRENGTH)}, printed $out"
        fun insert(call: String): List<String> {
            net.storage.clearContent()
            net.target.clearContent()
            for ((i, kind) in listOf(Potions.HEALING, Potions.STRENGTH, Potions.HEALING).withIndex()) net.target.setItem(i, potion(kind))
            return script(net, "local h = network:get('box'):find('$STRENGTH')\nprint($call)")
        }
        for (call in listOf("network:insert(h)", "network:tryInsert(h)", "network:get('store'):insert(h)", "network:get('store'):tryInsert(h)")) {
            val out = insert(call)
            check("$call moves the potion it was given", net.storage.holds(Potions.STRENGTH) == 1 && net.storage.holds(Potions.HEALING) == 0 && net.target.holds(Potions.HEALING) == 2) { state(out) }
        }
        store(net, ItemStack(ModItems.STORAGE_CARD).also { StorageCard.setNbtFilter(it, StorageCard.Companion.NbtFilter.NO_DATA) })
        for (call in listOf("network:insert(h)", "network:get('store'):insert(h)", "network:get('store'):tryInsert(h)")) {
            val out = insert(call)
            check("$call keeps it out of a card for items without data", net.storage.isEmpty && net.target.holds(Potions.STRENGTH) == 1) { state(out) }
        }
        store(net, ItemStack(ModItems.STORAGE_CARD))
    }

    /** Each of two items would fit, but not both. */
    private fun refusedInsert(net: LiveNetwork) {
        net.storage.clearContent()
        net.target.clearContent()
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 10))
        for (i in 1 until net.storage.containerSize - 1) net.storage.setItem(i, ItemStack(Items.STONE, 64))
        net.target.setItem(0, ItemStack(Items.DIRT, 64))
        net.target.setItem(1, ItemStack(Items.COBBLESTONE, 64))
        val out = script(net, "print(network:insert(network:get('box'):find('*')))")
        check("a refused insert puts back what it moved and nothing else", "false" in out && net.storage.count(Items.COBBLESTONE) == 10 && net.storage.count(Items.DIRT) == 0 &&
            net.target.count(Items.COBBLESTONE) == 64 && net.target.count(Items.DIRT) == 64) {
            "${net.storage.count(Items.COBBLESTONE)} cobblestone and ${net.storage.count(Items.DIRT)} dirt stored, ${net.target.count(Items.COBBLESTONE)} and ${net.target.count(Items.DIRT)} left, printed $out"
        }
        net.storage.clearContent()
        net.target.clearContent()
    }

    /** What counts as room for an insert that moves all or nothing. */
    private fun roomForInsert(net: LiveNetwork) {
        fun rockets(count: Int) = ItemStack(Items.FIREWORK_ROCKET, count).also { it.set(DataComponents.FIREWORKS, Fireworks(2, emptyList())) }
        val rest = net.storage.containerSize - 1
        net.storage.setItem(0, rockets(10))
        for (i in 1..rest) net.storage.setItem(i, ItemStack(Items.STONE, 64))
        net.target.setItem(0, rockets(5))
        var out = script(net, "print(network:insert(network:get('box'):find('minecraft:firework_rocket')))")
        check("items with data go onto their own stack in a full storage", "true" in out && net.storage.getItem(0).count == 15 && net.target.isEmpty) { "${net.storage.getItem(0)}, printed $out" }

        net.storage.clearContent()
        net.target.clearContent()
        store(net, FluidChecks.storageCard("minecraft:cobblestone"))
        net.target.setItem(0, ItemStack(Items.DIRT, 8))
        out = script(net, "print(network:insert(network:get('box'):find('minecraft:dirt')))")
        check("a card that keeps an item out has no room for it", "false" in out && out.any { "only 0 of 8 fit" in it } && net.target.count(Items.DIRT) == 8) { out }
        net.target.clearContent()

        val stored = TestTanks.place(net.level, net.storagePos)
        val source = TestTanks.place(net.level, net.targetPos)
        val node = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        store(net, ItemStack(ModItems.STORAGE_CARD))
        node.setStack(Direction.UP, 1, ItemStack(ModItems.STORAGE_CARD))
        with(TestTanks) {
            stored.put(0, Fluids.LAVA, TestTanks.CAPACITY)
            for ((room, fits) in listOf(500 to false, 1000 to true)) {
                stored.put(1, Fluids.WATER, TestTanks.CAPACITY - room)
                source.put(0, Fluids.WATER, 1000)
                out = script(net, "print(network:insert(network:get('box'):find('\$fluid:minecraft:water')))")
                check("1000 mB into a tank behind two cards with room for $room", "$fits" in out && source.count(Fluids.WATER) == (if (fits) 0 else 1000) &&
                    stored.count(Fluids.WATER) == TestTanks.CAPACITY - (if (fits) 0 else room)) { "${stored.count(Fluids.WATER)} stored, ${source.count(Fluids.WATER)} left, printed $out" }
            }
        }
        node.setStack(Direction.UP, 1, ItemStack.EMPTY)
        SmokeScenarios.place(net.level, net.storagePos, Blocks.BARREL.defaultBlockState())
        SmokeScenarios.place(net.level, net.targetPos, Blocks.BARREL.defaultBlockState())
        net.run(2)
    }

    /** What a script does with the items of a craft it handles. */
    private fun craftedIntoCard(net: LiveNetwork) {
        val level = net.level
        val cpu = level.getBlockEntity(net.origin.east(4)) as CraftingCoreBlockEntity
        fun insert(items: ItemsHandle, how: String): String {
            val card = NetworkDiscovery.discoverNetwork(level, net.origin).storageCards.single()
            return CardHandle.create(card, level).method(how, ItemsHandle.toLuaTable(items)).tojstring()
        }
        val lava = FluidRules.resource(Fluids.LAVA)
        for ((rule, fits) in listOf("minecraft:cobblestone" to false, "minecraft:oak_planks" to true)) for (how in listOf("insert", "tryInsert")) {
            store(net, FluidChecks.storageCard(rule))
            net.storage.clearContent()
            cpu.clearBuffer()
            cpu.addToBuffer(ItemStack(PLANKS), 4)
            val out = insert(ItemsHandle("minecraft:oak_planks", "Oak Planks", 4, 64, false, "minecraft:oak_planks", { null }, level, BufferSource.ofItemId(cpu, "minecraft:oak_planks", 4)), how)
            check("$how of a craft's items into a card for $rule", net.storage.count(PLANKS) == (if (fits) 4 else 0) && cpu.bufferUsed == (if (fits) 0L else 4L)) { "$out, ${net.storage.count(PLANKS)}, ${cpu.bufferUsed}" }
        }
        val tank = TestTanks.place(level, net.storagePos)
        with(TestTanks) {
            for ((rule, fits) in listOf("\$fluid:minecraft:water" to false, "\$fluid:minecraft:lava" to true)) for (how in listOf("insert", "tryInsert")) {
                store(net, FluidChecks.storageCard(rule))
                tank.empty()
                cpu.clearBuffer()
                cpu.addToBuffer(lava.key, 1000)
                val out = insert(ItemsHandle.fromBuffer(lava, 1000, cpu, level), how)
                check("$how of a craft's lava into a card for $rule", tank.count(Fluids.LAVA) == (if (fits) 1000 else 0) && (cpu.bufferUsed == 0L) == fits) { "$out, ${tank.count(Fluids.LAVA)}, ${cpu.bufferUsed}" }
            }
        }
        cpu.clearBuffer()
        SmokeScenarios.place(level, net.storagePos, Blocks.BARREL.defaultBlockState())
        store(net, ItemStack(ModItems.STORAGE_CARD))
    }

    /** In a storage where only the stack of the same item with the same data has room left. */
    private fun craftedOntoItsStack(net: LiveNetwork) {
        val cpu = net.level.getBlockEntity(net.origin.east(4)) as CraftingCoreBlockEntity
        fun rockets(count: Int) = ItemStack(Items.FIREWORK_ROCKET, count).also { it.set(DataComponents.FIREWORKS, Fireworks(2, emptyList())) }
        net.storage.clearContent()
        net.storage.setItem(0, rockets(10))
        for (i in 1 until net.storage.containerSize) net.storage.setItem(i, ItemStack(Items.STONE, 64))
        cpu.clearBuffer()
        cpu.addToBuffer(rockets(1), 5)
        val card = NetworkDiscovery.discoverNetwork(net.level, net.origin).storageCards.single()
        val items = ItemsHandle("minecraft:firework_rocket", "Rocket", 5, 64, true, "minecraft:firework_rocket", { null }, net.level, BufferSource(cpu, BufferKey.of(rockets(1)), 5))
        val out = CardHandle.create(card, net.level).method("insert", ItemsHandle.toLuaTable(items)).tojstring()
        check("a craft's items with data go onto their own stack in a full storage", net.storage.getItem(0).count == 15 && cpu.bufferUsed == 0L) { "$out, ${net.storage.getItem(0)}, ${cpu.bufferUsed} left" }
        cpu.clearBuffer()
        net.storage.clearContent()
    }

    /** Stockers and importers between parts of network storage, the target being the first to take from. */
    private fun withinStorage(net: LiveNetwork) {
        val box = net.node.getStack(Direction.UP, 0).copy()
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD).also {
            it.set(DataComponents.CUSTOM_NAME, Component.literal("fuel"))
            StorageCard.setPriority(it, 5)
            CardChannel.set(it, DyeColor.RED)
        })
        fun run(text: String, stored: Int, target: Int, done: () -> Boolean) {
            net.storage.clearContent()
            net.target.clearContent()
            if (stored > 0) net.storage.setItem(0, ItemStack(Items.COBBLESTONE, stored))
            if (target > 0) net.target.setItem(0, ItemStack(Items.COBBLESTONE, target))
            net.recount()
            val out = ArrayList<String>()
            val engine = ScriptEngine(net.level, net.nodePos, net.nodePos) { message, _ -> out += message }
            engine.start(mapOf("main" to text))
            repeat(60) { engine.tick(PlatformServices.modState.tickCount); net.run(1) }
            engine.stop()
            check(text, done()) { "${net.storage.count(Items.COBBLESTONE)} in storage, ${net.target.count(Items.COBBLESTONE)} in the target, printed $out" }
        }
        for (to in listOf("'fuel'", "network:channel('red')")) {
            run("stocker:from(network):to($to):keep(40):every(5):start()", 64, 30) { net.target.count(Items.COBBLESTONE) == 40 && net.storage.count(Items.COBBLESTONE) == 54 }
        }
        run("importer:from(network:channel('red')):to(network):every(5):start()", 0, 50) { net.target.isEmpty && net.storage.count(Items.COBBLESTONE) == 50 }
        run("importer:from(network):to(network:channel('red')):every(5):start()", 20, 50) { net.storage.isEmpty && net.target.count(Items.COBBLESTONE) == 70 }
        net.node.setStack(Direction.UP, 0, box)
        net.target.clearContent()
        net.run(2)
    }

    /** Two cards on one block, the first of which keeps the item out. */
    private fun roomBehindTwoCards(net: LiveNetwork) {
        val node = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        node.setStack(Direction.UP, 0, FluidChecks.storageCard("minecraft:dirt").also { StorageCard.setPriority(it, 5) })
        node.setStack(Direction.UP, 1, ItemStack(ModItems.STORAGE_CARD))
        val cpu = net.level.getBlockEntity(net.origin.east(4)) as CraftingCoreBlockEntity
        val api = ProcessingStorageBlockEntity.ProcessingApiInfo("smoke", emptyList(), emptyList(), 0)
        val job = ProcessingJob(api, cpu, net.level, ResumeScheduler.scheduler, CraftingHelper.PendingHandlerJob())
        // Internal to Nodeworks, so its name is mangled.
        val room = ProcessingJob::class.java.declaredMethods.single { it.name.startsWith("roomInStorage") && it.parameterTypes[0] == ItemStack::class.java }
            .invoke(job, ItemStack(Items.COBBLESTONE), 32L)
        check("a block has room for an item one of its two cards takes", room == 32L) { room }
        node.setStack(Direction.UP, 1, ItemStack.EMPTY)
        store(net, ItemStack(ModItems.STORAGE_CARD))
    }

    /** `network:shapeless` with items that hold something, leave something over or find no room. */
    private fun shapeless(net: LiveNetwork) {
        val full = ItemStack(Items.SHULKER_BOX).also {
            it.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(listOf(ItemStack(Items.DIAMOND, 7))))
        }
        fun run(what: String, stored: List<ItemStack>, args: String, done: () -> Boolean) {
            net.storage.clearContent()
            stored.forEachIndexed { slot, stack -> net.storage.setItem(slot, stack.copy()) }
            net.recount()
            val out = ArrayList<String>()
            val engine = ScriptEngine(net.level, net.nodePos, net.nodePos) { message, _ -> out += message }
            engine.start(mapOf("main" to "print(network:shapeless($args))"))
            engine.stop()
            val left = (0 until net.storage.containerSize).map(net.storage::getItem).filter { !it.isEmpty && it.item != Items.BEDROCK }
            check("network:shapeless $what", done()) { "$left in storage, printed $out" }
        }
        val dye = "'minecraft:shulker_box', 1, 'minecraft:red_dye', 1"
        run("keeps what is in a shulker box it dyes", listOf(full, ItemStack(Items.RED_DYE)), dye) {
            val box = (0 until net.storage.containerSize).map(net.storage::getItem).singleOrNull { !it.isEmpty }
            box?.item == Items.RED_SHULKER_BOX && box.get(DataComponents.CONTAINER) == full.get(DataComponents.CONTAINER)
        }
        run("takes the empty shulker box first", listOf(full, ItemStack(Items.RED_DYE), ItemStack(Items.SHULKER_BOX)), dye) {
            net.storage.getItem(0).get(DataComponents.CONTAINER) == full.get(DataComponents.CONTAINER) && net.storage.count(Items.RED_SHULKER_BOX) == 1
        }
        run("keeps the bottles", listOf(ItemStack(Items.HONEY_BOTTLE, 4)), "'minecraft:honey_bottle', 4") {
            net.storage.count(Items.HONEY_BLOCK) == 1 && net.storage.count(Items.GLASS_BOTTLE) == 4
        }
        // The empty red box is found first.
        net.target.clearContent()
        net.storage.clearContent()
        listOf(ItemStack(Items.RED_SHULKER_BOX), full, ItemStack(Items.RED_DYE)).forEachIndexed { slot, stack -> net.storage.setItem(slot, stack.copy()) }
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("chest")) })
        net.recount()
        val out = script(net, "network:get('chest'):insert(network:shapeless($dye))")
        val boxes = (0 until net.target.containerSize).map(net.target::getItem).filter { !it.isEmpty }
        check("network:shapeless hands out the very item it made", boxes.singleOrNull()?.get(DataComponents.CONTAINER) == full.get(DataComponents.CONTAINER)) { "$boxes brought, printed $out" }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.target.clearContent()

        val bedrock = List(net.storage.containerSize - 1) { ItemStack(Items.BEDROCK, 64) }
        run("puts the ingredients back when there is no room", listOf(ItemStack(Items.OAK_LOG, 2)) + bedrock, "'minecraft:oak_log', 1") {
            net.storage.count(Items.OAK_LOG) == 2 && net.storage.count(Items.OAK_PLANKS) == 0
        }
        net.storage.clearContent()
    }

    private fun longTimeout(net: LiveNetwork) {
        SmokeScenarios.place(net.level, net.freePos, ModBlocks.TERMINAL.defaultBlockState())
        val terminal = net.level.getBlockEntity(net.freePos) as TerminalBlockEntity
        terminal.markTimedOut("Callback 'recipes(${List(60) { "minecraft:stone" }.joinToString(", ")})' timed out.")
        val sent = runCatching {
            val buf = FriendlyByteBuf(Unpooled.buffer())
            TerminalOpenData.STREAM_CODEC.encode(buf, TerminalOpenData(net.freePos, terminal.getScriptsCopy(), running = false, autoRun = false, layoutIndex = 0, lastError = terminal.lastError))
            TerminalOpenData.STREAM_CODEC.decode(buf).lastError
        }
        check("a terminal opens after a handler for many items timed out", sent.getOrNull()?.startsWith("Callback 'recipes(minecraft:stone") == true) { sent }
        net.level.removeBlock(net.freePos, false)
    }

    /** Handlers of a script that wait for a machine another craft is using. */
    private fun busyMachine(net: LiveNetwork) {
        val level = net.level
        val setsPos = net.origin.south()
        val secondCpu = net.origin.below()
        SmokeScenarios.place(level, setsPos, ModBlocks.PROCESSING_STORAGE.defaultBlockState())
        SmokeScenarios.place(level, net.freePos, ModBlocks.TERMINAL.defaultBlockState())
        SmokeScenarios.place(level, secondCpu.west(), ModBlocks.CRAFTING_STORAGE.defaultBlockState())
        SmokeScenarios.place(level, secondCpu, ModBlocks.CRAFTING_CORE.defaultBlockState())
        val controller = level.getBlockEntity(net.origin) as NetworkControllerBlockEntity
        controller.handlerRetryLimit = 2
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("box")) })
        val sets = level.getBlockEntity(setsPos) as ProcessingStorageBlockEntity
        val (first, second) = listOf(Items.DIRT to Items.DIAMOND, Items.COBBLESTONE to Items.EMERALD).mapIndexed { slot, (from, to) ->
            val set = ItemStack(ModItems.PROCESSING_SET)
            ProcessingSet.setRecipe(set, "", listOf(RecipeIngredient(ItemStack(from), 1)), listOf(RecipeIngredient(ItemStack(to), 1)), 0, registryAccess = level.registryAccess())
            sets.setItem(slot, set)
            ProcessingSet.computeRecipeId(set, level.registryAccess())
        }
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        net.run(5)
        val terminal = level.getBlockEntity(net.freePos) as TerminalBlockEntity
        fun order(item: Item) = BlockCraftSubmitter.submit(level, net.nodePos, ItemStack(item), 1, ChannelFilter.All)
        fun BlockCraftSubmitter.Result.job() = (this as? BlockCraftSubmitter.Result.Submitted)?.pending

        for ((what, wait) in listOf("says it can't yet" to "if box:find('minecraft:dirt') then return false end", "finds no room" to "")) {
            PlatformServices.modState.stopScript(level, net.freePos)
            terminal.setScript("main", """
                local box = network:get('box')
                network:handle('$first', function(job, items) box:insert(items.dirt) job:pull(box) end)
                network:handle('$second', function(job, items) $wait box:insert(items.cobblestone) job:pull(box) end)
            """.trimIndent())
            PlatformServices.modState.startScript(level, net.freePos)
            net.target.clearContent()
            for (slot in 1 until net.target.containerSize) net.target.setItem(slot, ItemStack(Items.BEDROCK, 64))
            net.storage.clearContent()
            net.storage.setItem(0, ItemStack(Items.DIRT))
            net.storage.setItem(1, ItemStack(Items.COBBLESTONE))
            net.run(40)
            val running = order(Items.DIAMOND)
            check("a script's handler fills the machine", net.runUntil(1000) { net.target.count(Items.DIRT) == 1 }) { "$running, ${terminal.lastError}" }
            val waiting = order(Items.EMERALD)
            // Without waiting it gives up after some 700 ticks.
            net.run(1000)
            check("a handler that $what waits while the machine is busy", waiting.job()?.isComplete == false) { "$waiting, ${waiting.job()?.failReason}" }
            net.target.setItem(0, ItemStack(Items.DIAMOND))
            check("and goes on once it is free", net.runUntil(3000) { net.target.count(Items.COBBLESTONE) == 1 && running.job()?.success == true }) { "$running, $waiting, ${waiting.job()?.failReason}" }
            net.target.setItem(0, ItemStack(Items.EMERALD))
            check("until its craft is done", net.runUntil(1000) { waiting.job()?.success == true }) { "$waiting, ${waiting.job()?.failReason}" }
        }
        net.target.setItem(0, ItemStack(Items.BEDROCK, 64))
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE))
        net.run(40)
        val stuck = order(Items.EMERALD)
        check("a machine that is full with nothing running in it still fails the craft", net.runUntil(3000) { stuck.job()?.isComplete == true } && stuck.job()?.success == false) { stuck }

        PlatformServices.modState.stopScript(level, net.freePos)
        for (pos in listOf(net.freePos, setsPos, secondCpu, secondCpu.west())) level.removeBlock(pos, false)
        net.target.clearContent()
        net.storage.clearContent()
    }
}
