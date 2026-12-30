package alsderda.advancednodes.smoke

import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.ProcessingHandlerBlock
import damien.nodeworks.block.entity.BroadcastAntennaBlockEntity
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.InstructionStorageBlockEntity
import damien.nodeworks.block.entity.NetworkControllerBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.ReceiverAntennaBlockEntity
import damien.nodeworks.block.entity.StorageMeterBlockEntity
import damien.nodeworks.block.entity.VariableBlockEntity
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.network.BlockedPairsData
import damien.nodeworks.network.Connectable
import damien.nodeworks.network.CraftPreviewResponsePayload
import damien.nodeworks.network.DiagnosticTopologyChunkPayload
import damien.nodeworks.network.NetworkConflict
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.network.ProcessingApiSnapshot
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.DiagnosticOpenData
import damien.nodeworks.screen.NetworkControllerOpenData
import damien.nodeworks.script.CraftTreeBuilder
import damien.nodeworks.script.CraftingHelper
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.ScriptEngine
import damien.nodeworks.script.cpu.Operation
import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtOps
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.FullChunkStatus
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.ChestBlock
import net.neoforged.neoforge.network.connection.ConnectionType
import java.util.UUID

/** What the game remembers of a network: kept until something changes, and on its own in a part cut off from its controller. */
internal object NetworkStateChecks {

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos, far: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build()
        // As in a real game, where only a reported change makes for a new walk.
        NetworkDiscovery.recheckTicks = NetworkDiscovery.RECHECK_TICKS
        try {
            changes(net)
            others(net)
            conflicts(net)
            linked(net)
            sideBySide(net)
            spliced(net)
            antenna(net)
            lowestAntenna(net)
            savedLinks()
            halfAChest(net)
        } finally {
            NetworkDiscovery.recheckTicks = 1
            net.clear()
        }
        cutOff(net, level, far)
    }

    private fun changes(net: LiveNetwork) {
        val level = net.level
        fun now() = NetworkDiscovery.discoverNetwork(level, net.origin)
        net.run(5)
        val before = now()
        net.run(100)
        check("a network that stays the same is not looked up again", now() === before)
        check("from any of its blocks", NetworkDiscovery.discoverNetwork(level, net.nodePos) === before)

        var last = before
        /** Within the same tick, before anything runs. */
        fun noticed(what: String, change: () -> Unit, seen: (NetworkSnapshot) -> Boolean) {
            change()
            val after = now()
            check("$what is noticed right away", after !== last && seen(after)) { after }
            last = after
        }

        noticed("a card put in", { net.node.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD)) }) { it.storageCards.size == 2 }
        noticed("a card taken out", { net.node.setStack(Direction.UP, 0, ItemStack.EMPTY) }) { it.storageCards.size == 1 }
        val sets = level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity
        val set = sets.getItem(0).copy()
        noticed("an Instruction Set taken out", { sets.removeItem(0, 1) }) { it.crafters.isEmpty() }
        noticed("an Instruction Set put in", { sets.setItem(0, set.copy()) }) { it.crafters.size == 1 }
        noticed("an Instruction Set taken without an update", { sets.removeItemNoUpdate(0) }) { it.crafters.isEmpty() }
        sets.setItem(0, set)
        last = now()
        noticed("a block put next to it", {
            SmokeScenarios.place(level, net.freePos, ModBlocks.VARIABLE.defaultBlockState())
            (level.getBlockEntity(net.freePos) as VariableBlockEntity).variableName = "first"
        }) { it.variables.singleOrNull()?.name == "first" }
        noticed("a new name", { (level.getBlockEntity(net.freePos) as VariableBlockEntity).variableName = "second" }) { it.variables.singleOrNull()?.name == "second" }
        noticed("a block taken away", { level.removeBlock(net.freePos, false) }) { it.variables.isEmpty() }

        val cpuPos = now().cpus.single().pos
        val capacity = now().cpus.single().bufferCapacity
        val storage = BlockPos.betweenClosedStream(cpuPos.offset(-1, -1, -1), cpuPos.offset(1, 1, 1)).map { it.immutable() }
            .filter { level.getBlockState(it).block === ModBlocks.CRAFTING_STORAGE }.findFirst().orElseThrow()
        level.removeBlock(storage, false)
        net.run(3)
        check("a Crafting CPU that lost its storage is noticed", now().cpus.single().bufferCapacity < capacity) { now().cpus }
        SmokeScenarios.place(level, storage, ModBlocks.CRAFTING_STORAGE.defaultBlockState())
        net.run(3)
        check("and one that got it back", now().cpus.single().bufferCapacity == capacity) { now().cpus }

        val idle = now()
        net.storage.setItem(0, ItemStack(LiveNetwork.LOG, 1))
        val craft = CraftingHelper.submit("minecraft:oak_planks", 4, level, idle)
        check("a craft starts", craft.result != null) { craft.reason }
        check("a Crafting CPU at work reads as busy without a new walk", (level.getBlockEntity(cpuPos) as CraftingCoreBlockEntity).isCrafting == idle.cpus.single().isBusy && now() === idle)
        net.runUntil(3000) { !idle.cpus.single().isBusy }
        check("the craft finishes", net.storage.count(LiveNetwork.PLANKS) == 4 && !idle.cpus.single().isBusy) { "${net.storage.count(LiveNetwork.PLANKS)}, busy ${idle.cpus.single().isBusy}" }

        // Changed behind everyone's back, which only the regular check can find.
        val stale = now()
        (level.getBlockEntity(net.origin.east()) as NodeBlockEntity).getItem(Direction.UP.ordinal * NodeBlockEntity.SLOTS_PER_SIDE)
            .set(DataComponents.CUSTOM_NAME, Component.literal("sneaky"))
        val missed = NetworkDiscovery.missedChanges
        check("a change nobody reported goes unseen at first", now() === stale)
        net.run((NetworkDiscovery.RECHECK_TICKS * 5 / 4).toInt() + 1)
        check("and is found by the regular check", now().storageCards.single().alias == "sneaky" && NetworkDiscovery.missedChanges == missed + 1) { NetworkDiscovery.missedChanges - missed }
        expectedMisses = 1
    }

    /** A second network a few blocks above, with one named block. */
    private fun neighbour(net: LiveNetwork): VariableBlockEntity {
        val controller = net.origin.above(6)
        SmokeScenarios.place(net.level, controller, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
        SmokeScenarios.place(net.level, controller.east(), ModBlocks.VARIABLE.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(net.level, controller)
        net.run(5)
        return net.level.getBlockEntity(controller.east()) as VariableBlockEntity
    }

    /** A change in one network leaves what is remembered of the others alone. */
    private fun others(net: LiveNetwork) {
        val level = net.level
        val variable = neighbour(net)
        fun now() = NetworkDiscovery.discoverNetwork(level, net.origin)
        fun other() = NetworkDiscovery.discoverNetwork(level, variable.blockPos)
        val before = now()
        val controller = variable.blockPos.west()
        other()
        // Unreported, so only a new walk would find it.
        val card = (level.getBlockEntity(net.origin.east()) as NodeBlockEntity).getItem(Direction.UP.ordinal * NodeBlockEntity.SLOTS_PER_SIDE)
        val name = card.get(DataComponents.CUSTOM_NAME)
        card.set(DataComponents.CUSTOM_NAME, Component.literal("unseen"))
        variable.variableName = "elsewhere"
        check("a change is noticed in its own network", other().variables.single().name == "elsewhere") { other() }
        check("and makes no other network walk again", now() === before)
        level.removeBlock(variable.blockPos, false)
        check("nor does a block taken away there", NetworkDiscovery.discoverNetwork(level, controller).let { it.controller != null && it.variables.isEmpty() } && now() === before)
        NetworkDiscovery.changed(level, net.origin.east())
        check("until something changes there too", now().storageCards.single().alias == "unseen") { now() }
        if (name == null) card.remove(DataComponents.CUSTOM_NAME) else card.set(DataComponents.CUSTOM_NAME, name)
        NetworkDiscovery.changed(level, net.origin.east())
        level.removeBlock(controller, false)
        net.run(5)
    }

    /** A Controller says what shut its network down. */
    private fun conflicts(net: LiveNetwork) {
        val level = net.level
        val id = net.controllerId()
        fun reason() = NodeConnectionHelper.findConflict(level, net.origin)
        check("nothing is wrong with a working network", id != null && reason() == null) { "$id, ${reason()}" }

        val second = net.freePos
        SmokeScenarios.place(level, second, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
        net.run(5)
        check("a second Controller is named", net.controllerId() == null && reason() == NetworkConflict(NetworkConflict.Cause.SECOND_CONTROLLER, second)) { "${net.controllerId()}, ${reason()}" }
        level.removeBlock(second, false)
        net.run(5)
        check("and gone with it", net.controllerId() == id && reason() == null) { "${net.controllerId()}, ${reason()}" }

        val handler = net.freePos
        SmokeScenarios.place(level, handler, ModBlocks.PROCESSING_HANDLER.defaultBlockState().setValue(ProcessingHandlerBlock.FACING, Direction.WEST))
        val subnet = listOf(handler.west(), handler.west().above(), handler.above())
        for (pos in subnet) SmokeScenarios.place(level, pos, ModBlocks.PIPE.defaultBlockState())
        net.run(5)
        check("a Handler with a subnet of its own is fine", net.controllerId() == id && reason() == null) { "${net.controllerId()}, ${reason()}" }
        val bridge = net.origin.above()
        SmokeScenarios.place(level, bridge, ModBlocks.PIPE.defaultBlockState())
        net.run(5)
        val found = reason()
        check("a Handler whose subnet touches the main network is named", net.controllerId() == null && found == NetworkConflict(NetworkConflict.Cause.HANDLER_SUBNET, handler)) { "${net.controllerId()}, $found" }

        val data = NetworkControllerOpenData(net.origin, 0, "", 0, 0, 0, false, true, 0, found)
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess(), ConnectionType.NEOFORGE)
        NetworkControllerOpenData.STREAM_CODEC.encode(buf, data)
        check("the reason reaches the screen", NetworkControllerOpenData.STREAM_CODEC.decode(buf) == data)

        level.removeBlock(bridge, false)
        net.run(5)
        check("the network is back without the bridge", net.controllerId() == id && reason() == null) { "${net.controllerId()}, ${reason()}" }
        for (pos in subnet + handler) level.removeBlock(pos, false)
        net.run(5)
    }

    private fun LiveNetwork.controllerId() = (level.getBlockEntity(origin) as NetworkControllerBlockEntity).networkId

    /** A laser link joins two networks, and both notice. */
    private fun linked(net: LiveNetwork) {
        val level = net.level
        val near = net.freePos
        val far = near.above(6)
        val variable = far.above()
        SmokeScenarios.place(level, near, ModBlocks.FOCUS_NODE.defaultBlockState())
        SmokeScenarios.place(level, far, ModBlocks.FOCUS_NODE.defaultBlockState())
        SmokeScenarios.place(level, variable, ModBlocks.VARIABLE.defaultBlockState())
        (level.getBlockEntity(variable) as VariableBlockEntity).variableName = "far"
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        NodeConnectionHelper.propagateNetworkId(level, far)
        net.run(5)
        fun at(pos: BlockPos) = NetworkDiscovery.discoverNetwork(level, pos)
        check("two networks before a link", at(near).variables.isEmpty() && at(far).variables.size == 1 && at(far).controller == null) { "${at(near)}, ${at(far)}" }
        val link = NodeConnectionHelper.connect(level, far, near)
        check("a link is noticed at both ends", at(near).variables.size == 1 && at(far).controller != null) { "$link, ${at(near)}, ${at(far)}" }
        NodeConnectionHelper.disconnect(level, near, far)
        check("also when it goes", at(near).variables.isEmpty() && at(far).controller == null) { "${at(near)}, ${at(far)}" }
        for (pos in listOf(variable, far, near)) level.removeBlock(pos, false)
        net.run(5)
    }

    /** Something in the way of one laser link leaves the one next to it alone. */
    private fun sideBySide(net: LiveNetwork) {
        val level = net.level
        val near = listOf(net.freePos, net.freePos.west(2))
        val far = near.map { it.above(6) }
        val names = far.map { it.above() }
        for (pos in near + far) SmokeScenarios.place(level, pos, ModBlocks.FOCUS_NODE.defaultBlockState())
        for (pos in names) {
            SmokeScenarios.place(level, pos, ModBlocks.VARIABLE.defaultBlockState())
            (level.getBlockEntity(pos) as VariableBlockEntity).variableName = "far"
        }
        for (i in 0..1) NodeConnectionHelper.connect(level, near[i], far[i])
        net.run(5)
        fun open() = near.map { NetworkDiscovery.discoverNetwork(level, it).variables.size == 1 }
        check("two links side by side", open() == listOf(true, true), ::open)
        SmokeScenarios.place(level, near[0].above(3), Blocks.STONE.defaultBlockState())
        check("a wall cuts only the link it stands in", open() == listOf(false, true), ::open)
        net.run(5)
        check("also later", open() == listOf(false, true), ::open)
        level.removeBlock(near[0].above(3), false)
        check("and nothing once it is gone", open() == listOf(true, true), ::open)
        for (pos in names + far + near) level.removeBlock(pos, false)
        net.run(5)
    }

    /** A Focus Node put into the first of several links of another. */
    private fun spliced(net: LiveNetwork) {
        val level = net.level
        val from = net.freePos
        val middle = from.above(3)
        val ends = listOf(from.above(6), from.above(6).east(4))
        for (pos in ends + from) SmokeScenarios.place(level, pos, ModBlocks.FOCUS_NODE.defaultBlockState())
        for (end in ends) NodeConnectionHelper.connect(level, from, end)
        net.run(5)
        val placed = runCatching { SmokeScenarios.place(level, middle, ModBlocks.FOCUS_NODE.defaultBlockState()) }
        fun links(pos: BlockPos) = (level.getBlockEntity(pos) as Connectable).getConnections().toSet()
        check("a Focus Node in the middle of a link joins it, also when its end has more links",
            placed.isSuccess && links(from) == setOf(middle, ends[1]) && links(middle) == setOf(from, ends[0]) && links(ends[0]) == setOf(middle)) {
            "$placed, ${links(from)}, ${links(middle)}, ${links(ends[0])}"
        }
        for (pos in ends + middle + from) level.removeBlock(pos, false)
        net.run(5)
    }

    /** Recipes that come in over an antenna change in the network that sends them. */
    private fun antenna(net: LiveNetwork) {
        val level = net.level
        val storagePos = net.origin.above(10)
        val sender = storagePos.east()
        SmokeScenarios.place(level, storagePos, ModBlocks.PROCESSING_STORAGE.defaultBlockState())
        SmokeScenarios.place(level, storagePos.west(), ModBlocks.PROCESSING_STORAGE.defaultBlockState())
        SmokeScenarios.place(level, sender, ModBlocks.BROADCAST_ANTENNA.defaultBlockState())
        SmokeScenarios.place(level, net.freePos, ModBlocks.RECEIVER_ANTENNA.defaultBlockState())
        val crystal = ItemStack(ModItems.LINK_CRYSTAL)
        (level.getBlockEntity(sender) as Container).setItem(0, crystal)
        (level.getBlockEntity(net.freePos) as Container).setItem(0, crystal.copy())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        net.run(5)
        fun recipes() = NetworkDiscovery.discoverNetwork(level, net.origin).processingApis.sumOf { it.apis.size }
        check("an antenna without recipes", recipes() == 0) { recipes() }
        val near = level.getBlockEntity(storagePos) as Container
        val second = level.getBlockEntity(storagePos.west()) as Container
        near.setItem(0, SmokeScenarios.recipe(level, ModItems.PROCESSING_SET, Items.SAND, Items.GLASS))
        check("a recipe put in behind the antenna is noticed right away", recipes() == 1) { recipes() }
        // The storage behind the antenna is on no network yet.
        val far = NetworkDiscovery.discoverNetwork(level, net.origin)
        val sent = far.processingApis.single()
        val own = ProcessingApiSnapshot(net.origin, sent.apis)
        check("a recipe of the network's own is found before one from a storage without a network",
            far.copy(processingApis = listOf(sent, own)).findProcessingApiByName(sent.apis.single().name, null)?.apiStorage === own)
        second.setItem(0, SmokeScenarios.recipe(level, ModItems.PROCESSING_SET, Items.RAW_IRON, Items.IRON_INGOT))
        check("also in the next storage", recipes() == 2) { recipes() }
        // The terminals of the sending network come along, from a walk of its own.
        val controller = storagePos.above()
        val terminal = storagePos.west(2)
        SmokeScenarios.place(level, controller, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, controller)
        net.run(5)
        fun terminals() = NetworkDiscovery.discoverNetwork(level, net.origin).processingApis.single().remoteTerminalPositions.orEmpty()
        check("the sending network has no terminal", terminals().isEmpty(), ::terminals)
        val other = sender.below()
        SmokeScenarios.place(level, other, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
        SmokeScenarios.place(level, terminal, ModBlocks.TERMINAL.defaultBlockState())
        check("a terminal put there is noticed right away", terminals() == listOf(terminal), ::terminals)
        val from = NetworkDiscovery.discoverNetwork(level, net.origin).processingApis.single().remoteNetworkId
        val ids = listOf(controller, other).map { (level.getBlockEntity(it) as NetworkControllerBlockEntity).permanentId }
        check("the recipes belong to the storage's network, not to another one the antenna touches", from == ids[0]) { "$from of $ids" }
        // The same recipe on both networks the antenna touches.
        val theirs = other.east()
        SmokeScenarios.place(level, other, ModBlocks.PROCESSING_STORAGE.defaultBlockState())
        SmokeScenarios.place(level, theirs, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
        (level.getBlockEntity(other) as Container).setItem(0, near.getItem(0).copy())
        net.run(5)
        val network = NetworkDiscovery.discoverNetwork(level, net.origin)
        val both = listOf(controller, theirs).map { (level.getBlockEntity(it) as NetworkControllerBlockEntity).permanentId }
        check("recipes of two networks come over one antenna", network.processingApis.associate { it.remoteNetworkId to it.apis.size } == mapOf(both[0] to 2, both[1] to 1)) {
            network.processingApis.map { it.remoteNetworkId to it.apis.size }
        }
        val name = network.processingApis.first { it.remoteNetworkId == both[1] }.apis.single().name
        check("a recipe both have is found on the one it was planned for", both.all { network.findProcessingApiByName(name, it)?.apiStorage?.remoteNetworkId == it })
        check("not on another when that one is gone", network.findProcessingApiByName(name, UUID.randomUUID()) == null)
        val op = Operation.Process(1, emptyList(), name, emptyList(), emptyList(), provider = both[1])
        val saved = CompoundTag().also { op.saveToNBT(it, level.registryAccess()) }
        check("also after a reload", (Operation.loadFromNBT(saved, level.registryAccess()) as Operation.Process).provider == both[1]) { saved }
        // The longest name a network can have.
        (level.getBlockEntity(theirs) as NetworkControllerBlockEntity).networkName = "n".repeat(32)
        (level.getBlockEntity(controller) as NetworkControllerBlockEntity).networkName = "m".repeat(32)
        val tree = CraftTreeBuilder.buildCraftTree("minecraft:glass", 1, level, network)
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess(), ConnectionType.NEOFORGE)
        CraftPreviewResponsePayload.CODEC.encode(buf, CraftPreviewResponsePayload(1, tree))
        check("a craft from a network with a long name can be sent", CraftPreviewResponsePayload.CODEC.decode(buf).tree?.resolvedBy == tree.resolvedBy && tree.resolvedBy.length > 32) { tree.resolvedBy }
        CraftPreviewResponsePayload.CODEC.encode(buf, CraftPreviewResponsePayload(1, tree.copy(itemName = "i".repeat(300))))
        check("so can one of an item with a long name", CraftPreviewResponsePayload.CODEC.decode(buf).tree?.itemName == "i".repeat(128))
        val block = DiagnosticOpenData.NetworkBlock(other, "placer", emptyList(), emptyList(), listOf("Filter: " + "f".repeat(256)))
        DiagnosticTopologyChunkPayload.CODEC.encode(buf, DiagnosticTopologyChunkPayload(listOf(block), true))
        check("and a device with the longest filter", DiagnosticTopologyChunkPayload.CODEC.decode(buf).blocks.single().details.single().length == 256)
        for (pos in listOf(theirs, other, terminal, controller)) level.removeBlock(pos, false)
        near.setItem(0, ItemStack.EMPTY)
        second.setItem(0, ItemStack.EMPTY)
        check("and when they are gone", recipes() == 0) { recipes() }
        for (pos in listOf(net.freePos, sender, storagePos, storagePos.west())) level.removeBlock(pos, false)
        net.run(5)
    }

    /** Below the lowest layer nothing is loaded, which says nothing about the antenna's chunk. */
    private fun lowestAntenna(net: LiveNetwork) {
        val level = net.level
        val sender = BlockPos(net.origin.x + 20, level.minY, net.origin.z)
        val chest = sender.east()
        val old = listOf(sender, chest).associateWith(level::getBlockState)
        SmokeScenarios.place(level, chest, ModBlocks.PROCESSING_STORAGE.defaultBlockState())
        SmokeScenarios.place(level, sender, ModBlocks.BROADCAST_ANTENNA.defaultBlockState())
        SmokeScenarios.place(level, net.freePos, ModBlocks.RECEIVER_ANTENNA.defaultBlockState())
        val crystal = ItemStack(ModItems.LINK_CRYSTAL)
        val antenna = level.getBlockEntity(sender) as BroadcastAntennaBlockEntity
        antenna.setItem(0, crystal)
        antenna.setItem(1, ItemStack(ModItems.DIMENSION_RANGE_UPGRADE))
        (level.getBlockEntity(net.freePos) as Container).setItem(0, crystal.copy())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        net.run(5)
        check("the antenna is in reach", (level.getBlockEntity(net.freePos) as ReceiverAntennaBlockEntity).getBroadcastAntenna(level) === antenna)
        val before = NetworkDiscovery.discoverNetwork(level, net.origin)
        // Unreported, so only a new walk would find it.
        val card = (level.getBlockEntity(net.origin.east()) as NodeBlockEntity).getItem(Direction.UP.ordinal * NodeBlockEntity.SLOTS_PER_SIDE)
        val name = card.get(DataComponents.CUSTOM_NAME)
        card.set(DataComponents.CUSTOM_NAME, Component.literal("unseen"))
        net.run(3)
        check("an antenna on the lowest layer doesn't make for a new walk every tick", NetworkDiscovery.discoverNetwork(level, net.origin) === before)
        if (name == null) card.remove(DataComponents.CUSTOM_NAME) else card.set(DataComponents.CUSTOM_NAME, name)
        level.removeBlock(net.freePos, false)
        for ((pos, state) in old) level.setBlockAndUpdate(pos, state)
        net.run(5)
    }

    /** Which laser links are blocked is saved. The numbers from before say nothing about a link anymore. */
    private fun savedLinks() {
        val link = NodeConnectionHelper.pairKey(BlockPos(-3, 64, 7), BlockPos(5, 70, -9))
        val saved = BlockedPairsData.CODEC.encodeStart(NbtOps.INSTANCE, BlockedPairsData(listOf(link))).getOrThrow()
        check("blocked links are saved", BlockedPairsData.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow().pairs == setOf(link)) { saved }
        val old = CompoundTag().also { it.putLongArray("pairs", longArrayOf(-25769803777L)) }
        check("a save from before is read", BlockedPairsData.CODEC.parse(NbtOps.INSTANCE, old).result().map { it.pairs.isEmpty() }.orElse(false))
    }

    /** Both halves show the same items, so one stands for both until it is gone. */
    private fun halfAChest(net: LiveNetwork) {
        net.doubleChest()
        val cache = NetworkInventoryCache.getOrCreate(net.level, net.origin)
        val halves = listOf(net.storagePos, net.origin.east().south().above())
        for ((gone, left) in listOf(halves, halves.reversed())) {
            for (half in halves) (net.level.getBlockEntity(half) as Container).clearContent()
            (net.level.getBlockEntity(left) as Container).setItem(0, ItemStack(Items.COBBLESTONE, 9))
            net.run(25)
            check("a double chest counts once", cache.count("minecraft:cobblestone") == 9L) { cache.count("minecraft:cobblestone") }
            val state = net.level.getBlockState(gone)
            net.level.removeBlock(gone, false)
            net.run(25)
            check("what is in the half that is left still counts", cache.count("minecraft:cobblestone") == 9L) { cache.count("minecraft:cobblestone") }
            SmokeScenarios.place(net.level, gone, state)
            net.level.setBlockAndUpdate(left, net.level.getBlockState(left).setValue(ChestBlock.TYPE, state.getValue(ChestBlock.TYPE).opposite))
            net.run(5)
        }
        net.singleBarrel()
    }

    /** Misses the check above provoked. */
    var expectedMisses = 0
        private set

    private const val LENGTH = 96

    /** A row of pipes with a storage at both ends, the controller at one. Then the chunks of one end unload. */
    private fun cutOff(net: LiveNetwork, level: ServerLevel, near: BlockPos) {
        val chunks = (near.x - 16 shr 4)..(near.x + LENGTH + 16 shr 4)
        fun load(which: IntRange, on: Boolean) {
            for (x in which) for (dz in -1..1) level.setChunkForced(x, (near.z shr 4) + dz, on)
        }
        val nearNode = near.east()
        val farNode = near.east(LENGTH)
        val farChest = farNode.south()
        val farCpu = farNode.east(2)
        /** Chunks load, start ticking and unload in the background, which takes long when ticks go by this fast. */
        fun eventually(done: () -> Boolean): Boolean {
            val until = System.nanoTime() + 20_000_000_000L
            while (!done() && System.nanoTime() < until) {
                net.run(1)
                Thread.sleep(2)
            }
            return done()
        }
        fun works(pos: BlockPos) = eventually {
            level.isLoaded(pos) && level.areEntitiesLoaded(ChunkPos.pack(pos)) && level.getChunkAt(pos).fullStatus.isOrAfter(FullChunkStatus.ENTITY_TICKING)
        }
        load(chunks, true)
        check("both ends tick", works(near) && works(farChest))
        SmokeScenarios.place(level, near, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
        for (node in listOf(nearNode, farNode)) {
            SmokeScenarios.place(level, node, ModBlocks.NODE.defaultBlockState())
            SmokeScenarios.place(level, node.above(), Blocks.BARREL.defaultBlockState())
            (level.getBlockEntity(node) as NodeBlockEntity).setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))
        }
        for (i in 2 until LENGTH) SmokeScenarios.place(level, near.east(i), ModBlocks.PIPE.defaultBlockState())
        SmokeScenarios.place(level, farChest, ModBlocks.IMPORT_CHEST.defaultBlockState())
        SmokeScenarios.place(level, farNode.east(), ModBlocks.INSTRUCTION_STORAGE.defaultBlockState())
        SmokeScenarios.place(level, farCpu.east(), ModBlocks.CRAFTING_STORAGE.defaultBlockState())
        SmokeScenarios.place(level, farCpu, ModBlocks.CRAFTING_CORE.defaultBlockState())
        val set = ItemStack(ModItems.INSTRUCTION_SET)
        InstructionSet.setRecipe(set, listOf("minecraft:oak_log") + List(8) { "" }, "minecraft:oak_planks", outputCount = 4)
        (level.getBlockEntity(farNode.east()) as InstructionStorageBlockEntity).setItem(0, set)
        val meterPos = farNode.below()
        SmokeScenarios.place(level, meterPos, ModBlocks.STORAGE_METER.defaultBlockState())
        fun meter() = level.getBlockEntity(meterPos) as StorageMeterBlockEntity
        fun signal() = level.getSignal(meterPos, Direction.UP)
        fun meterState() = "${meter().displayCount} of ${meter().threshold}, signal ${signal()}, controller ${meter().hasController}"
        fun meterIsLow() = net.runUntil(100) { meter().hasController && meter().displayCount == 30L && signal() == 15 }
        fun meterIsOff() = !meter().hasController && meter().displayCount == 0L && signal() == 0
        meter().target = ItemStack(Items.COBBLESTONE)
        meter().threshold = 64
        meter().autocraftEnabled = false
        NodeConnectionHelper.propagateNetworkId(level, near)
        fun barrel(node: BlockPos) = level.getBlockEntity(node.above()) as Container
        fun chest() = level.getBlockEntity(farChest) as Container
        fun at(pos: BlockPos) = NetworkDiscovery.discoverNetwork(level, pos)
        fun stored(pos: BlockPos) = NetworkInventoryCache.getOrCreate(level, pos).also { it.readAllNow() }.count("minecraft:cobblestone")
        barrel(nearNode).setItem(0, ItemStack(Items.COBBLESTONE, 10))
        barrel(farNode).setItem(0, ItemStack(Items.COBBLESTONE, 20))
        net.run(5)
        check("both ends are one network", at(near) === at(farChest) && at(near).storageCards.size == 2) { at(farChest) }
        check("with one count", stored(farChest) == 30L && stored(near) == 30L)
        check("a Storage Meter at the far end counts it all and gives a signal", meterIsLow(), ::meterState)

        fun cpu() = level.getBlockEntity(farCpu) as CraftingCoreBlockEntity
        barrel(farNode).setItem(5, ItemStack(LiveNetwork.LOG))
        val started = CraftingHelper.submit("minecraft:oak_planks", 4, level, at(farChest))
        check("a craft starts", started.result != null) { started.reason }
        val nearChunks = chunks.first..(chunks.first + 3)
        load(chunks.first..(chunks.last - 3), false)
        // Every walk touches the chunks it goes through, and one per tick would keep them loaded.
        NetworkDiscovery.recheckTicks = NetworkDiscovery.RECHECK_TICKS
        check("the controller unloads", eventually { !level.isLoaded(near) } && works(farChest))
        NetworkDiscovery.recheckTicks = 1
        net.run(5)
        check("the far end knows that it is cut off", at(farChest).let { it.isCutOff && !it.hasController && it.storageCards.size == 1 }) { at(farChest) }
        check("and counts only its own storage", stored(farChest) == 20L) { stored(farChest) }
        check("the Storage Meter there is off", meterIsOff(), ::meterState)
        chest().setItem(0, ItemStack(Items.DIRT, 8))
        net.run(100)
        check("nothing works on its own there", chest().count(Items.DIRT) == 8)
        val refusal = CraftingHelper.submit("minecraft:oak_planks", 12, level, at(farChest), submitterUuid = UUID(0, 1))
        check("a craft a player orders there is refused", (refusal as? CraftingHelper.Submission.Rejected)?.kind == CraftingHelper.Refusal.NO_CONTROLLER) { refusal.reason }
        check("a script doesn't start there", !ScriptEngine(level, farNode, farNode) { _, _ -> }.start(mapOf("main" to "local a = 1")))
        net.run(1000)
        net.reload(farCpu)
        net.run(2000)
        check("a craft from before waits, also when its CPU loads anew", cpu().isCrafting && barrel(farNode).count(LiveNetwork.PLANKS) == 0) { "${cpu().isCrafting}, ${barrel(farNode).count(LiveNetwork.PLANKS)}" }

        load(chunks, true)
        check("the connection comes back", works(near) && works(farChest) && net.runUntil(1200) { at(farChest).controller != null })
        check("and it goes on by itself", net.runUntil(100) { chest().isEmpty })
        check("the Storage Meter too", meterIsLow(), ::meterState)
        check("both ends count as one again", net.runUntil(20) { stored(farChest) == 30L } && at(near) === at(farChest)) { stored(farChest) }

        check("and the craft", net.runUntil(3000) { !cpu().isCrafting } && barrel(farNode).count(LiveNetwork.PLANKS) == 4) { barrel(farNode).count(LiveNetwork.PLANKS) }

        // Now only the middle goes, with both ends at work.
        val whole = ScriptEngine(level, farNode, farNode) { _, _ -> }
        check("a script starts", whole.start(mapOf("main" to "local a = 1")))
        check("on the count of the whole network", whole.inventoryCache === NetworkInventoryCache.getOrCreate(level, near))
        val ends = listOf(near.x shr 4, farCpu.x shr 4)
        load(chunks, false)
        for (x in ends) load(x..x, true)
        NetworkDiscovery.recheckTicks = NetworkDiscovery.RECHECK_TICKS
        check("the middle unloads", eventually { !level.isLoaded(near.east(LENGTH / 2)) } && works(near) && works(farChest))
        NetworkDiscovery.recheckTicks = 1
        net.run(5)
        check("the ends are apart", at(near).let { it.controller != null && !it.isCutOff } && at(farChest).let { it.isCutOff }) { "${at(near)}, ${at(farChest)}" }
        fun counted(pos: BlockPos) = NetworkInventoryCache.getOrCreate(level, pos).count("minecraft:cobblestone")
        check("each comes to count its own by itself", net.runUntil(40) { counted(near) == 10L && counted(farChest) == 20L }) { "${counted(near)}, ${counted(farChest)}" }
        check("each counts its own", stored(near) == 10L && stored(farChest) == 20L) { "${stored(near)}, ${stored(farChest)}" }
        check("the script goes by its own end", whole.inventoryCache === NetworkInventoryCache.getOrCreate(level, farChest))
        whole.stop()
        load(chunks, true)
        check("the middle comes back", works(near) && works(farChest) && net.runUntil(1200) { at(farChest) === at(near) })
        check("with one count again", stored(near) == 30L) { stored(near) }

        // The far end is the last to use the count, and nobody else asks for it afterwards.
        val shared = NetworkInventoryCache.getOrCreate(level, farChest)
        var lowest = Long.MAX_VALUE
        load((chunks.first + 4)..chunks.last, false)
        check("the far end unloads", eventually { lowest = minOf(lowest, shared.count("minecraft:cobblestone")); !level.isLoaded(farChest) } && works(near))
        net.runUntil(60) { lowest = minOf(lowest, shared.count("minecraft:cobblestone")); false }
        check("the count goes on without whoever used it last", lowest == 10L && shared.count("minecraft:cobblestone") == 10L) { "$lowest, ${shared.count("minecraft:cobblestone")}" }
        net.run(5)
        check("the end with the controller goes on", at(near).let { it.controller != null && !it.isCutOff && it.storageCards.size == 1 }) { at(near) }
        check("without what it can't reach", stored(near) == 10L) { stored(near) }
        check("only those chunks are left", level.isLoaded(BlockPos(nearChunks.first * 16, near.y, near.z)))

        load(chunks, true)
        works(near) && works(farChest)
        check("the Storage Meter works again", net.runUntil(1200) { meter().hasController } && meterIsLow(), ::meterState)
        level.removeBlock(near, false)
        check("and is off in a network without a controller", net.runUntil(20, ::meterIsOff) && meter().networkId != null, ::meterState)
        level.removeBlock(meterPos, false)
        for (i in 0..LENGTH + 3) for (y in 1 downTo 0) level.removeBlock(near.offset(i, y, 0), false)
        level.removeBlock(farChest, false)
        load(chunks, false)
    }
}
