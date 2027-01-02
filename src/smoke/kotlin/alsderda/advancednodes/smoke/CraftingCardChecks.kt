package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.CardHandlerPos
import alsderda.advancednodes.card.CraftingCard
import alsderda.advancednodes.card.CraftingCardMenu
import alsderda.advancednodes.card.CraftingCardOpenData
import alsderda.advancednodes.card.CraftingCardRuntime
import alsderda.advancednodes.card.CraftingCardSettings
import alsderda.advancednodes.handler.AnTagRegistry
import alsderda.advancednodes.handler.RefillMode
import alsderda.advancednodes.node.NodeCardEdit
import alsderda.advancednodes.policy.SharedTimeout
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.registry.AnMenus
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.NetworkControllerBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.network.NodeWarningsPayload
import alsderda.advancednodes.node.NodeWarnings
import net.minecraft.network.chat.Component
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.screen.NodeSideScreenHandler
import damien.nodeworks.screen.ProcessingHandlerServerLogic
import damien.nodeworks.screen.widget.RelDir
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.cpu.BlockHandlerRegistry
import damien.nodeworks.script.cpu.HandlerReservations
import java.util.UUID
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.GlobalPos
import net.minecraft.nbt.NbtOps
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.inventory.ContainerLevelAccess
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.network.connection.ConnectionType

/** The Crafting Cards in a running network: a barrel and then a furnace as the machine. */
internal object CraftingCardChecks {
    private val UP_SLOT = Direction.UP.ordinal * NodeBlockEntity.SLOTS_PER_SIDE

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build()
        SmokeScenarios.place(level, net.freePos, AnBlocks.ADVANCED_PROCESSING_STORAGE.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, origin)
        val sets = level.getBlockEntity(net.freePos) as ProcessingStorageBlockEntity
        val iron = SmokeScenarios.recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_IRON, Items.IRON_INGOT, "smelting")
        val gold = SmokeScenarios.recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_GOLD, Items.GOLD_INGOT, "smelting")
        sets.setItem(0, iron)
        sets.setItem(1, gold)
        val names = sets.getAllProcessingApis().map { it.name }
        check("the network has both recipes", names.size == 2) { names }
        beforeMachine(net, names)
        plain(net, names[0])
        twice(net, names)
        settings(net, names)
        advanced(net, names)
        parallel(net, names)
        refill(net, names[0])
        busyMachine(net, sets)
        net.clear()
    }

    private fun put(net: LiveNetwork, item: Item, settings: CraftingCardSettings) {
        net.node.setStack(Direction.UP, 0, ItemStack(item).also { CraftingCardSettings.set(it, settings) })
        net.run(3)
    }

    private fun handler(net: LiveNetwork) = (net.node.runtime(Direction.UP, 0) as CraftingCardRuntime).handler
    private fun find(net: LiveNetwork, name: String) = BlockHandlerRegistry.find(net.node.networkId, name)
    private fun order(net: LiveNetwork, item: Item, count: Int) =
        BlockCraftSubmitter.submit(net.level, net.nodePos, ItemStack(item), count, ChannelFilter.All) as? BlockCraftSubmitter.Result.Submitted

    /** A new card is set up first, its machine is placed after. */
    private fun beforeMachine(net: LiveNetwork, names: List<String>) {
        net.level.setBlockAndUpdate(net.targetPos, Blocks.AIR.defaultBlockState())
        for (item in listOf(AnItems.CRAFTING_CARD, AnItems.ADVANCED_CRAFTING_CARD)) {
            put(net, item, CraftingCardSettings())
            val runtime = net.node.runtime(Direction.UP, 0) as CraftingCardRuntime
            val data = (item as CraftingCard).openData(net.level, runtime, net.node.getStack(Direction.UP, 0))
            check("a new card facing air lists the network's recipes", data.offered(emptyList()).map { it.set.name }.toSet() == names.toSet()) { data }
            check("and its labels, if it is advanced", data.tags.map { it.tag } == if (item.advanced) listOf("smelting") else emptyList<String>()) { data.tags }
            check("it says that there is no machine", data.problem?.title?.string == "The card faces no machine") { data.problem }
        }
        put(net, AnItems.CRAFTING_CARD, CraftingCardSettings(listOf(names[0])))
        check("it handles nothing without a machine", find(net, names[0]) == null)
        SmokeScenarios.place(net.level, net.targetPos, Blocks.BARREL.defaultBlockState())
        check("it goes to work once the machine is placed", net.runUntil(60) { find(net, names[0]) is CardHandlerPos } && handler(net).problem() == null) { handler(net).problem() }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.run(2)
    }

    private fun plain(net: LiveNetwork, ironName: String) {
        put(net, AnItems.CRAFTING_CARD, CraftingCardSettings(listOf(ironName)))
        val pos = find(net, ironName)
        check("the card handles its recipe", pos is CardHandlerPos && pos.handler.handles(ironName)) { pos }
        check("the card's saved position is its machine", pos != null && BlockPos.of(pos.asLong()) == net.targetPos)
        check("the card has no problem", handler(net).problem() == null) { handler(net).problem() }

        ConfigChecks.with("craftingCard.maxRecipes" to 1) {
            put(net, AnItems.CRAFTING_CARD, CraftingCardSettings(listOf(ironName, "missing")))
            check("inactive recipes cause no warning", handler(net).problem() == null && !handler(net).handles("missing"))
        }
        put(net, AnItems.CRAFTING_CARD, CraftingCardSettings(listOf(ironName)))

        val other = object : ProcessingHandlerBlockEntity(net.origin.above(9), ModBlocks.PROCESSING_HANDLER.defaultBlockState()) {}
        val claim = ProcessingHandlerServerLogic.claimedBy(net.level, other, ironName, handler(net).network()!!)
        check("another Handler is told the card has the recipe", claim == "a Crafting Card at ${net.nodePos.x}, ${net.nodePos.y}, ${net.nodePos.z}") { claim }

        net.storage.setItem(0, ItemStack(Items.RAW_IRON, 5))
        val job = order(net, Items.IRON_INGOT, 3)
        check("a craft starts", job != null)
        check("inputs go into the machine", net.runUntil(4000) { net.target.count(Items.RAW_IRON) == 3 }) { net.target.count(Items.RAW_IRON) }
        check("the machine is reserved while it works", HandlerReservations.holder(net.level.dimension(), net.targetPos) != null)
        net.target.clearContent()
        net.target.setItem(4, ItemStack(Items.IRON_INGOT, 3))
        check("outputs come back out", net.runUntil(4000) { net.storage.count(Items.IRON_INGOT) == 3 && job!!.pending.isComplete }) {
            "${net.storage.count(Items.IRON_INGOT)} in storage, ${net.target.count(Items.IRON_INGOT)} in the machine"
        }
        check("only what was ordered was used", net.storage.count(Items.RAW_IRON) == 2 && net.target.isEmpty)
        check("the machine is free again", HandlerReservations.holder(net.level.dimension(), net.targetPos) == null)

        val controller = net.level.getBlockEntity(net.origin) as NetworkControllerBlockEntity
        val retries = controller.handlerRetryLimit
        controller.handlerRetryLimit = 2
        for (slot in 0 until net.target.containerSize) net.target.setItem(slot, ItemStack(Items.BEDROCK, 64))
        val stuck = order(net, Items.IRON_INGOT, 1)?.pending
        check("a craft whose machine stays full fails", net.runUntil(3000) { stuck?.isComplete == true } && stuck?.success == false) { stuck?.failReason }
        check("the failure says what was made and where the card is", stuck?.failReason?.let {
            it.startsWith("Making Iron Ingot with the Crafting Card at ${net.nodePos.x}, ${net.nodePos.y}, ${net.nodePos.z} (up side): ") && ironName !in it
        } == true) { stuck?.failReason }
        controller.handlerRetryLimit = retries
        net.target.clearContent()
        net.run(5)

        // A Handler that already has the recipe keeps it, the card says so and takes over once it is free.
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.run(2)
        check("taking the card out frees the recipe", find(net, ironName) == null)
        val taken = GlobalPos.of(net.level.dimension(), net.origin.above(9))
        BlockHandlerRegistry.register(net.node.networkId!!, ironName, taken)
        put(net, AnItems.CRAFTING_CARD, CraftingCardSettings(listOf(ironName)))
        check("the card leaves a taken recipe alone", find(net, ironName) == taken.pos && handler(net).problem()?.title?.string == "Recipe doesn't work: Iron Ingot") { handler(net).problem() }
        BlockHandlerRegistry.unregisterByPos(taken)
        check("the card takes the recipe once it is free", net.runUntil(60) { find(net, ironName) is CardHandlerPos })

        net.level.setBlockAndUpdate(net.targetPos, Blocks.AIR.defaultBlockState())
        net.run(2)
        check("a card facing air handles nothing", find(net, ironName) == null)
        BlockHandlerRegistry.register(net.node.networkId!!, ironName, taken)
        SmokeScenarios.place(net.level, net.targetPos, Blocks.BARREL.defaultBlockState())
        net.run(5)
        check("a card back at work leaves a recipe taken meanwhile alone", find(net, ironName) == taken.pos && handler(net).problem()?.title?.string == "Recipe doesn't work: Iron Ingot") { find(net, ironName) }
        BlockHandlerRegistry.unregisterByPos(taken)
        net.level.setBlockAndUpdate(net.targetPos, Blocks.AIR.defaultBlockState())
        net.run(2)

        // The same place in two dimensions.
        val here = GlobalPos.of(Level.OVERWORLD, CardHandlerPos(net.targetPos, 3))
        val there = GlobalPos.of(Level.NETHER, CardHandlerPos(net.targetPos, 3))
        val ids = List(2) { UUID.randomUUID() }
        BlockHandlerRegistry.register(ids[0], ironName, here)
        BlockHandlerRegistry.register(ids[1], ironName, there)
        BlockHandlerRegistry.unregisterByPos(here)
        check("a card leaves the one at the same place in another dimension alone", BlockHandlerRegistry.find(ids[0], ironName) == null && BlockHandlerRegistry.find(ids[1], ironName) === there.pos)
        BlockHandlerRegistry.unregisterByPos(there)
    }

    /** Two cards with the same recipe in one node: one works, the other is marked until it can take over. */
    private fun twice(net: LiveNetwork, names: List<String>) {
        SmokeScenarios.place(net.level, net.targetPos, Blocks.BARREL.defaultBlockState())
        put(net, AnItems.CRAFTING_CARD, CraftingCardSettings(listOf(names[0])))
        net.node.setStack(Direction.UP, 1, ItemStack(AnItems.CRAFTING_CARD).also { CraftingCardSettings.set(it, CraftingCardSettings(names)) })
        net.run(3)
        val at = net.nodePos
        val second = NodeWarnings.of(net.node)
        val expected = Problem(Component.literal("Recipe doesn't work: Iron Ingot"), Component.literal("A recipe is taken by a Crafting Card at ${at.x}, ${at.y}, ${at.z}"))
        check("only the second card with a recipe is marked", second.keys == setOf(UP_SLOT + 1) && second.values.single().lines() == expected.lines()) { second.mapValues { it.value.lines() } }
        check("its other recipe works", handler(net).handles(names[0]) && (find(net, names[1]) as? CardHandlerPos)?.handler?.handles(names[1]) == true)
        val buf = RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), net.level.registryAccess(), ConnectionType.NEOFORGE)
        NodeWarningsPayload.CODEC.encode(buf, NodeWarningsPayload(5, second))
        check("the marks survive the network", NodeWarningsPayload.CODEC.decode(buf) == NodeWarningsPayload(5, second) && !buf.isReadable)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        check("the mark goes once the recipe is free", net.runUntil(60) { NodeWarnings.of(net.node).isEmpty() && find(net, names[0]) is CardHandlerPos }) { NodeWarnings.of(net.node) }
        net.node.setStack(Direction.UP, 1, ItemStack.EMPTY)
        net.level.setBlockAndUpdate(net.targetPos, Blocks.AIR.defaultBlockState())
        net.run(2)
    }

    private fun settings(net: LiveNetwork, names: List<String>) {
        val level = net.level
        SmokeScenarios.place(level, net.targetPos, Blocks.FURNACE.defaultBlockState())
        put(net, AnItems.ADVANCED_CRAFTING_CARD, CraftingCardSettings())
        val player = FakePlayerFactory.getMinecraft(level)
        player.setPos(net.nodePos.x + 0.5, net.nodePos.y + 2.5, net.nodePos.z + 0.5)
        player.containerMenu = NodeSideScreenHandler(95, player.inventory, net.node, Direction.UP, net.nodePos, ContainerLevelAccess.create(level, net.nodePos))
        val session = NodeCardEdit.begin(player, 95, UP_SLOT)
        check("a Crafting Card opens in place", session != null)
        val runtime = net.node.runtime(Direction.UP, 0) as CraftingCardRuntime
        val data = (AnItems.ADVANCED_CRAFTING_CARD as CraftingCard).openData(level, runtime, session!!.working)
        check("its screen lists recipes and tags", data.recipes.map { it.set.name }.toSet() == names.toSet() &&
            data.recipes.all { it.claimedBy.isEmpty() && it.tag == "smelting" } && data.tags.map { it.tag to it.setCount } == listOf("smelting" to 2)) { data }
        val buf = RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), level.registryAccess(), ConnectionType.NEOFORGE)
        CraftingCardOpenData.STREAM_CODEC.encode(buf, data)
        val sent = CraftingCardOpenData.STREAM_CODEC.decode(buf)
        check("its screen data survives the network", !buf.isReadable && sent.settings == data.settings && sent.recipes.size == 2 && sent.tags.size == 1 && sent.network && !sent.inHand)

        val menu = CraftingCardMenu(AnMenus.CRAFTING_CARD, 96, player.inventory, InteractionHand.MAIN_HAND, data)
        menu.apply(player, CraftingCardSettings(List(80) { "made_up_$it" } + "", true, "  SMELTING ", RelDir.UP, null, true))
        menu.rename(player, "smelter")
        menu.removed(player)
        player.containerMenu = player.inventoryMenu
        val saved = net.node.getStack(Direction.UP, 0)
        val got = CraftingCardSettings.of(saved)
        check("its settings are saved in range", got == CraftingCardSettings(List(64) { "made_up_$it" }, true, "smelting", RelDir.UP, null, true)) { got }
        check("so is its name", saved.hoverName.string == "smelter") { saved.hoverName.string }
        check("the plain card keeps only recipes", got.sane(advanced = false) == CraftingCardSettings(got.recipes))
        val ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        val reread = ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, saved).getOrThrow()).getOrThrow()
        check("its settings survive saving", ItemStack.matches(saved, reread)) { reread.components }
        NodeCardEdit.reset()
        inHand(net, names, player)
    }

    /** It lists the recipes of the closest network, and which of them are taken. */
    private fun inHand(net: LiveNetwork, names: List<String>, player: ServerPlayer) {
        put(net, AnItems.CRAFTING_CARD, CraftingCardSettings(listOf(names[0])))
        val held = ItemStack(AnItems.ADVANCED_CRAFTING_CARD).also { CraftingCardSettings.set(it, CraftingCardSettings(listOf(names[1]), tag = "smelting")) }
        val card = AnItems.ADVANCED_CRAFTING_CARD as CraftingCard
        player.inventory.clearContent()
        val near = card.openData(player, held)
        check("a card in hand lists the recipes and tags nearby", near.inHand && near.network && near.recipes.map { it.set.name }.toSet() == names.toSet() &&
            near.tags.map { it.tag } == listOf("smelting")) { near }
        check("it says which recipe is taken", near.recipes.associate { it.set.name to it.claimedBy.isNotEmpty() } == mapOf(names[0] to true, names[1] to false)) { near.recipes }
        check("it doesn't offer the taken one", near.offered(emptyList()).map { it.set.name } == listOf(names[1]))
        check("unless it is ticked here, to untick it", near.offered(listOf(names[0])).size == 2)
        player.setPos(net.nodePos.x + 5000.5, net.nodePos.y + 2.5, net.nodePos.z + 0.5)
        val far = card.openData(player, held)
        check("without a network around it still has its settings", !far.network && far.recipes.isEmpty() && far.settings == near.settings && far.tags.map { it.tag } == listOf("smelting")) { far }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.run(2)
    }

    /** Two crafts on two CPUs, through one card into a barrel. */
    private fun parallel(net: LiveNetwork, names: List<String>) {
        val cpu = net.origin.west(2)
        SmokeScenarios.place(net.level, cpu, ModBlocks.CRAFTING_CORE.defaultBlockState())
        SmokeScenarios.place(net.level, cpu.above(), ModBlocks.CRAFTING_STORAGE.defaultBlockState())
        SmokeScenarios.place(net.level, net.targetPos, Blocks.BARREL.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(net.level, net.origin)
        fun inMachine() = net.target.count(Items.RAW_IRON) to net.target.count(Items.RAW_GOLD)
        for (parallel in listOf(false, true)) {
            put(net, AnItems.ADVANCED_CRAFTING_CARD, CraftingCardSettings(names, parallel = parallel, sharedTimeout = true))
            check("the card shares its timeout only with Parallel on ($parallel)", SharedTimeout.isOn(handler(net)) == parallel)
            net.storage.clearContent()
            net.storage.setItem(0, ItemStack(Items.RAW_IRON, 2))
            net.storage.setItem(1, ItemStack(Items.RAW_GOLD, 2))
            net.run(100)
            val jobs = listOf(order(net, Items.IRON_INGOT, 2), order(net, Items.GOLD_INGOT, 2))
            check("two crafts start, parallel $parallel", jobs.all { it != null } && jobs[0]!!.cpuPos != jobs[1]!!.cpuPos) { jobs }
            net.run(1000)
            if (parallel) check("both are in the machine at once", inMachine() == 2 to 2, ::inMachine)
            else check("only one is in the machine", inMachine() == 2 to 0 || inMachine() == 0 to 2, ::inMachine)
            // What is in the machine gets done, until both are.
            val done = net.runUntil(6000) {
                for (slot in 0 until net.target.containerSize) {
                    val made = when (net.target.getItem(slot).item) { Items.RAW_IRON -> Items.IRON_INGOT; Items.RAW_GOLD -> Items.GOLD_INGOT; else -> continue }
                    net.target.setItem(slot, ItemStack(made, net.target.getItem(slot).count))
                }
                jobs.all { it!!.pending.isComplete }
            }
            check("both crafts finish, parallel $parallel", done && net.storage.count(Items.IRON_INGOT) == 2 && net.storage.count(Items.GOLD_INGOT) == 2 && net.target.isEmpty) {
                "$done, ${net.storage.count(Items.IRON_INGOT)} iron, ${net.storage.count(Items.GOLD_INGOT)} gold, machine ${inMachine()}"
            }
        }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
    }

    /** An order larger than the machine, which gets the rest when its Refill setting says, also on a CPU that was loaded again. */
    private fun refill(net: LiveNetwork, ironName: String) {
        fun raw() = net.target.count(Items.RAW_IRON)
        fun smelt(count: Int) {
            var left = count
            for (slot in 0 until net.target.containerSize) if (net.target.getItem(slot).item == Items.RAW_IRON) left -= net.target.removeItem(slot, left).count
            net.target.setItem(net.target.containerSize - 1, ItemStack(Items.IRON_INGOT, count - left))
        }
        for (mode in RefillMode.entries) for (reload in listOf(false, true)) {
            val case = "${mode.key}, reload $reload"
            put(net, AnItems.ADVANCED_CRAFTING_CARD, CraftingCardSettings(listOf(ironName), refill = mode))
            net.storage.clearContent()
            net.target.clearContent()
            net.storage.setItem(0, ItemStack(Items.RAW_IRON, 64))
            net.storage.setItem(1, ItemStack(Items.RAW_IRON, 36))
            for (slot in 1 until net.target.containerSize) net.target.setItem(slot, ItemStack(Items.BEDROCK, 64))
            net.run(100)
            val job = order(net, Items.IRON_INGOT, 100)!!
            check("a machine gets as much as it has room for ($case)", net.runUntil(4000) { raw() == 64 }, ::raw)
            if (reload) net.reload(job.cpuPos)
            smelt(10)
            net.target.setItem(1, ItemStack(Items.AIR))
            net.run(100)
            check("a little room is only used by Continuously ($case)", raw() == if (mode == RefillMode.CONTINUOUS) 90 else 54, ::raw)
            if (mode != RefillMode.CONTINUOUS) {
                smelt(21)
                net.run(100)
                check("no more while it is over half full ($case)", raw() == 33, ::raw)
                smelt(1)
                net.run(100)
                val left = 32
                check("once half is done only When Empty waits ($case)", raw() == if (mode == RefillMode.HALF) left + 36 else left, ::raw)
            }
            if (reload) net.reload(job.cpuPos)
            val done = net.runUntil(6000) {
                if (raw() > 0 && net.target.count(Items.IRON_INGOT) == 0) smelt(minOf(10, raw()))
                raw() == 0 && net.storage.count(Items.IRON_INGOT) == 100
            }
            check("the whole order is made ($case)", done && net.storage.count(Items.RAW_IRON) == 0) {
                "${net.storage.count(Items.IRON_INGOT)} made, ${raw()} in the machine, ${job.pending.failReason}"
            }
            val cpu = net.level.getBlockEntity(job.cpuPos) as CraftingCoreBlockEntity
            check("the CPU and the machine are free after it ($case)", net.runUntil(4000) { !cpu.isCrafting } && cpu.opResumeInfo.isEmpty() && cpu.opChunkProgress.isEmpty() &&
                cpu.bufferState.contentsByItemId().isEmpty() && HandlerReservations.holder(net.level.dimension(), net.targetPos) == null) { "${cpu.opResumeInfo} ${cpu.opChunkProgress} ${cpu.bufferState.contentsByItemId()}" }
        }
        net.target.clearContent()
        put(net, AnItems.CRAFTING_CARD, CraftingCardSettings(listOf(ironName), refill = RefillMode.HALF))
        check("the plain card doesn't have the setting", handler(net).refill == RefillMode.EMPTY)
    }

    /** Two CPUs share a machine that finishes all iron before it starts on the gold, which takes longer than the
     *  timeout. With Shared Timeout the gold still waits, also on a CPU that is loaded again meanwhile. */
    private fun busyMachine(net: LiveNetwork, sets: ProcessingStorageBlockEntity) {
        val limit = 200
        sets.setItem(0, SmokeScenarios.recipe(net.level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_IRON, Items.IRON_INGOT, timeout = limit))
        sets.setItem(1, SmokeScenarios.recipe(net.level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_GOLD, Items.GOLD_INGOT, timeout = limit))
        val names = sets.getAllProcessingApis().map { it.name }
        put(net, AnItems.ADVANCED_CRAFTING_CARD, CraftingCardSettings(names, refill = RefillMode.CONTINUOUS))
        net.storage.clearContent()
        net.target.clearContent()
        net.storage.setItem(0, ItemStack(Items.RAW_IRON, 64))
        net.storage.setItem(1, ItemStack(Items.RAW_IRON, 1))
        for (slot in 1 until net.target.containerSize) net.target.setItem(slot, ItemStack(Items.BEDROCK, 64))
        net.run(100)
        val stalled = order(net, Items.IRON_INGOT, 65)!!
        check("the stalled machine gets its first load", net.runUntil(1000) { net.target.count(Items.RAW_IRON) == 64 })
        net.run(limit / 2)
        net.target.setItem(1, ItemStack.EMPTY)
        net.run(limit / 4)
        check("the stalled machine takes more inputs", net.target.count(Items.RAW_IRON) == 65)
        net.run(limit / 2)
        check("sending more inputs does not postpone a timeout", stalled.pending.isComplete && !stalled.pending.success)
        net.target.clearContent()
        net.run(100)

        fun ironFirst(shared: Boolean, reload: Boolean): List<CraftingHelper.PendingHandlerJob> {
            put(net, AnItems.ADVANCED_CRAFTING_CARD, CraftingCardSettings(names, parallel = true, sharedTimeout = shared))
            net.storage.clearContent()
            net.storage.setItem(0, ItemStack(Items.RAW_IRON, 12))
            net.storage.setItem(1, ItemStack(Items.RAW_GOLD, 2))
            net.run(100)
            val iron = order(net, Items.IRON_INGOT, 12)!!
            val gold = order(net, Items.GOLD_INGOT, 2)!!
            check("both recipes are in the busy machine", net.runUntil(1000) { net.target.count(Items.RAW_IRON) == 12 && net.target.count(Items.RAW_GOLD) == 2 })
            repeat(12) {
                net.target.removeItem((0 until net.target.containerSize).first { net.target.getItem(it).item == Items.RAW_IRON }, 1)
                net.target.setItem(net.target.containerSize - 1, ItemStack(Items.IRON_INGOT))
                net.run(limit / 4)
                if (it == 1 && reload) net.reload(gold.cpuPos)
            }
            return listOf(iron.pending, gold.pending)
        }
        check("Shared Timeout is off on a new card", !CraftingCardSettings().sharedTimeout)
        val (before, alone) = ironFirst(shared = false, reload = false)
        check("without Shared Timeout a craft fails while its machine makes something else", alone.isComplete && !alone.success)
        net.runUntil(4000) { before.isComplete }
        net.target.clearContent()

        val (iron, gold) = ironFirst(shared = true, reload = false)
        check("with Shared Timeout it waits", !gold.isComplete) { gold.failReason }
        check("it fails once the machine makes nothing at all", net.runUntil(limit * 2) { gold.isComplete } && !gold.success)
        check("the craft the machine worked on is done", net.runUntil(4000) { iron.isComplete } && iron.success) { iron.failReason }
        net.target.clearContent()

        ironFirst(shared = true, reload = true)
        net.target.clearContent()
        net.target.setItem(0, ItemStack(Items.GOLD_INGOT, 2))
        check("it waits after a reload too", net.runUntil(4000) { net.storage.count(Items.GOLD_INGOT) == 2 }) { net.target.count(Items.GOLD_INGOT) }
        net.target.clearContent()
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
    }

    /** The node is under the furnace: inputs go in at the top, outputs come out where the card is. */
    private fun advanced(net: LiveNetwork, names: List<String>) {
        put(net, AnItems.ADVANCED_CRAFTING_CARD, CraftingCardSettings(tagMode = true, tag = "smelting", insertFace = RelDir.UP))
        check("a tag handles all its recipes", names.all { find(net, it) is CardHandlerPos && AnTagRegistry.findBound(net.node.networkId, it) == null })
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.RAW_IRON, 2))
        net.storage.setItem(1, ItemStack(Items.RAW_GOLD, 2))
        net.target.setItem(1, ItemStack(Items.COAL, 4))
        val iron = order(net, Items.IRON_INGOT, 2)
        check("a furnace craft starts", iron != null)
        check("a furnace smelts for the network", net.runUntil(4000) { net.storage.count(Items.IRON_INGOT) == 2 && iron!!.pending.isComplete }) {
            "${net.storage.count(Items.IRON_INGOT)} ingots, furnace ${(0..2).map { net.target.getItem(it) }}"
        }
        val gold = order(net, Items.GOLD_INGOT, 2)
        check("the tag's other recipe runs through the same card", net.runUntil(4000) { net.storage.count(Items.GOLD_INGOT) == 2 && gold?.pending?.isComplete == true }) {
            "${net.storage.count(Items.GOLD_INGOT)} ingots, furnace ${(0..2).map { net.target.getItem(it) }}"
        }
        check("the fuel is left in the furnace", net.target.getItem(1).`is`(Items.COAL)) { net.target.getItem(1) }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.run(2)
        check("taking the card out frees the tag", names.all { find(net, it) == null })
    }
}
