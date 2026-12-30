package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.card.CraftingCardRuntime
import alsderda.advancednodes.card.CraftingCardSettings
import alsderda.advancednodes.craft.CraftOrder
import alsderda.advancednodes.craft.CraftProblems
import alsderda.advancednodes.network.StockActionPayload
import alsderda.advancednodes.network.StockViewPayload
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.smoke.LiveNetwork.Companion.LOG
import alsderda.advancednodes.smoke.LiveNetwork.Companion.PLANKS
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.stock.Craftables
import alsderda.advancednodes.stock.StockAction
import alsderda.advancednodes.stock.StockGroup
import alsderda.advancednodes.stock.StockManagerBlockEntity
import alsderda.advancednodes.stock.StockRules
import alsderda.advancednodes.stock.StockSettings
import alsderda.advancednodes.stock.StockState
import alsderda.advancednodes.stock.StockView
import alsderda.advancednodes.stock.StockViewer
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.InstructionStorageBlockEntity
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.script.ScriptEngine
import damien.nodeworks.block.entity.TerminalBlockEntity
import damien.nodeworks.script.cpu.CraftPlan
import damien.nodeworks.script.cpu.CraftState
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.InvTerminalChannelPrefs
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.screen.NodeBackedSource
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.cpu.CpuRules
import damien.nodeworks.script.cpu.Operation
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.phys.AABB
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent
import net.neoforged.neoforge.network.connection.ConnectionType

/** The Stock Manager in a running network, and one left for the reload run. */
internal object StockChecks {
    private fun key(item: Item) = CraftTarget.of(ItemStack(item))!!
    private val lava = CraftTarget(FluidRules.resource(net.minecraft.world.level.material.Fluids.LAVA))
    private fun manager(net: LiveNetwork) = net.level.getBlockEntity(net.freePos) as StockManagerBlockEntity

    private fun start(net: LiveNetwork, cpu: Boolean = true) {
        net.build(cpu)
        SmokeScenarios.place(net.level, net.freePos, AnBlocks.STOCK_MANAGER.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(net.level, net.origin)
    }

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        for (name in listOf("stock_manager", "advanced_broadcast_antenna", "crafting_card", "advanced_crafting_card", "advanced_transfer_card", "advanced_node", "advanced_terminal")) {
            val id = ResourceKey.create(Registries.RECIPE, Identifier.fromNamespaceAndPath("advanced_nodes", name))
            check("the recipe $name loads", server.recipeManager.byKey(id).isPresent)
        }
        val net = LiveNetwork(server, level, origin)
        start(net, cpu = false)
        val set = ItemStack(ModItems.INSTRUCTION_SET)
        InstructionSet.setRecipe(set, listOf("minecraft:oak_planks", "", "", "minecraft:oak_planks") + List(5) { "" }, "minecraft:stick", outputCount = 4)
        (level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity).setItem(1, set)
        actions(net)
        stocks(net)
        net.clear()
    }

    private fun actions(net: LiveNetwork) {
        val level = net.level
        val entity = manager(net)
        val player = FakePlayerFactory.getMinecraft(level)
        player.setPos(net.freePos.x + 0.5, net.freePos.y + 1.0, net.freePos.z + 0.5)
        val menu = InventoryTerminalMenu.createServer(97, player.inventory, level, NodeBackedSource(level.dimension(), net.freePos), net.freePos)
        player.containerMenu = menu
        fun act(action: StockAction, group: Int = 0, name: String = "", number: Int = 0, item: Item = Items.AIR) =
            StockViewer.act(player, StockActionPayload(97, action, group, name, number, if (item === Items.AIR) emptyList() else listOf(key(item))))
        fun groups() = entity.settings.groups

        val found = Craftables.on(level, NetworkDiscovery.discoverNetwork(level, net.freePos))
        check("it lists what the network crafts", found == setOf(key(PLANKS), key(Items.STICK))) { found }
        act(StockAction.NEW, name = "Group 1")
        act(StockAction.NEW, name = "Group 2")
        check("groups are added", groups().map { it.id to it.name } == listOf(1 to "Group 1", 2 to "Group 2")) { groups() }
        act(StockAction.NAME, 1, "  Wood  ")
        act(StockAction.STOCK, 1, number = 2_000_000_000)
        act(StockAction.BATCH, 1, number = -3)
        check("a group's numbers stay in range", groups()[0] == StockGroup(1, "Wood", true, 1_000_000_000, 1)) { groups()[0] }
        act(StockAction.ADD, 1, item = PLANKS)
        act(StockAction.ADD, 2, item = PLANKS)
        act(StockAction.ADD, 2, item = Items.DIAMOND)
        act(StockAction.ADD, 99, item = Items.STICK)
        check("an item joins one group, and only if it can be crafted", groups().map { it.items } == listOf(listOf(key(PLANKS)), emptyList())) { groups() }
        act(StockAction.TOGGLE, 1)
        check("a group turns off", !groups()[0].enabled)
        act(StockAction.CPUS, number = 9999)
        check("the CPU number stays in range", entity.settings.maxCpus == 64)

        ConfigChecks.with("stockManager.maxKeep" to 90, "stockManager.maxBatch" to 7, "stockManager.maxCpus" to 3) {
            entity.serverTick(level)
            check("loaded groups follow lower limits", groups()[0].stock == 90 && groups()[1].batch == 7 && entity.settings.maxCpus == 3)
        }

        act(StockAction.CHANNEL, number = ChannelFilter.Color(DyeColor.WHITE).toNbtInt())
        check("one channel is chosen", entity.settings.channel == ChannelFilter.Color(DyeColor.WHITE))
        val view = StockView.of(entity, 3)
        check("the screen's data survives the network", passed(net, StockViewPayload.CODEC, StockViewPayload(97, view)).view == view)
        act(StockAction.CHANNEL, number = ChannelFilter.All.toNbtInt())
        check("and all channels again", entity.settings.channel == ChannelFilter.All && passed(net, StockViewPayload.CODEC, StockViewPayload(97, StockView.of(entity, 3))).view.channel == ChannelFilter.All)
        val sent = passed(net, StockActionPayload.CODEC, StockActionPayload(97, StockAction.STOCK, 2, "Name", 7, listOf(key(LOG), key(PLANKS), lava)))
        check("an action survives the network", sent.action == StockAction.STOCK && sent.group == 2 && sent.name == "Name" && sent.number == 7 && sent.items == listOf(key(LOG), key(PLANKS), lava)) { sent }

        act(StockAction.REMOVE, 1, item = PLANKS)
        check("an item is removed", groups()[0].items.isEmpty())
        StockViewer.act(player, StockActionPayload(97, StockAction.ADD, 1, items = listOf(key(PLANKS), key(Items.DIAMOND), key(Items.STICK), key(PLANKS))))
        check("many items are added at once, without what can't be crafted", groups()[0].items == listOf(key(PLANKS), key(Items.STICK))) { groups() }
        act(StockAction.DELETE, 2)
        check("a group is deleted", groups().map { it.id } == listOf(1))
        gridChannel(net, menu)
        val before = entity.settings
        StockViewer.act(player, StockActionPayload(96, StockAction.NEW, name = "Group 3"))
        check("a request for another menu is ignored", entity.settings == before)
        check("the screen stays open nearby", StockViewer(entity, player, menu).tick(level) && player.containerMenu === menu)
        player.setPos(net.freePos.x + 50.0, net.freePos.y + 1.0, net.freePos.z + 0.5)
        act(StockAction.NEW, name = "Group 3")
        check("a player far away changes nothing", entity.settings == before)
        check("the screen closes far away", !StockViewer(entity, player, menu).tick(level) && player.containerMenu !== menu)
        check("the groups don't go to every client", !entity.getUpdateTag(level.registryAccess()).contains("stock"))
    }

    /** The grid follows the block's channel, and leaves the player's one for terminals alone. */
    private fun gridChannel(net: LiveNetwork, menu: InventoryTerminalMenu) {
        val entity = manager(net)
        val player = menu.playerInventory.player as ServerPlayer
        val red = ChannelFilter.Color(DyeColor.RED)
        val blue = ChannelFilter.Color(DyeColor.BLUE)
        val network = NetworkDiscovery.discoverNetwork(net.level, net.freePos).networkId
        check("the network has an id", network != null)
        InvTerminalChannelPrefs.set(player.uuid, network, blue)
        fun open(pos: BlockPos) = InventoryTerminalMenu.createServer(98, player.inventory, net.level, NodeBackedSource(net.level.dimension(), net.freePos), pos)
        check("the grid opens on the Stock Manager's channel", open(net.freePos).channel == ChannelFilter.All)
        check("a terminal opens on the player's", open(net.origin).channel == blue)
        val before = entity.settings
        entity.change(before.copy(channel = red))
        val viewer = StockViewer(entity, player, menu)
        repeat(10) {
            viewer.tick(net.level)
            menu.broadcastChanges()
        }
        check("the grid follows the Stock Manager's channel", menu.channel == red)
        check("the player's channel for terminals stays", InvTerminalChannelPrefs.get(player.uuid, network) == blue)
        entity.change(before)
        InvTerminalChannelPrefs.set(player.uuid, network, ChannelFilter.All)
    }

    private fun <T : Any> passed(net: LiveNetwork, codec: StreamCodec<RegistryFriendlyByteBuf, T>, value: T): T {
        val buf = RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), net.level.registryAccess(), ConnectionType.NEOFORGE)
        codec.encode(buf, value)
        return codec.decode(buf).also { check("nothing is left over", !buf.isReadable) }
    }

    private fun stocks(net: LiveNetwork) {
        val entity = manager(net)
        fun state(item: Item) = entity.status(key(item))?.state
        fun problem(item: Item) = entity.status(key(item))?.problem
        fun left() = "${net.storage.count(LOG)} logs, ${net.storage.count(PLANKS)} planks, ${net.storage.count(Items.STICK)} sticks, ${state(PLANKS)} ${problem(PLANKS)}, ${state(Items.STICK)} ${problem(Items.STICK)}"
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(LOG, 16))
        val wood = StockGroup(1, "Wood", enabled = false, stock = 5, batch = 4, items = listOf(key(PLANKS)))
        entity.change(StockSettings(listOf(wood)))
        net.run(60)
        check("a group that is off orders nothing", entity.running == 0 && state(PLANKS) == null) { left() }
        entity.change(StockSettings(listOf(wood.copy(enabled = true))))
        check("a missing CPU is reported", net.runUntil(60) { state(PLANKS) == StockState.PROBLEM }) { left() }
        net.placeCpu()
        check("planks are crafted up to the stock", net.runUntil(6000) { net.storage.count(PLANKS) == 8 && state(PLANKS) == StockState.STOCKED }) { left() }
        net.run(200)
        check("in whole batches, and no more", net.storage.count(PLANKS) == 8 && net.storage.count(LOG) == 14 && entity.running == 0) { left() }

        val at = net.level.gameTime
        entity.change(StockSettings(listOf(wood.copy(enabled = true, stock = 9))))
        net.run(StockRules.EDIT_TICKS.toInt() - 5)
        check("a changed number isn't ordered at once", net.storage.count(PLANKS) == 8 && entity.running == 0) { left() }
        check("but once nobody types any more", net.runUntil(60) { entity.running == 1 }) { "${net.level.gameTime - at} ticks, ${left()}" }
        entity.change(StockSettings())
        net.runUntil(4000) { plans(net).all { it.isEmpty() } }
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(LOG, 14))
        net.storage.setItem(1, ItemStack(PLANKS, 8))

        // Two items short at once and one CPU allowed.
        entity.change(StockSettings(listOf(wood.copy(enabled = true, stock = 12), StockGroup(2, "Sticks", stock = 4, batch = 4, items = listOf(key(Items.STICK))))))
        var most = 0
        var waited = false
        val done = net.runUntil(8000) {
            most = maxOf(most, entity.running)
            waited = waited || state(PLANKS) == StockState.WAITING || state(Items.STICK) == StockState.WAITING
            net.storage.count(PLANKS) >= 12 && net.storage.count(Items.STICK) >= 4 && entity.running == 0
        }
        check("two groups are kept in stock", done) { left() }
        check("no more CPUs are used than allowed", most == 1 && waited) { "$most at once, waited $waited" }

        // The first group never has enough, and both wait for the one CPU.
        entity.change(StockSettings())
        net.runUntil(4000) { plans(net).all { it.isEmpty() } }
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(LOG, 64))
        entity.change(StockSettings(listOf(wood.copy(enabled = true, stock = 1000), StockGroup(2, "Sticks", stock = 4, batch = 4, items = listOf(key(Items.STICK))))))
        check("an item that is always short leaves the others their turn", net.runUntil(6000) { net.storage.count(Items.STICK) >= 4 }) { left() }
        entity.change(StockSettings())
        net.runUntil(4000) { plans(net).all { it.isEmpty() } }

        problems(net)
        channel(net)
        shared(net)
        exact(net)
        entity.change(StockSettings())
        net.doubleChest()
        net.storage.setItem(0, ItemStack(PLANKS, 5))
        entity.change(StockSettings(listOf(wood.copy(enabled = true, stock = 5))))
        net.run(60)
        check("a double chest with two Storage Cards counts once", entity.status(key(PLANKS))?.stored == 5L) { entity.status(key(PLANKS))?.stored }
        entity.change(StockSettings())
        net.singleBarrel()
        entity.change(StockSettings(listOf(wood.copy(enabled = true, stock = 12))))

        (net.level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity).setItem(0, ItemStack.EMPTY)
        net.storage.clearContent()
        check("an item without a recipe is reported", net.runUntil(200) { state(PLANKS) == StockState.PROBLEM && problem(PLANKS) == CraftProblems.NO_RECIPE }) { left() }
        // Last, since it makes the Stock Manager anew.
        variants(net)
    }

    /** Each way a craft goes wrong says what it was. */
    private fun problems(net: LiveNetwork) {
        val entity = manager(net)
        fun title() = entity.status(key(PLANKS))?.takeIf { it.state == StockState.PROBLEM }?.problem?.title?.string
        fun told() = entity.status(key(PLANKS))?.let { "${it.state} ${it.problem}" }
        fun keep(batch: Int) {
            entity.change(StockSettings())
            entity.change(StockSettings(listOf(StockGroup(1, "Wood", stock = 1, batch = batch, items = listOf(key(PLANKS))))))
        }
        net.storage.clearContent()
        keep(4)
        check("missing ingredients are named", net.runUntil(100) { title() == "Missing 1× Oak Log" }) { told() }
        repeat(20) { net.storage.setItem(it, ItemStack(LOG, 64)) }
        keep(4000)
        check("a CPU with too little storage is reported", net.runUntil(100) { title() == "CPU storage too small" }) { told() }
        keep(4)
        check("an order starts again", net.runUntil(100) { entity.running == 1 }) { told() }
        (net.level.getBlockEntity(NetworkDiscovery.discoverNetwork(net.level, net.freePos).cpus.single().pos) as CraftingCoreBlockEntity).clearBufferComponentAware()
        check("a craft that fails on the CPU says why", net.runUntil(1500) { title() == "Ingredients ran out" }) { told() }
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(LOG, 16))
        keep(4)
        net.runUntil(100) { entity.running == 1 }
        val cpu = NetworkDiscovery.discoverNetwork(net.level, net.freePos).cpus.single().pos
        net.level.removeBlock(cpu, false)
        check("a CPU broken during a craft is reported", net.runUntil(100) { title() == CraftProblems.CPU_REMOVED.title.string }) { told() }
        net.placeCpu()
        net.run(40)
        net.storage.setItem(0, ItemStack(LOG, 16))
        keep(4)
        check("an order runs before its group goes off", net.runUntil(200) { entity.running == 1 }) { told() }
        entity.change(entity.settings.edit(1) { it.copy(enabled = false) })
        net.level.removeBlock(cpu, false)
        net.run(60)
        check("an order of a group that is off is forgotten with its CPU", entity.running == 0) { "${entity.running} running" }
        net.placeCpu()
    }

    /** Set to a channel, only the storage on it counts and gets what is crafted. */
    private fun channel(net: LiveNetwork) {
        val entity = manager(net)
        fun status() = entity.status(key(PLANKS))
        fun left() = "${net.storage.count(PLANKS)} and ${net.target.count(PLANKS)} planks, ${status()?.stored} stored, ${status()?.state} ${status()?.problem}"
        val wood = StockSettings(listOf(StockGroup(1, "Wood", stock = 4, batch = 4, items = listOf(key(PLANKS)))))
        entity.change(StockSettings())
        net.runUntil(4000) { plans(net).all { it.isEmpty() } }
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(LOG, 16))
        net.storage.setItem(1, ItemStack(PLANKS, 32))
        net.run(40)

        entity.change(wood.copy(channel = ChannelFilter.Color(DyeColor.RED)))
        check("a channel without storage is reported", net.runUntil(300) { status()?.problem == CraftProblems.noStorageOn(DyeColor.RED) } && entity.running == 0) { left() }
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD).also { CardChannel.set(it, DyeColor.RED) })
        check("crafts go to the storage on the channel", net.runUntil(6000) { net.target.count(PLANKS) == 4 && status()?.state == StockState.STOCKED }) { left() }
        net.run(200)
        check("only that counts", status()?.stored == 4L && net.storage.count(PLANKS) == 32 && net.target.count(PLANKS) == 4 && net.storage.count(LOG) == 15) { left() }
        entity.change(wood)
        check("without a channel all storage counts", net.runUntil(100) { status()?.stored == 36L }) { left() }

        entity.change(StockSettings())
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.target.clearContent()
        net.storage.setItem(1, ItemStack.EMPTY)
        net.run(5)
    }

    /** A recipe for renamed planks comes before the one for planks. */
    private fun exact(net: LiveNetwork) {
        val entity = manager(net)
        val instructions = net.level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity
        val plain = instructions.getItem(0)
        val renamed = ItemStack(PLANKS, 4).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("other")) }
        val set = ItemStack(ModItems.INSTRUCTION_SET)
        InstructionSet.setRecipe(set, listOf("minecraft:oak_log") + List(8) { "" }, "minecraft:oak_planks", outputCount = 4, outputStack = renamed)
        instructions.setItem(0, set)
        instructions.setItem(3, plain)
        entity.change(StockSettings())
        net.runUntil(4000) { plans(net).all { it.isEmpty() } }
        fun found() = NetworkDiscovery.discoverNetwork(net.level, net.freePos).findInstructionSet("minecraft:oak_planks")?.instructionSet
        check("the plain item's recipe goes first, from an old version", found()?.outputComponents?.isEmpty == true, ::found)
        val known = ItemStack(ModItems.INSTRUCTION_SET)
        InstructionSet.setRecipe(known, listOf("minecraft:oak_log") + List(8) { "" }, "minecraft:oak_planks", outputCount = 4, outputStack = ItemStack(PLANKS, 4))
        instructions.setItem(3, known)
        net.run(5)
        check("the plain item's recipe goes first", found()?.let { it.outputKnown && it.outputComponents.isEmpty } == true, ::found)
        instructions.setItem(0, plain)
        net.run(5)
        check("also before one from an old version", found()?.outputKnown == true, ::found)
        instructions.setItem(0, set)
        net.run(5)
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(LOG, 16))
        entity.change(StockSettings(listOf(StockGroup(1, "Wood", stock = 8, batch = 4, items = listOf(key(PLANKS))))))
        fun planks() = (0 until net.storage.containerSize).map(net.storage::getItem).filter { it.item === PLANKS }.map { it.hoverName.string to it.count }
        val made = net.runUntil(6000) { net.storage.count(PLANKS) >= 8 && entity.running == 0 }
        net.run(200)
        check("and is what gets stocked", made && net.storage.count(PLANKS) == 8 && planks().none { it.first == "other" } && net.storage.count(LOG) == 14) { "${planks()}, ${net.storage.count(LOG)} logs" }
        instructions.setItem(0, plain)
        instructions.setItem(3, ItemStack.EMPTY)
    }

    /** Two variants of one item are kept in stock side by side, each by its own orders. */
    private fun variants(net: LiveNetwork) {
        val entity = manager(net)
        val items = net.rocketRecipes(slot = 0).map { CraftTarget.of(it)!! }
        val cpu = net.origin.below()
        SmokeScenarios.place(net.level, cpu.west(), ModBlocks.CRAFTING_STORAGE.defaultBlockState())
        SmokeScenarios.place(net.level, cpu, ModBlocks.CRAFTING_CORE.defaultBlockState())
        entity.change(StockSettings())
        net.runUntil(4000) { plans(net).all { it.isEmpty() } }
        net.run(40)
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.PAPER, 16))
        net.storage.setItem(1, ItemStack(Items.GUNPOWDER, 16))
        fun ordered() = CraftOrder.plansOf(net.level, NetworkDiscovery.discoverNetwork(net.level, net.freePos), net.freePos)
            .map { plan -> items.indexOfFirst { CraftOrder.isFor(plan, it) } }.sorted()
        fun states() = items.map { manager(net).status(it)?.let { s -> "${s.state} ${s.stored} ${s.problem}" } }
        entity.change(StockSettings(items.mapIndexed { i, item -> StockGroup(i + 1, "$i", stock = 1, batch = 1, items = listOf(item)) }, 2))
        check("two variants of an item are ordered at once", net.runUntil(200) { ordered() == listOf(0, 1) }) { "${ordered()}, ${states()}" }
        for (info in NetworkDiscovery.discoverNetwork(net.level, net.freePos).cpus) net.reload(info.pos)
        net.reload(net.freePos)
        check("orders found after a reload still know their variant", ordered() == listOf(0, 1)) { ordered() }
        check("both variants get stocked after a reload", net.runUntil(6000) { items.all { manager(net).status(it)?.state == StockState.STOCKED } }, ::states)
        net.run(200)
        check("each only once", net.storage.count(Items.PAPER) == 14 && net.storage.count(Items.GUNPOWDER) == 13 && net.storage.count(Items.FIREWORK_ROCKET) == 6) {
            "${net.storage.count(Items.PAPER)} paper, ${net.storage.count(Items.GUNPOWDER)} gunpowder, ${net.storage.count(Items.FIREWORK_ROCKET)} rockets"
        }
        manager(net).change(StockSettings())
        net.storage.clearContent()
    }

    /** Two orders at once want the same planks, of which there are only enough for one. More can be crafted. */
    private fun shared(net: LiveNetwork) {
        val entity = manager(net)
        val instructions = net.level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity
        val set = ItemStack(ModItems.INSTRUCTION_SET)
        val plank = "minecraft:oak_planks"
        InstructionSet.setRecipe(set, listOf(plank, plank, "", plank, plank) + List(4) { "" }, "minecraft:crafting_table", outputCount = 1)
        instructions.setItem(2, set)
        val cpu = net.origin.below()
        SmokeScenarios.place(net.level, cpu.west(), ModBlocks.CRAFTING_STORAGE.defaultBlockState())
        SmokeScenarios.place(net.level, cpu, ModBlocks.CRAFTING_CORE.defaultBlockState())
        net.run(40)
        check("there are two CPUs", NetworkDiscovery.discoverNetwork(net.level, net.freePos).cpus.size == 2)
        val failed = ArrayList<String>()
        repeat(5) {
            val orders = HashSet<Any>()
            entity.change(StockSettings())
            net.runUntil(4000) { plans(net).all { it.isEmpty() } }
            net.storage.clearContent()
            net.storage.setItem(0, ItemStack(LOG, 16))
            net.storage.setItem(1, ItemStack(PLANKS, 4))
            val items = listOf(Items.STICK, Items.CRAFTING_TABLE)
            entity.change(StockSettings(items.mapIndexed { i, item -> StockGroup(i + 1, "$item", stock = 1, batch = 1, items = listOf(key(item))) }, 2))
            net.runUntil(4000) {
                for (item in items) entity.status(key(item))?.let { if (it.state == StockState.PROBLEM) failed += "$item: ${it.problem}" }
                for (info in NetworkDiscovery.discoverNetwork(net.level, net.freePos).cpus) {
                    (net.level.getBlockEntity(info.pos) as CraftingCoreBlockEntity).scheduler.currentPlan?.let { orders += System.identityHashCode(it) }
                }
                items.all { net.storage.count(it) > 0 }
            }
            // One that fails would be ordered again.
            if (orders.size != 2) failed += "${orders.size} orders"
        }
        check("orders at once don't plan with the same items", failed.isEmpty()) { failed.distinct() }
        entity.change(StockSettings())
        net.runUntil(4000) { plans(net).all { it.isEmpty() } }
        early(net)
        net.level.removeBlock(cpu, false)
        net.level.removeBlock(cpu.west(), false)
        instructions.setItem(2, ItemStack.EMPTY)
    }

    /** Nodeworks' own crafts, without a Stock Manager: a CPU holds its ingredients from the start. */
    private fun early(net: LiveNetwork) {
        fun fill() {
            net.storage.clearContent()
            net.storage.setItem(0, ItemStack(LOG, 16))
            net.storage.setItem(1, ItemStack(PLANKS, 4))
            net.recount()
        }
        fun submit(item: Item) = BlockCraftSubmitter.submit(net.level, net.freePos, ItemStack(item), 1, ChannelFilter.All) as BlockCraftSubmitter.Result.Submitted
        fun cpu(job: BlockCraftSubmitter.Result.Submitted) = net.level.getBlockEntity(job.cpuPos!!) as CraftingCoreBlockEntity
        fun left() = "${net.storage.count(PLANKS)} planks, ${net.storage.count(LOG)} logs, plans ${plans(net)}"
        fun idle() = net.runUntil(4000) { plans(net).all { it.isEmpty() } }

        fill()
        val sticks = submit(Items.STICK)
        check("a craft takes its ingredients at once", net.storage.count(PLANKS) == 2 && cpu(sticks).getBufferCount("minecraft:oak_planks") == 2L) { left() }
        val table = submit(Items.CRAFTING_TABLE)
        check("a craft in the same tick makes what is missing", net.storage.count(PLANKS) == 0 && net.storage.count(LOG) == 15) { left() }
        val saved = cpu(sticks).scheduler.currentPlan!!.ops.map { op ->
            val tag = CompoundTag().also { op.saveToNBT(it, net.level.registryAccess()) }
            Operation.loadFromNBT(tag, net.level.registryAccess())
        }
        check("collected pulls are saved, other steps aren't", saved.map { (it as? Operation.Pull)?.collected == true } == listOf(true, false, false))
        val old = CompoundTag().also { Operation.Pull(0, emptyList(), "minecraft:oak_planks", 2).saveToNBT(it, net.level.registryAccess()) }
        old.putBoolean("advanced_nodes_collected", true)
        check("also from a save of 0.2.6", (Operation.loadFromNBT(old, net.level.registryAccess()) as Operation.Pull).collected)
        val delay = CpuRules.opCost(cpu(sticks).throttle, CpuRules.PULL_BASE_COST)
        net.run(delay - 5)
        val before = cpu(sticks).scheduler.completedOpIds.size
        net.run(10)
        check("the pull still takes its time", before == 0 && cpu(sticks).scheduler.completedOpIds.size == 1) { "$delay ticks, $before steps before, ${cpu(sticks).scheduler.completedOpIds.size} after" }
        check("both crafts finish", idle() && sticks.pending.success && table.pending.success) { left() }
        check("nothing is lost or doubled", net.storage.count(Items.STICK) == 4 && net.storage.count(Items.CRAFTING_TABLE) == 1 &&
            net.storage.count(PLANKS) == 2 && net.storage.count(LOG) == 15) { left() }

        fill()
        cpu(submit(Items.CRAFTING_TABLE)).cancelJob()
        check("a cancelled craft gives its ingredients back", net.storage.count(PLANKS) == 4 && net.storage.count(LOG) == 16 && idle()) { left() }

        // A second craft on a busy CPU takes nothing until it is its turn.
        fill()
        val first = submit(Items.STICK)
        val second = CraftingHelper.submit("minecraft:stick", 1, net.level, NetworkDiscovery.discoverNetwork(net.level, net.freePos), cpuPos = first.cpuPos)
        check("a queued craft waits for its turn", second.result != null && net.storage.count(PLANKS) == 2 && cpu(first).scheduler.queuedPlans.size == 1) { left() }
        check("a queued craft finishes", idle() && first.pending.success && second.result?.pendingJob?.success == true &&
            net.storage.count(Items.STICK) == 8 && net.storage.count(PLANKS) == 0) { left() }

        fill()
        val cancelled = submit(Items.STICK)
        val waiting = CraftingHelper.submit("minecraft:stick", 1, net.level, NetworkDiscovery.discoverNetwork(net.level, net.freePos),
            cpuPos = cancelled.cpuPos, requesterPos = net.freePos) as CraftingHelper.Submission.Accepted
        cpu(cancelled).cancelJob()
        check("both callbacks see their own cancellation", cancelled.pending.outcome?.state == CraftState.CANCELLED &&
            waiting.result.pendingJob?.outcome?.state == CraftState.CANCELLED) { left() }

        fill()
        val active = submit(Items.STICK)
        val legacy = CompoundTag().also { active.plan.saveToNBT(it, net.level.registryAccess()) }
        legacy.remove("orderId")
        val migrated = CraftPlan.loadFromNBT(legacy, net.level.registryAccess())!!
        migrated.saveToNBT(legacy, net.level.registryAccess())
        check("an old order gets a stable identity", migrated.orderId != active.plan.orderId &&
            CraftPlan.loadFromNBT(legacy, net.level.registryAccess())?.orderId == migrated.orderId)
        val queued = CraftingHelper.submit("minecraft:stick", 1, net.level, NetworkDiscovery.discoverNetwork(net.level, net.freePos),
            cpuPos = active.cpuPos, requesterPos = net.freePos) as CraftingHelper.Submission.Accepted
        net.reload(active.cpuPos)
        check("identical orders keep their places after reload", active.ticket.check(net.level).state == CraftState.RUNNING &&
            queued.ticket.check(net.level).state == CraftState.QUEUED) { left() }
        check("only the first order finished", net.runUntil(4000) { active.ticket.check(net.level).succeeded } &&
            queued.ticket.check(net.level).state == CraftState.RUNNING) { left() }
        cpu(active).cancelJob()
        net.reload(active.cpuPos)
        check("the CPU remembers both outcomes", active.ticket.check(net.level).succeeded &&
            queued.ticket.check(net.level).state == CraftState.CANCELLED) { left() }

        net.reload(active.cpuPos)
        check("the result outlives a second reload", active.ticket.check(net.level).succeeded &&
            queued.ticket.check(net.level).state == CraftState.CANCELLED) { left() }

        val terminal = net.freePos.above(3)
        SmokeScenarios.place(net.level, terminal, ModBlocks.TERMINAL.defaultBlockState())
        fill()
        fun terminalBlock() = net.level.getBlockEntity(terminal) as TerminalBlockEntity
        terminalBlock().setScript("main", "stocker:ensure('minecraft:stick'):to(network):keep(4):every(5):start()")
        fun stocker() = ScriptEngine(net.level, net.nodePos, terminal) { _, _ -> }.also {
            it.start(terminalBlock().getScriptsCopy())
        }
        val original = stocker()
        check("script orders sticks", net.runUntil(100) {
            original.tick(PlatformServices.modState.tickCount)
            plans(net).any { it.isNotEmpty() }
        }) { left() }
        original.stop()
        net.reload(terminal)
        val restarted = stocker()
        repeat(30) { restarted.tick(PlatformServices.modState.tickCount); net.run(1) }
        restarted.stop()
        val savedOrders = terminalBlock().saveWithoutMetadata(net.level.registryAccess()).getListOrEmpty("stockOrders")
        net.level.removeBlock(terminal, false)
        val drops = net.level.getEntitiesOfClass(ItemEntity::class.java, AABB(terminal).inflate(1.0))
            .filter { it.item.`is`(ModBlocks.TERMINAL.asItem()) }
        val carried = drops.singleOrNull()?.item?.get(DataComponents.BLOCK_ENTITY_DATA)
        check("a broken Terminal keeps its script and leaves its pending batch behind",
            savedOrders.size == 1 && carried != null && carried.contains("scripts") && !carried.contains("stockOrders")) { "$savedOrders, $carried" }
        drops.forEach(ItemEntity::discard)
        check("restarting a stocker with a second CPU free makes just one batch", idle() && net.storage.count(Items.STICK) == 4) { left() }

        // Its plan is older than its start, so what it counted on can be gone.
        fill()
        val running = submit(Items.STICK)
        val stale = CraftingHelper.submit("minecraft:crafting_table", 1, net.level, NetworkDiscovery.discoverNetwork(net.level, net.freePos), cpuPos = running.cpuPos)
        net.storage.setItem(1, ItemStack(PLANKS, 1))
        check("a craft that comes up short fails and gives back what it took", idle() && running.pending.success && stale.result?.pendingJob?.success == false &&
            net.storage.count(PLANKS) == 1) { left() }

        fill()
        val broken = submit(Items.STICK).cpuPos!!
        val dropped = ArrayList<ItemStack>()
        val listener = java.util.function.Consumer<EntityJoinLevelEvent> { e -> (e.entity as? ItemEntity)?.let { dropped += it.item.copy() } }
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent::class.java, listener)
        net.level.destroyBlock(broken, false)
        NeoForge.EVENT_BUS.unregister(listener)
        check("a broken CPU drops what it took", dropped.filter { it.item === PLANKS }.sumOf { it.count } == 2 && net.storage.count(PLANKS) == 2) { "$dropped, ${left()}" }
        SmokeScenarios.place(net.level, broken, ModBlocks.CRAFTING_CORE.defaultBlockState())
        net.run(40)
        net.storage.clearContent()
    }

    private fun plans(net: LiveNetwork) = NetworkDiscovery.discoverNetwork(net.level, net.freePos).cpus.map { info ->
        val cpu = net.level.getBlockEntity(info.pos) as CraftingCoreBlockEntity
        (listOfNotNull(cpu.scheduler.currentPlan) + cpu.scheduler.queuedPlans).map { "${it.rootItemId} x${it.rootCount}, ${cpu.scheduler.completedOpIds.size} of ${it.ops.size} steps" }
    }

    // ---- Reload -------------------------------------------------------------

    /** Storage Cards start on the white channel. */
    private val kept = StockSettings(listOf(StockGroup(1, "Wood", stock = 1, batch = 4, items = listOf(key(PLANKS)))), 2, ChannelFilter.Color(DyeColor.WHITE))

    /** Leaves a network with an order running, and a Crafting Card on its barrel. */
    fun leaveRunning(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        start(net)
        net.node.setStack(Direction.UP, 0, ItemStack(AnItems.CRAFTING_CARD).also { CraftingCardSettings.set(it, CraftingCardSettings(listOf("kept"))) })
        net.storage.setItem(0, ItemStack(LOG, 16))
        manager(net).change(kept)
        check("an order runs when the server stops", net.runUntil(100) { manager(net).running == 1 } && net.storage.count(PLANKS) == 0 && net.storage.count(LOG) == 15)
    }

    fun reloaded(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.resume()
        val entity = manager(net)
        check("reload: the Stock Manager keeps its groups and channel", entity.settings == kept) { entity.settings }
        check("reload: the Crafting Card keeps its recipes", net.runUntil(20) { net.node.runtime(Direction.UP, 0) is CraftingCardRuntime } &&
            CraftingCardSettings.of(net.node.getStack(Direction.UP, 0)).recipes == listOf("kept"))
        // On a third run the order is long done and the counts are the same.
        var fewest = net.storage.count(LOG)
        val finished = net.runUntil(4000) { fewest = minOf(fewest, net.storage.count(LOG)); net.storage.count(PLANKS) == 4 }
        check("reload: ingredients aren't taken twice", fewest == 15) { "$fewest logs" }
        check("reload: the running order finishes", finished) { "${net.storage.count(PLANKS)} planks, ${net.storage.count(LOG)} logs" }
        check("reload: the CPU is done with it", net.runUntil(4000) { entity.running == 0 }) { plans(net) }
        net.run(100)
        check("reload: nothing is ordered twice", net.storage.count(PLANKS) == 4 && net.storage.count(LOG) == 15 && entity.running == 0) {
            "${net.storage.count(PLANKS)} planks, ${net.storage.count(LOG)} logs, ${entity.running} running, plans ${plans(net)}"
        }
    }
}
