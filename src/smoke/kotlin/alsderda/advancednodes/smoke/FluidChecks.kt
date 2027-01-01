package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.card.TransferType
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.StorageCard
import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.card.TransferCard
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkStorageHelper
import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.nbt.NbtOps
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LayeredCauldronBlock
import net.minecraft.world.level.material.Fluid
import net.minecraft.world.level.material.Fluids
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.transfer.DelegatingResourceHandler
import net.neoforged.neoforge.transfer.fluid.FluidResource
import net.neoforged.neoforge.transfer.fluid.FluidStacksResourceHandler
import net.neoforged.neoforge.transfer.transaction.TransactionContext

/** Vanilla has no tank with more than a bucket, so for these checks a sponge is one with two compartments. */
internal object TestTanks {
    const val CAPACITY = 50_000
    /** Holds items as well. */
    val MACHINE: Block = Blocks.DROPPER
    private val tanks = HashMap<BlockPos, Tank>()

    /** One that can be closed, as the sides of a machine are. */
    open class Tank(capacity: Int = CAPACITY, compartments: Int = 2) : FluidStacksResourceHandler(compartments, capacity) {
        var takes = true
        var gives = true
        /** After the first time, it only takes this much more, whatever it said then. */
        var takesLater: Int? = null
        /** The most a compartment takes at once, as in machines whose tanks have a transfer rate. */
        var perInsert = Int.MAX_VALUE
        /** The block makes a new handler each time it is asked for one, as some machines do. */
        var newHandlers = false
        private var left: Int? = null

        override fun insert(index: Int, resource: FluidResource, amount: Int, transaction: TransactionContext): Int =
            if (!takes) 0 else super.insert(index, resource, minOf(amount, left ?: amount, perInsert), transaction).also {
                left = left?.minus(it) ?: takesLater.takeIf { _ -> it > 0 }
            }

        override fun extract(index: Int, resource: FluidResource, amount: Int, transaction: TransactionContext): Int =
            if (gives) super.extract(index, resource, amount, transaction) else 0
    }

    /** What a block shows on one side, instead of [at]. */
    val sides = HashMap<Pair<BlockPos, Direction>, Tank>()

    fun at(pos: BlockPos) = tanks.getOrPut(pos.immutable()) { Tank() }

    /** The tank of a block placed at [pos]. */
    fun set(pos: BlockPos, tank: Tank) {
        tanks[pos.immutable()] = tank
    }

    fun place(level: ServerLevel, pos: BlockPos, block: Block = Blocks.SPONGE, capacity: Int = CAPACITY): Tank {
        tanks[pos.immutable()] = Tank(capacity)
        SmokeScenarios.place(level, pos, block.defaultBlockState())
        return at(pos)
    }

    /** Another block of the tank [tank] stands in. */
    fun extend(level: ServerLevel, tank: BlockPos, pos: BlockPos, block: Block = Blocks.SPONGE) {
        tanks[pos.immutable()] = at(tank)
        SmokeScenarios.place(level, pos, block.defaultBlockState())
    }

    fun register(event: RegisterCapabilitiesEvent) =
        event.registerBlock(Capabilities.Fluid.BLOCK, { _, pos, _, _, side ->
            val tank = sides[pos to side] ?: at(pos)
            if (tank.newHandlers) object : DelegatingResourceHandler<FluidResource>(tank) {} else tank
        }, Blocks.SPONGE, MACHINE)

    fun FluidStacksResourceHandler.count(fluid: Fluid): Int =
        (0 until size()).sumOf { if (getResource(it).`is`(fluid)) getAmountAsInt(it) else 0 }

    fun FluidStacksResourceHandler.put(index: Int, fluid: Fluid, amount: Int) =
        set(index, if (amount == 0) FluidResource.EMPTY else FluidResource.of(fluid), amount)

    fun FluidStacksResourceHandler.empty() = repeat(size()) { put(it, Fluids.EMPTY, 0) }
}

/** Fluid rules of the Advanced Transfer Card in a running network. */
internal object FluidChecks {
    private val WATER: Fluid = Fluids.WATER
    private val LAVA: Fluid = Fluids.LAVA

    val ALL = TransferType.entries.toSet()

    fun rule(rule: String, amount: Int = 1) = TransferSettings.Entry(rule, amount)

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        rules(level)
        val net = LiveNetwork(server, level, origin)
        net.build(cpu = false)
        with(TestTanks) {
            splitTank(net)
            moves(net)
            hugeTanks(net)
            endlessTanks(net)
        }
        net.clear()
    }

    private fun rules(level: ServerLevel) {
        check("a bucket and its fluid belong together", FluidRules.fluidIn(ItemStack(Items.LAVA_BUCKET)) == "minecraft:lava" && FluidRules.bucketOf("minecraft:lava")?.item === Items.LAVA_BUCKET)
        check("a bucket with a fish or nothing in it has no fluid", FluidRules.fluidIn(ItemStack(Items.COD_BUCKET)) == null && FluidRules.fluidIn(ItemStack(Items.BUCKET)) == null)
        check("a rule names its fluid", FluidRules.fluidOf(FluidRules.rule(WATER)) == "minecraft:water" && FluidRules.fluidOf("minecraft:water") == null &&
            FluidRules.fluidOf("\$fluid:#minecraft:water") == null && FluidRules.fluidOf("\$fluid:minecraft:nothing") == null)
        fun matches(rule: String) = rule(rule).fluidMatcher(level.registryAccess()).let { listOf(it("minecraft:water"), it("minecraft:lava")) }
        check("fluid rules match ids, tags and patterns", matches("\$fluid:minecraft:water") == listOf(true, false) && matches("\$fluid:#minecraft:lava") == listOf(false, true) &&
            matches("\$fluid:/.*:la.*/") == listOf(false, true) && matches("\$fluid:*") == listOf(true, true))
        check("an unfinished one or one for items matches no fluid", matches("\$fluid:") + matches("*") + matches("minecraft:water") == List(6) { false })
        check("a fluid rule matches no item", !rule("\$fluid:*").matcher(level.registryAccess())(ItemStack(Items.WATER_BUCKET)))
        val settings = TransferSettings(TransferMode.STOCK, entries = listOf(rule("\$fluid:minecraft:water", 64_000), rule("\$fluid:*", Int.MAX_VALUE), rule("#minecraft:logs", -5)), types = setOf(TransferType.FLUID)).sane()
        check("amounts can be large, but not below one", settings.entries.map { it.amount } == listOf(64_000, Int.MAX_VALUE, 1)) { settings }
        val ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess())
        TransferSettings.STREAM_CODEC.encode(buf, settings)
        check("a new card and one saved before moves items only", TransferSettings().types == setOf(TransferType.ITEM) &&
            TransferSettings.CODEC.parse(ops, net.minecraft.nbt.CompoundTag()).getOrThrow().types == setOf(TransferType.ITEM))
        val off = TransferSettings(types = emptySet())
        check("all types can be off", TransferSettings.CODEC.parse(ops, TransferSettings.CODEC.encodeStart(ops, off).getOrThrow()).getOrThrow() == off)
        check("a fluid survives saving and sending", TransferSettings.STREAM_CODEC.decode(buf) == settings &&
            TransferSettings.CODEC.parse(ops, TransferSettings.CODEC.encodeStart(ops, settings).getOrThrow()).getOrThrow() == settings)
    }

    fun storageCard(vararg rules: String, deny: Boolean = false) = ItemStack(ModItems.STORAGE_CARD).also {
        StorageCard.setFilterRules(it, rules.toList())
        if (deny) StorageCard.setFilterMode(it, StorageCard.Companion.FilterMode.DENY)
    }

    /** What the rules of a Storage Card keep out, whichever way a fluid comes. [stored] and
     *  [other] are the network's tanks, [firstNode] holds the cards of both. */
    private fun TestTanks.cardRules(
        net: LiveNetwork, stored: FluidStacksResourceHandler, other: FluidStacksResourceHandler, tank: FluidStacksResourceHandler,
        firstNode: NodeBlockEntity, set: (TransferMode, Array<out TransferSettings.Entry>, Boolean, Set<TransferType>) -> Unit,
    ) {
        fun state() = "water ${stored.count(WATER)}, ${other.count(WATER)} and ${tank.count(WATER)} left, lava ${stored.count(LAVA)}, ${other.count(LAVA)} and ${tank.count(LAVA)} left"
        fun start(first: ItemStack, second: ItemStack) {
            net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
            firstNode.setStack(Direction.UP, 0, first)
            firstNode.setStack(Direction.DOWN, 0, second)
            listOf(stored, other, tank).forEach { it.empty() }
            net.run(25)
            tank.put(0, WATER, 5000)
            tank.put(1, LAVA, 5000)
        }
        fun extract(roundRobin: Boolean) = set(TransferMode.EXTRACT, arrayOf(rule("\$fluid:*")), roundRobin, ALL)
        for (roundRobin in listOf(false, true)) {
            val how = if (roundRobin) "round-robin" else "extract"
            start(storageCard("\$fluid:minecraft:lava"), storageCard("\$fluid:minecraft:lava", deny = true))
            extract(roundRobin)
            net.run(40)
            check("$how puts each fluid where the Storage Cards' rules want it", stored.count(LAVA) == 5000 && other.count(WATER) == 5000 && stored.count(WATER) == 0 && other.count(LAVA) == 0, ::state)
            start(storageCard("minecraft:cobblestone"), storageCard("\$fluid:minecraft:lava"))
            extract(roundRobin)
            net.run(40)
            check("$how leaves a fluid no Storage Card wants", tank.count(WATER) == 5000 && other.count(LAVA) == 5000 && stored.count(LAVA) == 0, ::state)
        }

        start(storageCard("\$fluid:minecraft:lava"), storageCard("minecraft:cobblestone"))
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.TRANSFER_CARD).also { TransferCard.setFilterRules(it, listOf("\$fluid:*")) })
        net.run(60)
        check("a plain Transfer Card follows the rules too", stored.count(LAVA) == 5000 && tank.count(WATER) == 5000 && other.count(LAVA) == 0, ::state)

        start(storageCard("\$fluid:minecraft:lava"), storageCard("minecraft:cobblestone"))
        val network = NetworkDiscovery.discoverNetwork(net.level, net.nodePos)
        fun insert(fluid: String, giveBack: Boolean = false) = NetworkStorageHelper.insertFluidAcrossNetwork(net.level, network, fluid, 1000, giveBack = giveBack)
        check("scripts and terminals follow the rules", insert("minecraft:water") == 0L && insert("minecraft:lava") == 1000L &&
            !NetworkStorageHelper.tryInsertFluidAcrossNetwork(net.level, network, "minecraft:water", 1000) && stored.count(LAVA) == 1000, ::state)
        check("what was just taken out can always go back", insert("minecraft:water", giveBack = true) == 1000L && stored.count(WATER) + other.count(WATER) == 1000, ::state)
        start(ItemStack(ModItems.STORAGE_CARD), ItemStack(ModItems.STORAGE_CARD))
        tank.empty()
    }

    /** One block with a Storage Card on two of its faces. Every face may have its own handler. */
    private fun TestTanks.twoFaces(net: LiveNetwork, firstNode: NodeBlockEntity) {
        val level = net.level
        val block = net.origin.east().below()
        val corner = net.origin.east().south()
        val nodes = listOf(corner, corner.below())
        for (pos in nodes) SmokeScenarios.place(level, pos, ModBlocks.NODE.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        firstNode.setStack(Direction.UP, 0, ItemStack.EMPTY)
        firstNode.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        val other = level.getBlockEntity(corner.below()) as NodeBlockEntity
        other.setStack(Direction.NORTH, 0, ItemStack(ModItems.STORAGE_CARD).also { CardChannel.set(it, DyeColor.RED) })
        val cache = NetworkInventoryCache.getOrCreate(level, net.nodePos)
        fun count(fluid: String) = cache.fluidAmount("minecraft:$fluid")
        fun state() = "water ${count("water")}, white ${cache.channelFluidCounts(DyeColor.WHITE)}, red ${cache.channelFluidCounts(DyeColor.RED)}, lava ${count("lava")}"
        fun read() {
            net.run(25)
            net.recount()
        }

        SmokeScenarios.place(level, block, Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 3))
        read()
        check("a cauldron with Storage Cards on two faces counts once, and on every channel", count("water") == 1000L &&
            cache.channelFluidCounts(DyeColor.WHITE)["minecraft:water"] == 1000L && cache.channelFluidCounts(DyeColor.RED)["minecraft:water"] == 1000L, ::state)

        place(level, block)
        val top = TestTanks.Tank()
        val south = TestTanks.Tank()
        sides[block to Direction.UP] = top
        sides[block to Direction.SOUTH] = south
        top.put(0, WATER, 6000)
        south.put(0, LAVA, 3000)
        read()
        check("each fluid counts of a machine that shows another one on every face", count("water") == 6000L && count("lava") == 3000L, ::state)
        val storage = NetworkDiscovery.discoverNetwork(level, net.nodePos).storageCards.first {
            it.capability.adjacentPos == block && (it.capability as StorageSideCapability).defaultFace == Direction.UP
        }
        top.put(0, WATER, 5000)
        cache.onFluidMoved(storage, "minecraft:water", -1000)
        check("what moves through one face goes once", count("water") == 5000L && count("lava") == 3000L, ::state)
        // Through a face without a Storage Card, whose tank nobody shows.
        val hidden = (storage.capability as StorageSideCapability).copy(defaultFace = Direction.WEST)
        cache.onFluidMoved(storage.copy(capability = hidden), "minecraft:water", -1000)
        net.run(2)
        check("a move the other faces don't show is put right at once", count("water") == 5000L, ::state)
        fun shared() = PlatformServices.storage.getFluidStorage(level, block, Direction.UP)?.let { PlatformServices.storage.sharedInventory(it) }
        val whole = shared()
        sides[block to Direction.UP] = TestTanks.Tank(compartments = 0)
        check("a handler without tanks says nothing about which blocks share one", whole != null && shared() == null)

        sides.remove(block to Direction.UP)
        sides.remove(block to Direction.SOUTH)
        place(level, block, MACHINE, capacity = 1000).newHandlers = true
        net.run(25)
        val room = NetworkStorageHelper.roomFor(level, NetworkDiscovery.discoverNetwork(level, net.nodePos), FluidRules.resource(WATER), 10_000)
        check("room behind two faces counts once, also when each gets a handler of its own", room == 2000L) { room }
        level.removeBlock(block, false)
        firstNode.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        firstNode.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))
        for (pos in nodes.reversed()) level.removeBlock(pos, false)
        read()
        check("a block that is gone counts no more", count("lava") == 0L, ::state)
    }

    /** Two that each say they hold as much as a number can. */
    private fun TestTanks.endlessTanks(net: LiveNetwork) {
        val level = net.level
        val second = net.origin.east().below()
        for (pos in listOf(net.storagePos, second)) {
            level.removeBlock(pos, false)
            place(level, pos)
            set(pos, object : TestTanks.Tank(compartments = 1) {
                override fun getResource(index: Int) = FluidResource.of(WATER)
                override fun getAmountAsLong(index: Int) = Long.MAX_VALUE
            })
        }
        (level.getBlockEntity(net.origin.east()) as NodeBlockEntity).setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        net.run(25)
        val network = NetworkDiscovery.discoverNetwork(level, net.origin)
        val counts = listOf(
            NetworkStorageHelper.countFluid(level, network, "minecraft:water"),
            NetworkStorageHelper.findAllFluidInfoAcrossNetwork(level, network, "minecraft:water").single().first.amount,
        )
        check("two endless tanks don't add up to none", counts.all { it == Long.MAX_VALUE }) { counts }
        for (pos in listOf(net.storagePos, second)) level.removeBlock(pos, false)
        net.run(2)
    }

    /** Tanks as large as they can be, which hold more than fits in 32 bits together. */
    private fun TestTanks.hugeTanks(net: LiveNetwork) {
        val level = net.level
        val second = net.origin.east().below()
        val stored = place(level, net.storagePos, capacity = Int.MAX_VALUE)
        val other = place(level, second, capacity = Int.MAX_VALUE)
        val tank = place(level, net.targetPos, capacity = Int.MAX_VALUE)
        val firstNode = level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        firstNode.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        net.run(25)
        fun FluidStacksResourceHandler.total() = (0 until size()).sumOf { getAmountAsLong(it) }
        fun advanced(mode: TransferMode, roundRobin: Boolean = false) =
            TransferChecks.card(TransferSettings(mode, interval = 1, roundRobin = roundRobin, entries = listOf(rule("\$fluid:minecraft:water")), types = ALL))
        fun plain(mode: TransferCard.Companion.Mode, roundRobin: Boolean = false) = ItemStack(ModItems.TRANSFER_CARD).also {
            TransferCard.setMode(it, mode)
            TransferCard.setRoundRobin(it, roundRobin)
            TransferCard.setFilterRules(it, listOf("\$fluid:minecraft:water"))
            TransferCard.setTickInterval(it, 1)
        }
        val full = 2L * Int.MAX_VALUE
        for (limit in listOf(Int.MAX_VALUE, 8_192_000)) ConfigChecks.with("transferCard.fluidPerRun" to limit, "advancedTransferCard.fluidPerRun" to limit) { for ((name, card, out) in listOf(
            Triple("insert", advanced(TransferMode.INSERT), true),
            Triple("extract", advanced(TransferMode.EXTRACT), false),
            Triple("round-robin", advanced(TransferMode.EXTRACT, roundRobin = true), false),
            Triple("a plain card's export", plain(TransferCard.Companion.Mode.EXPORT), true),
            Triple("a plain card's import", plain(TransferCard.Companion.Mode.IMPORT), false),
            Triple("a plain card's round-robin", plain(TransferCard.Companion.Mode.IMPORT, roundRobin = true), false),
        )) {
            net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
            listOf(stored, other, tank).forEach { it.empty() }
            val from = if (out) stored else tank
            repeat(2) { from.put(it, WATER, Int.MAX_VALUE) }
            // Already partly full, so what is offered comes on top.
            if (!out) stored.put(0, WATER, 2_000_000_000)
            val before = stored.total() + other.total() + tank.total()
            net.node.setStack(Direction.UP, 0, card)
            net.runUntil(40) { from.total() < full }
            check("$name takes $limit mB a run from a huge tank and loses none", full - from.total() == limit.toLong() && stored.total() + other.total() + tank.total() == before) {
                "${full - from.total()} taken, ${stored.total() + other.total() + tank.total() - before} off"
            }
        } }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        firstNode.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        level.removeBlock(second, false)
    }

    /** A tank of two blocks, one in storage and one in front of a Transfer Card, falls apart. */
    private fun TestTanks.splitTank(net: LiveNetwork) {
        val level = net.level
        val stored = place(level, net.storagePos)
        place(level, net.targetPos)
        val cache = NetworkInventoryCache.getOrCreate(level, net.nodePos)
        val plain = ItemStack(ModItems.TRANSFER_CARD).also {
            TransferCard.setMode(it, TransferCard.Companion.Mode.IMPORT)
            TransferCard.setFilterRules(it, listOf("\$fluid:minecraft:water"))
            TransferCard.setTickInterval(it, 1)
        }
        val advanced = TransferChecks.card(TransferSettings(TransferMode.EXTRACT, interval = 1, entries = listOf(rule("\$fluid:minecraft:water")), types = ALL))
        for ((name, card) in listOf("a Transfer Card" to plain, "an Advanced Transfer Card" to advanced)) {
            stored.empty()
            set(net.targetPos, stored)
            net.node.setStack(Direction.UP, 0, card)
            net.run(35)
            val apart = TestTanks.Tank()
            set(net.targetPos, apart)
            net.recount()
            apart.put(0, WATER, 500)
            net.runUntil(60) { stored.count(WATER) > 0 }
            check("what $name takes out of a tank that was split counts", stored.count(WATER) == 500 && cache.fluidAmount("minecraft:water") == 500L) { "${stored.count(WATER)} stored, ${cache.fluidAmount("minecraft:water")} counted" }
            net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
            net.run(3)
        }
        for (pos in listOf(net.storagePos, net.targetPos)) level.removeBlock(pos, false)
    }

    private fun TestTanks.moves(net: LiveNetwork) {
        val level = net.level
        val stored = place(level, net.storagePos)
        val tank = place(level, net.targetPos)
        fun set(mode: TransferMode, vararg entries: TransferSettings.Entry, roundRobin: Boolean = false, types: Set<TransferType> = ALL) =
            net.node.setStack(Direction.UP, 0, TransferChecks.card(TransferSettings(mode, interval = 1, roundRobin = roundRobin, entries = entries.toList(), types = types)))
        fun state() = "water ${stored.count(WATER)} stored, ${tank.count(WATER)} in the block, lava ${stored.count(LAVA)} and ${tank.count(LAVA)}"
        net.run(25)

        stored.put(0, WATER, 20_000)
        stored.put(1, LAVA, 20_000)
        set(TransferMode.STOCK, rule("\$fluid:minecraft:water", 2500))
        net.run(40)
        check("stock fills up to the set amount", tank.count(WATER) == 2500 && stored.count(WATER) == 17_500 && tank.count(LAVA) == 0, ::state)
        set(TransferMode.INSERT, rule("\$fluid:minecraft:lava"))
        net.runUntil(40) { tank.count(LAVA) > 0 }
        check("insert brings all of the listed fluid and no other in one run", tank.count(LAVA) == 20_000 && tank.count(WATER) == 2500, ::state)
        set(TransferMode.EXTRACT, rule("\$fluid:minecraft:water"))
        check("extract takes the listed fluid", net.runUntil(40) { stored.count(WATER) == 20_000 }, ::state)
        net.run(20)
        check("extract leaves the others", tank.count(LAVA) == 20_000, ::state)
        set(TransferMode.EXTRACT, TransferSettings.Entry(ItemStackTemplate(Items.LAVA_BUCKET), 1))
        net.run(30)
        check("a bucket rule leaves the fluid alone", tank.count(LAVA) == 20_000, ::state)
        set(TransferMode.EXTRACT, types = setOf(TransferType.ITEM))
        net.run(30)
        check("extract without rules leaves fluids that are off", tank.count(LAVA) == 20_000, ::state)
        set(TransferMode.EXTRACT, rule("\$fluid:*"), types = setOf(TransferType.ITEM))
        net.run(30)
        check("a fluid rule does nothing while fluids are off", tank.count(LAVA) == 20_000, ::state)
        set(TransferMode.EXTRACT)
        check("extract without rules takes fluids that are on", net.runUntil(40) { stored.count(LAVA) == 20_000 } && tank.count(LAVA) == 0, ::state)
        stored.put(1, WATER, 1000)
        tank.put(0, WATER, 3000)
        tank.put(1, LAVA, 5000)
        stored.put(0, WATER, 1000)
        set(TransferMode.EXTRACT, rule("\$fluid:*"))
        check("a fluid with no room doesn't hold up another", net.runUntil(40) { stored.count(WATER) == 5000 } && tank.count(LAVA) == 5000, ::state)

        // A block that uses little of what it holds is filled less often.
        stored.empty()
        tank.empty()
        stored.put(0, WATER, 20_000)
        tank.put(0, WATER, 8000)
        net.node.setStack(Direction.UP, 0, TransferChecks.card(TransferSettings(TransferMode.STOCK, interval = 5, entries = listOf(rule("\$fluid:minecraft:water", 8000)), types = ALL)))
        var refills = 0
        repeat(400) { tick ->
            if (tick % 5 == 0) tank.put(0, WATER, tank.count(WATER) - 100)
            val before = tank.count(WATER)
            net.run(1)
            if (tank.count(WATER) > before) refills++
        }
        check("a slow machine's tank is filled less often", refills in 18..24 && tank.count(WATER) >= 7500) { "$refills refills, ${state()}" }
        stored.empty()
        tank.empty()

        // Storage that is full takes nothing, and nothing is lost.
        stored.put(0, WATER, CAPACITY)
        stored.put(1, WATER, CAPACITY - 300)
        tank.empty()
        tank.put(0, WATER, 1000)
        set(TransferMode.EXTRACT, rule("\$fluid:minecraft:water"))
        net.run(40)
        check("extract stops when storage is full", stored.count(WATER) == 2 * CAPACITY && tank.count(WATER) == 700, ::state)
        stored.empty()
        tank.empty()

        // Spread over two tanks.
        val second = net.origin.east().below()
        val other = place(level, second)
        val firstNode = level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        firstNode.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.run(25)
        fun spread() = "${stored.count(WATER)} and ${other.count(WATER)}, ${tank.count(WATER)} left"
        val plain = ItemStack(ModItems.TRANSFER_CARD).also {
            TransferCard.setRoundRobin(it, true)
            TransferCard.setTickInterval(it, 1)
        }
        for ((name, card) in listOf(
            "round-robin" to TransferChecks.card(TransferSettings(TransferMode.EXTRACT, interval = 1, roundRobin = true, entries = listOf(rule("\$fluid:minecraft:water")), types = ALL)),
            "a plain Transfer Card's round-robin" to plain,
        )) {
            val whole = TransferChecks.withMoveTime {
                net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
                listOf(stored, other, tank).forEach { it.empty() }
                tank.put(0, WATER, 40_000)
                net.node.setStack(Direction.UP, 0, card)
                net.runUntil(40) { tank.count(WATER) < 40_000 }
                stored.count(WATER) == 20_000 && other.count(WATER) == 20_000
            }
            check("$name spreads a whole tank over the Storage Cards in one run", whole, ::spread)
        }
        cardRules(net, stored, other, tank, firstNode) { mode, entries, roundRobin, types -> set(mode, *entries, roundRobin = roundRobin, types = types) }
        firstNode.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        level.removeBlock(second, false)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)

        // An open terminal's count.
        stored.empty()
        stored.put(0, WATER, 6000)
        net.run(25)
        val cache = NetworkInventoryCache.getOrCreate(level, net.nodePos)
        fun counted() = cache.getAllFluidEntries().firstOrNull { it.info.fluidId == "minecraft:water" }?.info?.amount ?: 0L
        check("a terminal counts the fluid", net.runUntil(100) { counted() == 6000L }) { counted() }
        set(TransferMode.STOCK, rule("\$fluid:minecraft:water", 2000))
        net.runUntil(10) { tank.count(WATER) == 2000 }
        check("and sees at once what the card took", counted() == 4000L) { counted() }
        fun lavaName() = cache.getAllFluidEntries().firstOrNull { it.info.fluidId == "minecraft:lava" }?.info?.name
        tank.empty()
        tank.put(0, LAVA, 1000)
        set(TransferMode.EXTRACT, rule("\$fluid:minecraft:lava"))
        check("a fluid new to the network has its name right away", net.runUntil(20) { lavaName() != null } && lavaName() == "Lava") { lavaName() }
        net.run(60)
        check("and keeps it", lavaName() == "Lava") { lavaName() }

        // One tank of two blocks, a Storage Card on each. The second holds items of its own.
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        stored.empty()
        stored.put(0, WATER, 6000)
        extend(level, net.storagePos, second, MACHINE)
        (level.getBlockEntity(second) as Container).setItem(0, ItemStack(Items.COAL, 7))
        firstNode.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD).also { CardChannel.set(it, DyeColor.RED) })
        net.run(25)
        net.recount()
        fun ofColor(color: DyeColor) = cache.channelFluidCounts(color)["minecraft:water"]
        fun shared() = "${counted()}, white ${ofColor(DyeColor.WHITE)}, red ${ofColor(DyeColor.RED)}, coal ${cache.count("minecraft:coal")}"
        check("a tank of several blocks counts once, and on every channel", counted() == 6000L && ofColor(DyeColor.WHITE) == 6000L && ofColor(DyeColor.RED) == 6000L, ::shared)
        check("and the items in one of its blocks count too", cache.count("minecraft:coal") == 7L, ::shared)
        tank.empty()
        set(TransferMode.STOCK, rule("\$fluid:minecraft:water", 2000))
        net.runUntil(10) { tank.count(WATER) == 2000 }
        check("what a card takes from it goes once", tank.count(WATER) == 2000 && counted() == 4000L && ofColor(DyeColor.RED) == 4000L, ::shared)
        firstNode.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.run(25)
        net.recount()
        check("it still counts through the other card", counted() == 4000L && ofColor(DyeColor.WHITE) == null && ofColor(DyeColor.RED) == 4000L, ::shared)
        firstNode.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))
        firstNode.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        (level.getBlockEntity(second) as Container).clearContent()
        level.removeBlock(second, false)
        twoFaces(net, firstNode)

        // A block with items and one with fluids, on one card's list.
        SmokeScenarios.place(level, net.storagePos, Blocks.BARREL.defaultBlockState())
        SmokeScenarios.place(level, second, Blocks.SPONGE.defaultBlockState())
        firstNode.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        SmokeScenarios.place(level, net.targetPos, Blocks.BARREL.defaultBlockState())
        (level.getBlockEntity(net.storagePos) as Container).setItem(0, ItemStack(Items.COAL, 9))
        TestTanks.at(second).put(0, WATER, 5000)
        net.run(25)
        set(TransferMode.INSERT, rule("\$fluid:minecraft:water"), TransferSettings.Entry(ItemStackTemplate(Items.COAL), 1))
        check("a fluid rule doesn't stop the items of a block without a tank", net.runUntil(40) { net.target.count(Items.COAL) == 9 })
        set(TransferMode.EXTRACT, types = setOf(TransferType.FLUID))
        net.run(30)
        check("items stay while they are off", net.target.count(Items.COAL) == 9)
        set(TransferMode.EXTRACT, types = setOf(TransferType.ITEM))
        check("and move when they are on", net.runUntil(40) { net.target.isEmpty })
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)

        // A cauldron only takes whole buckets.
        SmokeScenarios.place(level, net.targetPos, Blocks.CAULDRON.defaultBlockState())
        set(TransferMode.INSERT, rule("\$fluid:minecraft:water"))
        net.run(30)
        check("insert fills a cauldron with one bucket", level.getBlockState(net.targetPos).`is`(Blocks.WATER_CAULDRON) && TestTanks.at(second).count(WATER) == 4000) { TestTanks.at(second).count(WATER) }
        set(TransferMode.EXTRACT, rule("\$fluid:minecraft:water"))
        net.run(30)
        check("and extract empties it again", level.getBlockState(net.targetPos).`is`(Blocks.CAULDRON) && TestTanks.at(second).count(WATER) == 5000) { TestTanks.at(second).count(WATER) }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        firstNode.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        level.removeBlock(second, false)
    }
}
