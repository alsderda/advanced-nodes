package alsderda.advancednodes.smoke

import alsderda.advancednodes.network.ListInStarPayload
import alsderda.advancednodes.network.SetStarPayload
import alsderda.advancednodes.network.StarListPayload
import alsderda.advancednodes.network.StarSuggestionsPayload
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.star.MicroStar
import alsderda.advancednodes.star.MicroStarBlock
import alsderda.advancednodes.star.MicroStarBlockEntity
import alsderda.advancednodes.star.MicroStarMenu
import alsderda.advancednodes.star.MicroStars
import alsderda.advancednodes.star.StarEntry
import alsderda.advancednodes.star.StarLimit
import alsderda.advancednodes.star.StarOpenData
import alsderda.advancednodes.star.StarPos
import alsderda.advancednodes.star.StarRules
import alsderda.advancednodes.star.StarSettings
import alsderda.advancednodes.star.StarSide
import alsderda.advancednodes.star.StarSuggestion
import alsderda.advancednodes.star.StarView
import damien.nodeworks.block.BreakerBlock
import damien.nodeworks.block.PipeBlock
import damien.nodeworks.block.entity.BreakerBlockEntity
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.ExportChestBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.block.entity.TerminalBlockEntity
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.card.StorageCard
import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.Connectable
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.resource.FluidResourceType
import damien.nodeworks.resource.Resource
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.BufferKey
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkStorageHelper
import damien.nodeworks.script.RecipeIngredient
import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import net.minecraft.nbt.NbtOps
import net.minecraft.nbt.StringTag
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.ProblemReporter
import net.minecraft.world.Container
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LayeredCauldronBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.level.storage.LevelResource
import net.minecraft.world.level.storage.TagValueInput
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent
import net.neoforged.neoforge.event.level.block.BreakBlockEvent
import net.neoforged.neoforge.transfer.energy.SimpleEnergyHandler
import net.neoforged.neoforge.transfer.fluid.FluidResource
import net.neoforged.neoforge.transfer.item.ItemResource
import net.neoforged.neoforge.transfer.transaction.Transaction
import net.neoforged.neoforge.transfer.transaction.TransactionContext
import java.nio.file.Files
import java.util.function.Consumer

/** The Micro Star Storage on a running network, joined by a Vacuum Pipe, and one left for the reload run. */
internal object StarChecks {
    private const val MAX_32 = Int.MAX_VALUE.toLong()
    private val GRASS = Items.GRASS_BLOCK
    private val STONE = Items.STONE

    private const val SIZE = MicroStars.SIZE

    /** The pipe is next to the controller, the storage behind it. */
    private fun corner(origin: BlockPos) = origin.offset(0, 0, -1 - MicroStars.SIZE)

    private fun star(level: ServerLevel, pos: BlockPos): MicroStar? = MicroStars.of(level).at(pos)

    private fun placeCube(level: ServerLevel, corner: BlockPos) = MicroStars.cube(corner)
        .forEach { SmokeScenarios.place(level, it, AnBlocks.MICRO_STAR_STORAGE.defaultBlockState()) }

    /** Where a pipe or cable south of the cube is connected, at its lowest corner. */
    private fun front(corner: BlockPos) = corner.south(SIZE - 1)

    private fun isBuilt(level: ServerLevel, pos: BlockPos) =
        level.getBlockState(pos).let { state -> state.block is MicroStarBlock && MicroStarBlock.SIDES.values.any { state.getValue(it) == StarSide.JOINED } }

    private fun energyAt(level: ServerLevel, pos: BlockPos, side: Direction) = level.getCapability(Capabilities.Energy.BLOCK, pos, side)

    private fun fill(level: ServerLevel, pos: BlockPos, amount: Long, side: Direction = Direction.DOWN) {
        val energy = energyAt(level, pos, side)!!
        var left = amount
        while (left > 0) Transaction.openRoot().use {
            val taken = energy.insert(left.coerceAtMost(MAX_32).toInt(), it)
            it.commit()
            if (taken == 0) return
            left -= taken
        }
    }

    private fun put(star: MicroStar, item: ItemResource, amount: Int, commit: Boolean = true): Int =
        Transaction.openRoot().use { transaction -> star.items.insert(item, amount, transaction).also { if (commit) transaction.commit() } }

    private fun command(level: ServerLevel, text: String) =
        level.server.commands.performPrefixedCommand(level.server.createCommandSourceStack().withSuppressedOutput(), text)

    /** The card of the network's barrel. */
    private fun store(net: LiveNetwork, priority: Int = 0) = (net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity).setStack(Direction.UP, 0,
        ItemStack(ModItems.STORAGE_CARD).also { card ->
            card.set(DataComponents.CUSTOM_NAME, Component.literal("store"))
            StorageCard.setPriority(card, priority)
        })

    private fun counts(star: MicroStar) = star.contents.slots.filter { it.count > 0L }.map { it.count }

    private fun slotOf(star: MicroStar, item: ItemResource) = star.items.slots.indexOfFirst { it.resource == item }

    /** Takes all of [item] out. Its slot stays. */
    private fun empty(star: MicroStar, item: ItemResource) = Transaction.openRoot().use { t ->
        val slot = slotOf(star, item)
        if (slot >= 0) while (star.items.countOf(item) > 0L) star.items.extract(slot, item, Int.MAX_VALUE, t)
        t.commit()
    }

    private fun remove(star: MicroStar, item: ItemResource): Boolean {
        empty(star, item)
        return star.items.free(slotOf(star, item), item)
    }

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        check("the recipe micro_star_storage loads", server.recipeManager.byKey(
            ResourceKey.create(Registries.RECIPE, Identifier.fromNamespaceAndPath("advanced_nodes", "micro_star_storage"))).isPresent)
        val net = LiveNetwork(server, level, origin)
        net.build()
        SmokeScenarios.place(level, origin.north(), ModBlocks.PIPE.defaultBlockState())
        val corner = corner(origin)
        val player = FakePlayerFactory.getMinecraft(level)

        building(net, corner)
        sockets(net, corner)
        slots(net, corner)
        energy(net, corner)
        network(net, corner)
        limits(net, corner)
        settings(net, corner)
        bringing(net, corner)
        neighbors(net, corner)
        pulling(net, corner)
        breaking(net, corner)
        replacing(net, corner)
        moving(net, corner)
        carrying(net, corner)
        saving(level, star(level, corner)!!)

        val cached = NetworkDiscovery.discoverNetwork(level, origin).storageCards
            .map { it.capability.adjacentPos }.filterIsInstance<StarPos>().first { it == corner }

        // Everything goes with the last block.
        val star = star(level, corner)!!
        player.setShiftKeyDown(true)
        val cube = MicroStars.cube(corner)
        cube.drop(1).forEach { level.destroyBlock(it, false) }
        check("one block still holds everything", star(level, corner) === star && star.items.used > 0) { counts(star) }
        // The others went without a player, so they could still be elsewhere. Whole again, and then mined.
        cube.drop(1).forEach { SmokeScenarios.place(level, it, AnBlocks.MICRO_STAR_STORAGE.defaultBlockState()) }
        net.run(3)
        cube.forEach { player.gameMode.destroyBlock(it) }
        check("a mined one is not kept", star !in MicroStars.of(level).all)
        placeCube(level, corner)
        net.run(3)
        check("with the last block all of it is gone", star(level, corner).let { it != null && it !== star && it.stars == 0 && it.items.used == 0 && it.energy.stored == 0L })
        check("a cached card uses the replacement storage at the same corner", cached.star === star(level, corner))

        fluids(net, corner)

        player.setShiftKeyDown(false)
        val behind = corner.north()
        SmokeScenarios.place(level, behind, ModBlocks.PIPE.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, origin)
        net.run(3)
        fun idOf(pos: BlockPos) = (level.getBlockEntity(pos) as Connectable).networkId
        check("the network goes on behind it", idOf(behind) != null && idOf(behind) == idOf(origin)) { "${idOf(behind)} and ${idOf(origin)}" }
        command(level, "fill ${corner.x} ${corner.y} ${corner.z} ${cube.last().x} ${cube.last().y} ${cube.last().z} minecraft:air")
        net.run(3)
        check("nothing is left of it", cube.all { star(level, it) == null })
        check("and what was behind it is off the network", idOf(behind) != idOf(origin)) { idOf(behind) }

        level.removeBlock(origin.north(), false)
        placeCube(level, corner)
        net.run(3)
        check("without a controller it makes a network of its own", idOf(behind) != null && idOf(behind) == idOf(corner) && idOf(behind) != idOf(origin)) { idOf(behind) }
        level.destroyBlock(cube.last(), false)
        net.run(3)
        check("which ends when it is taken apart", idOf(behind) == null && idOf(corner) == null && !level.getBlockState(behind).getValue(PipeBlock.PIPE_SOUTH)) { idOf(behind) }
        cube.forEach { level.removeBlock(it, false) }
        level.removeBlock(behind, false)
        net.clear()
    }

    private fun building(net: LiveNetwork, corner: BlockPos) {
        val level = net.level
        val cube = MicroStars.cube(corner)
        cube.dropLast(1).forEach { SmokeScenarios.place(level, it, AnBlocks.MICRO_STAR_STORAGE.defaultBlockState()) }
        net.run(3)
        val pipe = net.origin.north()
        fun pipeJoins() = PipeBlock.computePipeFlag(level, pipe, Direction.NORTH) && level.getBlockState(pipe).getValue(PipeBlock.PIPE_NORTH)
        fun idOf(pos: BlockPos) = (level.getBlockEntity(pos) as Connectable).networkId
        fun ticks(state: BlockState) = state.getTicker(level, AnBlockEntities.MICRO_STAR_STORAGE) != null
        check("incomplete storage has no tickers", cube.dropLast(1).none { ticks(level.getBlockState(it)) })
        check("63 blocks are no storage", cube.none { star(level, it) != null || isBuilt(level, it) })
        check("and nothing connects to them", cube.dropLast(1).none { idOf(it) != null || energyAt(level, it, Direction.UP) != null } && !pipeJoins() && socketsOf(level, cube).isEmpty()) { socketsOf(level, cube) }
        SmokeScenarios.place(level, cube.last(), AnBlocks.MICRO_STAR_STORAGE.defaultBlockState())
        net.run(3)
        val star = star(level, corner)
        check("the last one builds it", star != null && star.corner == corner && cube.all { star(level, it) === star }) { star?.corner }
        val shown = cube.associateWith { level.getBlockEntity(it)!!.getUpdateTag(level.registryAccess()).getIntOr("starCount", 0) }
        check("only its lowest block tells clients what the stars in it look like", shown.all { (pos, count) -> count == if (pos == corner) 1 else 0 }) { shown.filterValues { it > 0 } }
        val ticking = cube.filter { ticks(level.getBlockState(it)) }
        check("only the pulling corner ticks", ticking == listOf(corner)) { ticking }
        val across = BlockPos(-2, corner.y, -2)
        val split = MicroStars.cube(across).filter { ticks(MicroStarBlock.stateAt(AnBlocks.MICRO_STAR_STORAGE.defaultBlockState(), it, across) { false }) }
        check("one ticker in each chunk across a boundary", split == listOf(across, across.east(2), across.south(2), across.offset(2, 0, 2))) { split }
        check("each block shows which sides are joined", cube.all { pos ->
            MicroStarBlock.SIDES.all { (side, property) -> (level.getBlockState(pos).getValue(property) == StarSide.JOINED) == (pos.relative(side) in cube) }
        }) { cube.map { level.getBlockState(it) } }
        val edges = cube.filter { pos -> listOf(pos.x - corner.x, pos.y - corner.y, pos.z - corner.z).count { it == 0 || it == SIZE - 1 } >= 2 }
        check("only its edges are on the network", edges.size == 32 && pipeJoins() && cube.all { (idOf(it) == idOf(net.origin)) == (it in edges) && (idOf(it) == null) == (it !in edges) }) {
            cube.filter { idOf(it) != null }
        }
        check("and take FE, from outside", cube.all { pos -> Direction.entries.all { side -> (energyAt(level, pos, side) != null) == (pos in edges && pos.relative(side) !in cube) } })
        check("other mods see no inventory", level.getCapability(Capabilities.Item.BLOCK, corner, Direction.UP) == null)
    }

    /** What a power cable of another mod is here. */
    private val CABLE = Blocks.IRON_CHAIN

    fun register(event: RegisterCapabilitiesEvent) {
        val energy = SimpleEnergyHandler(1000)
        event.registerBlock(Capabilities.Energy.BLOCK, { _, _, _, _, _ -> energy }, CABLE)
    }

    private fun socketsOf(level: ServerLevel, blocks: List<BlockPos>): Set<Pair<BlockPos, Direction>> = blocks.flatMapTo(HashSet()) { pos ->
        MicroStarBlock.SIDES.filter { (_, side) -> level.getBlockState(pos).getOptionalValue(side).orElse(null) == StarSide.SOCKET }.keys.map { pos to it }
    }

    /** Where a pipe or a cable is, the glass has a socket. */
    private fun sockets(net: LiveNetwork, corner: BlockPos) {
        val level = net.level
        val cube = MicroStars.cube(corner)
        val pipe = front(corner) to Direction.SOUTH
        fun sockets() = socketsOf(level, cube)
        check("the pipe has the only socket", sockets() == setOf(pipe)) { sockets() }
        val top = corner.offset(1, SIZE - 1, 0)
        val middle = corner.offset(1, SIZE - 1, 1)
        SmokeScenarios.place(level, top.above(), CABLE.defaultBlockState())
        SmokeScenarios.place(level, corner.west(), Blocks.STONE.defaultBlockState())
        SmokeScenarios.place(level, middle.above(), CABLE.defaultBlockState())
        val aside = corner.offset(-1, 1, 1)
        SmokeScenarios.place(level, aside, ModBlocks.PIPE.defaultBlockState())
        net.run(45)
        check("a cable gets one, a plain block doesn't", sockets() == setOf(pipe, top to Direction.UP)) { sockets() }
        check("in the middle of a side nothing connects", !level.getBlockState(aside).getValue(PipeBlock.PIPE_EAST) && (level.getBlockEntity(aside) as Connectable).networkId == null) { level.getBlockState(aside) }
        for (pos in listOf(top.above(), corner.west(), middle.above(), aside)) level.removeBlock(pos, false)
        net.run(2)
        check("without the cable it is gone", sockets() == setOf(pipe)) { sockets() }
        val wrenched = level.getBlockEntity(aside.east()) as MicroStarBlockEntity
        wrenched.toggleForcedPipeBlock(Direction.WEST)
        check("nor does a wrench change anything there", !wrenched.forcedPipeBlocked(Direction.WEST))
        // As the wrench does it.
        fun toggle() {
            (level.getBlockEntity(pipe.first) as MicroStarBlockEntity).toggleForcedPipeBlock(Direction.SOUTH)
            val apart = listOf(pipe.first, pipe.first.south())
            apart.forEach { NodeConnectionHelper.propagateNetworkId(level, it, apart) }
        }
        toggle()
        net.run(2)
        check("cut off with a wrench the pipe has none", sockets().isEmpty()) { sockets() }
        toggle()
        net.run(2)
        check("joined again it does", sockets() == setOf(pipe)) { sockets() }
        // As a cable of another mod that lets go without a word.
        level.setBlock(pipe.first, level.getBlockState(pipe.first).setValue(MicroStarBlock.SIDES.getValue(Direction.WEST), StarSide.SOCKET), Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE)
        val stale = level.getBlockState(pipe.first)
        check("a stale socket can get a random tick", stale.isRandomlyTicking && sockets() != setOf(pipe))
        stale.randomTick(level, pipe.first, level.random)
        check("a socket that is left over goes away", sockets() == setOf(pipe)) { sockets() }
    }

    private fun slots(net: LiveNetwork, corner: BlockPos) {
        val level = net.level
        val star = star(level, corner)!!
        val player = FakePlayerFactory.getMinecraft(level)
        check("it starts with four slots", star.items.size() == 4 && star.items.room == 4)
        val menu = MicroStarMenu(7, player.inventory, StarOpenData(corner, StarView.of(star), star.settings), star)
        val input = menu.getSlot(0)
        check("only Nether Stars go in the slot", input.mayPlace(ItemStack(Items.NETHER_STAR)) && !input.mayPlace(ItemStack(Items.DIAMOND)))
        val many = MicroStar(settings = StarSettings())
        val full = MicroStarMenu(8, player.inventory, StarOpenData(corner, StarView.of(many), many.settings), many).getSlot(0)
        full.set(ItemStack(Items.NETHER_STAR, 2))
        check("each star is used up for one more", many.items.size() == 6 && !full.hasItem()) { "${many.items.size()} slots, ${full.item} left" }
        full.set(ItemStack(Items.NETHER_STAR, 61))
        repeat(3) { full.set(ItemStack(Items.NETHER_STAR, 63)) }
        check("252 stars are all it takes", many.stars == 252 && !full.hasItem()) { "${many.stars} stars, ${full.item} left" }
        full.set(ItemStack(Items.NETHER_STAR, 64))
        check("it stops at 256 slots and leaves the other stars", many.items.size() == 256 && full.item.count == 64) { "${many.items.size()} slots, ${full.item} left" }
    }

    private fun energy(net: LiveNetwork, corner: BlockPos) {
        val level = net.level
        val star = star(level, corner)!!
        val minimum = StarRules.cost(0)
        check("an empty one asks for the least", star.cost == minimum && star.capacity == minimum * 1000 && !star.running) { "${star.cost}, ${star.capacity}" }
        fill(level, corner, StarRules.restartAt(minimum) - 1)
        net.run(3)
        check("it waits for enough FE to last a moment", !star.running && star.energy.stored == StarRules.restartAt(minimum) - 1)
        // From another block of it, on another side.
        fill(level, corner.offset(SIZE - 1, SIZE - 1, SIZE - 1), 1000 * minimum, Direction.EAST)
        check("it takes no more FE than it has room for", star.energy.stored == star.capacity) { star.energy.stored }
        net.run(1)
        val before = star.energy.stored
        net.run(10)
        check("it pays once each tick", star.running && before - star.energy.stored == 10 * minimum) { "${before - star.energy.stored} FE in 10 ticks" }
    }

    private fun insert(net: LiveNetwork, stack: ItemStack): Int =
        NetworkStorageHelper.insertItemStack(net.level, NetworkDiscovery.discoverNetwork(net.level, net.origin), stack)

    private fun counted(net: LiveNetwork, item: Item, channel: ChannelFilter = ChannelFilter.All): Long =
        NetworkStorageHelper.countItems(net.level, NetworkDiscovery.discoverNetwork(net.level, net.origin), { it.`is`(item) }, channel)

    private val named get() = ItemStack(GRASS, 10).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("jeb")) }

    private fun network(net: LiveNetwork, corner: BlockPos) {
        val level = net.level
        val star = star(level, corner)!!
        check("a new one lets nothing in, its list is empty", insert(net, ItemStack(GRASS, 64)) == 64 && star.items.used == 0 && net.storage.count(GRASS) == 64) { counts(star) }
        net.storage.clearContent()
        star.settings = star.settings.copy(priority = 5, autoAccept = true)
        MicroStars.changed(level, star)
        check("the network puts items in through a Vacuum Pipe", insert(net, ItemStack(GRASS, 64)) == 64 && counts(star) == listOf(64L) && net.storage.isEmpty) { counts(star) }
        insert(net, named)
        insert(net, ItemStack(GRASS, 6))
        check("a named item takes a slot of its own", counts(star) == listOf(70L, 10L)) { counts(star) }
        insert(net, ItemStack(Items.DIAMOND_SWORD))
        check("what doesn't stack goes elsewhere", star.items.used == 2 && net.storage.count(Items.DIAMOND_SWORD) == 1) { counts(star) }
        insert(net, ItemStack(STONE, 5))
        insert(net, ItemStack(Items.SAND))
        insert(net, ItemStack(Items.DIRT, 5))
        check("with all slots in use a new item goes elsewhere", counts(star) == listOf(70L, 10L, 5L, 1L) && net.storage.count(Items.DIRT) == 5) { counts(star) }
        val taken = NetworkStorageHelper.extractVariantAcrossNetwork(level, NetworkDiscovery.discoverNetwork(level, net.origin), "minecraft:stone", ItemStack(STONE).componentsPatch, 64)
        val stone = ItemResource.of(STONE)
        val dirt = ItemResource.of(Items.DIRT)
        val slot = slotOf(star, stone)
        check("taking the last one keeps its slot", taken.sumOf { it.count } == 5 && star.items.used == 4 && star.items.slots[slot].resource == stone &&
            star.items.getResource(slot).isEmpty && insert(net, ItemStack(Items.DIRT, 5)) == 5 && dirt !in star.items) { counts(star) }
        net.storage.clearContent()
        check("only what is still inside can't be removed from the list", !star.items.free(0, ItemResource.of(GRASS)) && !star.items.free(slot, dirt) && star.items.free(slot, stone) && star.items.slots[slot].isFree)
        check("then something new gets the slot", insert(net, ItemStack(Items.DIRT, 5)) == 5 && slotOf(star, dirt) == slot && counts(star) == listOf(70L, 10L, 5L, 1L)) { counts(star) }

        // Moves that are called off leave everything as it was.
        val before = counts(star)
        put(star, ItemResource.of(GRASS), 64, commit = false)
        check("a cancelled move changes nothing", counts(star) == before && put(star, stone, 1) == 0) { counts(star) }
        val emptied = Transaction.openRoot().use { root ->
            star.items.extract(slot, dirt, 5, root)
            star.items.getResource(slot).isEmpty && star.items.insert(stone, 7, root) == 0 && star.items.insert(slot, stone, 7, root) == 0 && star.items.insert(dirt, 3, root) == 3
        }
        check("nor does one that emptied a slot", emptied && counts(star) == before && slotOf(star, dirt) == slot) { "$emptied, ${counts(star)}" }
        star.addStars(1)
        put(star, stone, 64, commit = false)
        check("nor one that took a free slot", counts(star) == before && stone !in star.items && put(star, dirt, 2) == 2 && put(star, stone, 1) == 1 && counts(star) == listOf(70L, 10L, 7L, 1L, 1L)) { counts(star) }
        check("what has no slot can only go into a free one", star.items.isValid(slot, dirt) && !star.items.isValid(slot, stone) && star.items.getCapacityAsLong(slot, stone) == 0L)
        remove(star, stone)
        Transaction.openRoot().use { transaction ->
            star.items.extract(slot, dirt, 2, transaction)
            transaction.commit()
        }

        val out = ScriptChecks.script(net, "print(network:get('micro_star'):count('minecraft:grass_block'))")
        check("scripts find it as micro_star", out.any { "80" in it }) { out }
        val some = ScriptChecks.script(net, "print(network:get('micro_star'):slots(1):count('*'))")
        check("and can use only some of its slots", some.any { "70" in it }) { some }

        // Out of FE.
        star.energy.stored = star.cost * 2
        net.run(5)
        check("out of FE nothing can be seen or moved", !star.running && counted(net, GRASS) == 0L && insert(net, ItemStack(GRASS)) == 1 && net.storage.count(GRASS) == 1) {
            "${star.energy.stored} FE, ${counted(net, GRASS)} counted"
        }
        check("nor does the network remember it", net.runUntil(100) { NetworkInventoryCache.getOrCreate(level, net.origin).count("minecraft:grass_block") == 1L })
        net.storage.clearContent()
        check("and nothing is lost", counts(star) == before) { counts(star) }
        fill(level, corner, StarRules.restartAt(star.cost))
        net.run(2)
        check("with FE it is all back", star.running && counted(net, GRASS) == 80L) { counted(net, GRASS) }
        fill(level, corner, star.capacity)
    }

    private fun limits(net: LiveNetwork, corner: BlockPos) {
        val level = net.level
        val star = star(level, corner)!!
        val grass = ItemResource.of(GRASS)
        val low = star.cost
        check("what is above the limit is taken and gone", put(star, grass, Int.MAX_VALUE) == Int.MAX_VALUE && star.items.largest!!.count == MAX_32 &&
            insert(net, ItemStack(GRASS, 64)) == 64 && star.items.largest!!.count == MAX_32) { counts(star) }
        check("it costs 50,000 FE at the 32-bit limit, with room for a thousand ticks", star.cost == 50_000L && star.capacity == 50_000_000L) { "${star.cost}, ${star.capacity}" }
        star.addStars(63 - StarRules.slots(star.stars))
        star.settings = star.settings.copy(limit = StarLimit.BITS_64)
        check("four items need 64 slots for the 64-bit limit", star.settings.limit == StarLimit.BITS_32 && star.items.room == 63) { star.items.room }
        star.addStars(1)
        star.settings = star.settings.copy(limit = StarLimit.BITS_64)
        val coal = ItemResource.of(Items.COAL)
        check("with those it can be chosen, and nothing else fits in", star.settings.limit == StarLimit.BITS_64 && star.items.size() == 4 && put(star, coal, 1) == 0 && !star.items.takes(coal)) { star.items.room }
        put(star, grass, Int.MAX_VALUE)
        put(star, grass, Int.MAX_VALUE)
        check("the 64-bit limit goes on from there", star.items.largest!!.count == 3 * MAX_32) { counts(star) }
        fill(level, corner, star.capacity)
        net.run(2)
        check("the network counts all of it", counted(net, GRASS) == 3 * MAX_32 + 10) { counted(net, GRASS) }
        check("also in the terminal", net.runUntil(100) { NetworkInventoryCache.getOrCreate(level, net.origin).variantCount(BufferKey.of(ItemStack(GRASS))) == 3 * MAX_32 }) {
            NetworkInventoryCache.getOrCreate(level, net.origin).getAllItems().map { it.itemId to it.count }
        }
        star.settings = star.settings.copy(limit = StarLimit.BITS_32, priority = 6)
        check("it can't go back to the lower limit with more than that inside", star.settings.limit == StarLimit.BITS_64 && star.settings.priority == 6 && star.items.largest!!.count == 3 * MAX_32) { star.settings }
        star.settings = star.settings.copy(priority = 5)

        // The FE that no longer fit stay, and are used up first.
        val stored = star.energy.stored
        Transaction.openRoot().use { transaction ->
            val slot = star.items.slots.indexOfFirst { it.resource == grass }
            var left = star.items.slots[slot].count - 70
            while (left > 0) left -= star.items.extract(slot, grass, left.coerceAtMost(MAX_32).toInt(), transaction)
            transaction.commit()
        }
        check("the capacity only sinks with the FE", star.cost == low && star.capacity == stored) { "${star.capacity} of $stored" }
        net.run(1)
        check("as they are used", star.energy.stored == stored - low && star.capacity == stored - low) { "${star.capacity} of $stored" }
        star.settings = star.settings.copy(limit = StarLimit.BITS_32)
        check("with less inside it can, and has room for more items again", star.settings.limit == StarLimit.BITS_32 && star.items.takes(coal))
    }

    private fun settings(net: LiveNetwork, corner: BlockPos) {
        val level = net.level
        val star = star(level, corner)!!
        val before = star.settings
        fun set(settings: StarSettings) {
            star.settings = settings
            MicroStars.changed(level, star)
        }
        fun goesIn(stack: ItemStack): Boolean {
            val had = star.items.slots.sumOf { it.count }
            insert(net, stack)
            net.storage.clearContent()
            return star.items.slots.sumOf { it.count } == had + stack.count
        }
        val grass = ItemStack(GRASS)
        store(net, priority = 3)
        set(before.copy(priority = 1))
        val after = goesIn(grass)
        set(before.copy(priority = 5))
        check("the higher priority comes first", !after && goesIn(grass))
        store(net)
        val coal = ItemResource.of(Items.COAL)
        fun card() = NetworkDiscovery.discoverNetwork(level, net.origin).storageCards.map { it.capability }.filterIsInstance<StorageSideCapability>().first { it.adjacentPos == corner }
        fun takes(item: Item) = listOf(card().acceptsItem(ItemStack(item), level.registryAccess()), card().acceptsItem(BufferKey.itemId(item), false)).distinct().single()
        set(before.copy(autoAccept = false))
        check("a whitelist lets only in what has a slot", goesIn(grass) && !goesIn(ItemStack(Items.COAL)) && takes(GRASS) && !takes(Items.COAL) && coal !in star.items)
        check("a player can list more", star.items.list(coal) && !star.items.list(coal) && takes(Items.COAL) && goesIn(ItemStack(Items.COAL)))
        val at = slotOf(star, coal)
        empty(star, coal)
        check("which stays when it is empty", slotOf(star, coal) == at && goesIn(ItemStack(Items.COAL)) && slotOf(star, coal) == at) { counts(star) }
        val jeb = ItemStack(Items.COAL).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("jeb")) }
        check("the same item with a name is another one", !goesIn(jeb) && !card().acceptsItem(jeb, level.registryAccess()))
        check("until it is removed", remove(star, coal) && !goesIn(ItemStack(Items.COAL)) && !takes(Items.COAL))
        val namedCoal = ItemResource.of(jeb)
        fun acceptsPatch(stack: ItemStack) = card().acceptsItem(BufferKey.itemId(Items.COAL), stack.componentsPatch, level.registryAccess())
        check("a slot for named coal does not accept plain coal on a network route",
            star.items.list(namedCoal) && acceptsPatch(jeb) && !acceptsPatch(ItemStack(Items.COAL)) && !takes(Items.COAL) && remove(star, namedCoal))
        check("what doesn't stack can't be listed", !star.items.list(ItemResource.of(Items.DIAMOND_SWORD)))
        val last = star.items.size() - 1
        check("a slot can be chosen", star.items.list(coal, last) && slotOf(star, coal) == last && remove(star, coal))
        set(before)
        check("something new is listed as it goes in", takes(Items.COAL) && goesIn(ItemStack(Items.COAL)) && coal in star.items)
        empty(star, coal)
        set(before.copy(autoAccept = false))
        check("and still is when it is out again", goesIn(ItemStack(Items.COAL)) && remove(star, coal))
        check("no fluid goes in with the items", !card().accepts(Resource(FluidResourceType, "minecraft:water")))
        listing(net, star, corner)
        set(before.copy(channel = DyeColor.RED))
        check("it is on its channel", counted(net, GRASS, ChannelFilter.Color(DyeColor.RED)) > 0 && counted(net, GRASS, ChannelFilter.Color(DyeColor.WHITE)) == 0L) {
            "${counted(net, GRASS, ChannelFilter.Color(DyeColor.RED))} red"
        }
        set(before)

        val made = StarSettings(true, StarLimit.BITS_64, 7, DyeColor.LIME, autoAccept = true, pull = true)
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess())
        val open = StarOpenData(corner, StarView.of(star), made)
        StarOpenData.STREAM_CODEC.encode(buf, open)
        check("what the screen shows survives sending", StarOpenData.STREAM_CODEC.decode(buf) == open && buf.readableBytes() == 0)
        val payload = SetStarPayload(3, before, made)
        SetStarPayload.CODEC.encode(buf, payload)
        check("so does what a player changes", SetStarPayload.CODEC.decode(buf) == payload && buf.readableBytes() == 0)
        val entries = listOf(StarEntry(item = ItemResource.of(named), count = 3 * MAX_32), StarEntry(fluid = FluidResource.of(Fluids.LAVA)), StarEntry(count = 4, missing = "missing_mod:thing"), StarEntry.FREE)
        val list = StarListPayload(3, 9, entries.withIndex().associate { (i, entry) -> 2 * i to entry })
        StarListPayload.CODEC.encode(buf, list)
        check("and the list", StarListPayload.CODEC.decode(buf) == list && buf.readableBytes() == 0)
        val change = ListInStarPayload(3, -1, entries[0], true)
        ListInStarPayload.CODEC.encode(buf, change)
        check("and a change to it", ListInStarPayload.CODEC.decode(buf) == change && buf.readableBytes() == 0)
        val suggestions = StarSuggestionsPayload(3, true, false, entries.map { StarSuggestion(it, it.count > 0L) })
        StarSuggestionsPayload.CODEC.encode(buf, suggestions)
        check("and what could go on it", StarSuggestionsPayload.CODEC.decode(buf) == suggestions && buf.readableBytes() == 0)
        val newer = made.copy(priority = 9)
        check("two players' changes don't undo each other", newer.changed(made, made.copy(channel = DyeColor.RED)) == newer.copy(channel = DyeColor.RED) && newer.changed(made, made) == newer)
        check("made-up settings are brought into range", StarSettings(priority = -4).sane().priority == 0 && StarSettings(priority = 5000).sane().priority == StarSettings.MAX_PRIORITY)
    }

    /** The list on the screen, as the server and the client have it. */
    private fun listing(net: LiveNetwork, star: MicroStar, corner: BlockPos) {
        val player = FakePlayerFactory.getMinecraft(net.level)
        val coal = StarEntry(item = ItemResource.of(Items.COAL))
        val data = StarOpenData(corner, StarView.of(star), star.settings)
        val menu = MicroStarMenu(7, player.inventory, data, star)
        fun shown(): List<StarEntry> {
            menu.broadcastChanges()
            return menu.entries
        }
        check("the list has every slot", shown().map { it.resource to it.count } == star.items.slots.map { (if (it.resource.isEmpty) FluidResource.EMPTY else it.resource) to it.count }) { menu.entries }
        player.setPos(corner.x + 100.0, corner.y.toDouble(), corner.z.toDouble())
        menu.list(player, 5, coal, true)
        check("from far away nobody can change it", coal.item !in star.items)
        player.setPos(corner.x.toDouble(), corner.y.toDouble(), corner.z.toDouble())
        menu.list(player, 5, coal, true)
        check("a player puts an item in the slot they point at", star.items.slots[5].resource == coal.item && shown()[5] == coal) { menu.entries }
        put(star, coal.item, 3)
        menu.list(player, 5, coal, false)
        check("it can't be removed with something inside", star.items.slots[5].resource == coal.item)
        empty(star, coal.item)
        menu.list(player, 5, StarEntry(item = ItemResource.of(STONE)), false)
        check("nor when the slot is for something else by now", star.items.slots[5].resource == coal.item)
        menu.list(player, 5, coal, false)
        check("empty it can", star.items.slots[5].isFree && shown()[5].isFree)
        val client = MicroStarMenu(7, player.inventory, data)
        client.show(3, mapOf(1 to coal))
        client.show(4, mapOf(3 to coal.copy(count = 9)))
        check("the client puts the changes together", client.entries == listOf(StarEntry.FREE, coal, StarEntry.FREE, coal.copy(count = 9))) { client.entries }
        client.show(1, emptyMap())
        check("also when there are fewer slots", client.entries == listOf(StarEntry.FREE))
    }

    /** It takes things out of the network's other storage by itself. */
    private fun bringing(net: LiveNetwork, corner: BlockPos) {
        val level = net.level
        val star = star(level, corner)!!
        val before = star.settings
        val grass = ItemResource.of(GRASS)
        val dirt = ItemResource.of(Items.DIRT)
        fun set(settings: StarSettings) {
            star.settings = settings
            MicroStars.changed(level, star)
        }
        /** What is left of 100 grass blocks and 100 dirt a few seconds after they are in the barrel. */
        fun left(): Pair<Int, Int> {
            net.storage.clearContent()
            for ((i, item) in listOf(GRASS, Items.DIRT).withIndex()) for (stack in 0..1) net.storage.setItem(5 + 2 * i + stack, ItemStack(item, 50))
            net.run(100)
            return net.storage.count(GRASS) to net.storage.count(Items.DIRT)
        }
        val base = before.copy(autoAccept = false, priority = 0)
        fill(level, corner, star.capacity)
        remove(star, dirt)
        val had = star.items.countOf(grass)
        check("there is grass in it and room for dirt", had > 0 && dirt !in star.items && star.items.used < star.items.room) { counts(star) }

        set(base)
        check("without pulling, other storage keeps everything", left() == 100 to 100) { left() }
        set(base.copy(pull = true))
        check("it pulls what is on the list", left() == 0 to 100 && star.items.countOf(grass) == had + 100) { counts(star) }
        star.items.list(dirt)
        check("also when there is none of it yet", left() == 0 to 0 && star.items.countOf(dirt) == 100L) { counts(star) }
        val cache = NetworkInventoryCache.getOrCreate(level, net.origin)
        check("and the network's counts stay right", cache.variantCount(BufferKey.of(ItemStack(Items.DIRT))) == 100L) { cache.variantCount(BufferKey.of(ItemStack(Items.DIRT))) }
        empty(star, dirt)
        check("and when it is empty again", left() == 0 to 0 && star.items.countOf(dirt) == 100L) { counts(star) }
        remove(star, dirt)
        set(base.copy(pull = true, autoAccept = true))
        check("with auto accept it pulls nothing new either", left() == 0 to 100 && dirt !in star.items) { counts(star) }
        star.items.list(dirt)

        store(net, priority = 1)
        set(base.copy(pull = true))
        check("storage with a higher priority is left alone", left() == 100 to 100) { counts(star) }
        set(base.copy(pull = true, priority = 1))
        check("with the same it isn't", left() == 0 to 0) { counts(star) }
        store(net)

        set(base)
        left()
        for (pull in listOf(true, false)) {
            set(base.copy(pull = pull))
            net.run(35)
        }
        check("turned off again right away it pulls nothing", net.storage.count(GRASS) == 100 && net.storage.count(Items.DIRT) == 100) { counts(star) }
        val storageNode = level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        set(base.copy(pull = true))
        net.run(55)
        cache.readAllNow()
        storageNode.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.run(30)
        check("nothing is taken once the Storage Card is gone", net.storage.count(GRASS) == 100 && net.storage.count(Items.DIRT) == 100) { counts(star) }
        store(net)

        set(base.copy(pull = true, limit = StarLimit.BITS_32))
        put(star, grass, (MAX_32 - star.items.countOf(grass) - 70).toInt())
        fill(level, corner, star.capacity)
        check("it goes on at the limit, what is above it is gone", left() == 0 to 0 && star.items.countOf(grass) == MAX_32) { "${left()}, ${counts(star)}" }
        check("also when it was full before", left() == 0 to 0 && star.items.countOf(grass) == MAX_32) { "${left()}, ${counts(star)}" }
        net.storage.setItem(5, ItemStack(GRASS, 64))
        cache.readAllNow()
        check("and the network counts only what is kept", net.runUntil(40) { net.storage.isEmpty } && cache.variantCount(BufferKey.of(ItemStack(GRASS))) == MAX_32) { cache.variantCount(BufferKey.of(ItemStack(GRASS))) }
        net.storage.clearContent()
        Transaction.openRoot().use { t ->
            star.items.extract(star.items.slots.indexOfFirst { it.resource == grass }, grass, (MAX_32 - had).toInt(), t)
            t.commit()
        }

        twoStars(net, corner, base.copy(pull = true))
        empty(star, dirt)
        net.storage.clearContent()
        set(before)
    }

    private fun twoStars(net: LiveNetwork, corner: BlockPos, settings: StarSettings) {
        val level = net.level
        val star = star(level, corner)!!
        val dirt = ItemResource.of(Items.DIRT)
        val second = corner.north(SIZE)
        placeCube(level, second)
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        net.run(3)
        val other = star(level, second)!!
        other.addStars(12)
        fill(level, second, other.capacity)
        fun set(star: MicroStar, settings: StarSettings) {
            star.settings = settings
            MicroStars.changed(level, star)
        }
        suggesting(net, star, other)
        val total = star.items.countOf(dirt) + 40
        other.items.list(dirt)
        put(other, dirt, 40)
        set(star, settings)
        set(other, settings)
        net.run(100)
        check("two that pull at the same priority leave each other alone", other.items.countOf(dirt) == 40L && star.items.countOf(dirt) == total - 40) { "${counts(star)}, ${counts(other)}" }
        set(other, settings.copy(pull = false))
        net.run(100)
        check("one that is off is emptied", other.items.countOf(dirt) == 0L && star.items.countOf(dirt) == total) { "${counts(star)}, ${counts(other)}" }
        set(other, settings.copy(pull = true, limit = StarLimit.BITS_64))
        repeat(3) { put(star, dirt, Int.MAX_VALUE) }
        val much = star.items.countOf(dirt)
        fill(level, second, other.capacity)
        fill(level, corner, star.capacity)
        set(other, other.settings.copy(priority = 1))
        check("the one with the higher priority gets it, billions in no time", net.runUntil(120) { star.items.countOf(dirt) == 0L } && other.items.countOf(dirt) == much) { "$much, ${counts(star)}, ${counts(other)}" }
        FakePlayerFactory.getMinecraft(level).setShiftKeyDown(true)
        MicroStars.cube(second).forEach { level.destroyBlock(it, false) }
        FakePlayerFactory.getMinecraft(level).setShiftKeyDown(false)
        net.run(3)
    }

    /** What the screen offers to list in [star]. */
    private fun suggesting(net: LiveNetwork, star: MicroStar, other: MicroStar) {
        val level = net.level
        val before = star.settings
        for (one in listOf(star, other)) one.settings = one.settings.copy(pull = false, autoAccept = false)
        MicroStars.changed(level, star)
        val coal = ItemResource.of(Items.COAL)
        val jeb = ItemResource.of(ItemStack(Items.COAL).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("jeb")) })
        net.storage.clearContent()
        for ((i, stack) in listOf(ItemStack(Items.COAL, 9), jeb.toStack(12), ItemStack(GRASS, 5), ItemStack(Items.DIAMOND_SWORD), ItemStack(Items.EMERALD, 3)).withIndex()) net.storage.setItem(i, stack)
        NetworkInventoryCache.getOrCreate(level, net.origin).readAllNow()
        fun offered() = StarSuggestion.of(level, star).map { Triple(it.entry.item, it.entry.count, it.taken) }
        val emerald = ItemResource.of(Items.EMERALD)
        val all = listOf(Triple(jeb, 12L, false), Triple(coal, 9L, false), Triple(emerald, 3L, false))
        check("what the network has and could be listed is offered, the most first", offered() == all) { offered() }
        other.items.list(coal)
        check("what another storage has a slot for is only marked", offered() == listOf(all[0], all[2], Triple(coal, 9L, true))) { offered() }
        star.items.list(jeb)
        check("what this one lists is gone", offered() == listOf(all[2], Triple(coal, 9L, true))) { offered() }
        remove(other, coal)
        remove(star, jeb)
        val player = FakePlayerFactory.getMinecraft(level)
        val client = MicroStarMenu(7, player.inventory, StarOpenData(star.corner!!, StarView.of(star), star.settings))
        val parts = offered().map { StarSuggestion(StarEntry(item = it.first), it.third) }
        client.receive(parts.take(1), isFirst = true, isLast = false)
        val waits = client.suggestions == null
        client.receive(parts.drop(1), isFirst = false, isLast = true)
        check("the client has them once all parts are there", waits && client.suggestions == parts)
        net.storage.clearContent()
        star.settings = before
        MicroStars.changed(level, star)
        NetworkInventoryCache.getOrCreate(level, net.origin).readAllNow()
    }

    /** Only the network gets in, and blocks next to it are in nobody's way. */
    private fun neighbors(net: LiveNetwork, corner: BlockPos) {
        val level = net.level
        val star = star(level, corner)!!
        val before = counts(star)
        val pos = corner.west()
        fun cached() = NetworkInventoryCache.getOrCreate(level, net.origin).variantCount(BufferKey.of(ItemStack(GRASS)))

        for (at in listOf(pos, pos.above())) {
            SmokeScenarios.place(level, at, ModBlocks.EXPORT_CHEST.defaultBlockState())
            val chest = level.getBlockEntity(at) as ExportChestBlockEntity
            chest.tickInterval = 1
            chest.pushFace = Direction.EAST
            chest.setItem(0, ItemStack(GRASS, 5))
        }
        net.run(20)
        check("an Export Chest next to it can't push anything in", counts(star) == before &&
            listOf(pos, pos.above()).all { (level.getBlockEntity(it) as ExportChestBlockEntity).getItem(0).count == 5 }) { counts(star) }
        SmokeScenarios.place(level, pos.west(), Blocks.BARREL.defaultBlockState())
        (level.getBlockEntity(pos) as ExportChestBlockEntity).pushFace = Direction.WEST
        check("but into a barrel it does", net.runUntil(20) { (level.getBlockEntity(pos.west()) as Container).count(GRASS) == 5 })
        for (at in listOf(pos, pos.above(), pos.west())) {
            (level.getBlockEntity(at) as Container).clearContent()
            level.removeBlock(at, false)
        }

        // As a player might who expects to need a Node. The card comes before the storage's own.
        val card = ItemStack(ModItems.STORAGE_CARD).also { StorageCard.setPriority(it, 99) }
        for (at in listOf(pos, pos.above())) {
            SmokeScenarios.place(level, at, ModBlocks.NODE.defaultBlockState())
            (level.getBlockEntity(at) as NodeBlockEntity).let {
                it.setStack(Direction.EAST, 0, card.copy())
                // Joined to it there, the face would have no use for a card.
                it.toggleForcedPipeBlock(Direction.EAST)
            }
        }
        val pipes = (1..SIZE).map(pos::south)
        for (at in pipes) SmokeScenarios.place(level, at, ModBlocks.PIPE.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        net.run(3)
        val joined = NetworkDiscovery.discoverNetwork(level, net.origin).nodes.map { it.pos }
        check("Nodes next to it are on the network, with their cards on it", listOf(pos, pos.above()).all {
            it in joined && (level.getBlockEntity(it) as NodeBlockEntity).getSideCapabilities(Direction.EAST).size == 1
        }) { joined }
        check("a Storage Card there neither hides nor doubles what is inside", counted(net, GRASS) == before[0] + before[1] && net.runUntil(100) { cached() == before[0] }) {
            "${counted(net, GRASS)} and ${cached()} of $before"
        }
        val settings = star.settings
        star.settings = settings.copy(autoAccept = false)
        MicroStars.changed(level, star)
        check("nor does it get around the whitelist", insert(net, ItemStack(Items.COAL)) == 1 && net.storage.count(Items.COAL) == 1 && counts(star) == before) { counts(star) }
        star.settings = settings
        MicroStars.changed(level, star)
        net.storage.clearContent()
        for (at in pipes + pos + pos.above()) level.removeBlock(at, false)
        net.run(3)
    }

    /** A script's job gets its result from the storage. */
    private fun pulling(net: LiveNetwork, corner: BlockPos) {
        val level = net.level
        val star = star(level, corner)!!
        val before = counts(star)
        val setsPos = net.origin.south()
        SmokeScenarios.place(level, setsPos, ModBlocks.PROCESSING_STORAGE.defaultBlockState())
        SmokeScenarios.place(level, net.freePos, ModBlocks.TERMINAL.defaultBlockState())
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("box")) })
        val set = ItemStack(ModItems.PROCESSING_SET)
        ProcessingSet.setRecipe(set, "", listOf(RecipeIngredient(ItemStack(Items.COAL), 1)), listOf(RecipeIngredient(ItemStack(Items.DIAMOND), 1)), 0, registryAccess = level.registryAccess())
        (level.getBlockEntity(setsPos) as ProcessingStorageBlockEntity).setItem(0, set)
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        net.run(5)
        val terminal = level.getBlockEntity(net.freePos) as TerminalBlockEntity
        terminal.setScript("main", """
            network:handle('${ProcessingSet.computeRecipeId(set, level.registryAccess())}', function(job, items)
                network:get('box'):insert(items.coal)
                job:pull(network:get('micro_star'))
            end)
        """.trimIndent())
        PlatformServices.modState.startScript(level, net.freePos)
        net.storage.setItem(0, ItemStack(Items.COAL))
        net.run(40)
        val order = BlockCraftSubmitter.submit(level, net.nodePos, ItemStack(Items.DIAMOND), 1, ChannelFilter.All)
        val job = (order as? BlockCraftSubmitter.Result.Submitted)?.pending
        net.runUntil(1000) { net.target.count(Items.COAL) == 1 }
        net.run(20)
        val waited = job?.isComplete == false
        put(star, ItemResource.of(Items.DIAMOND), 1)
        check("a job can pull its result from the storage", net.runUntil(1000) { job?.success == true } && waited) { "$order, $waited, ${job?.failReason}, ${terminal.lastError}" }

        // As after a restart, when only the position of the storage is left.
        net.target.clearContent()
        net.storage.setItem(0, ItemStack(Items.COAL))
        NetworkStorageHelper.extractVariantAcrossNetwork(level, NetworkDiscovery.discoverNetwork(level, net.origin), "minecraft:diamond", ItemStack(Items.DIAMOND).componentsPatch, 64)
        net.run(40)
        fun cpu() = level.getBlockEntity(net.origin.east(4)) as CraftingCoreBlockEntity
        BlockCraftSubmitter.submit(level, net.nodePos, ItemStack(Items.DIAMOND), 1, ChannelFilter.All)
        net.runUntil(1000) { net.target.count(Items.COAL) == 1 }
        net.run(20)
        net.reloadCpu()
        PlatformServices.modState.stopScript(level, net.freePos)
        net.run(100)
        val waiting = !cpu().scheduler.isIdle
        put(star, ItemResource.of(Items.DIAMOND), 1)
        check("also after the CPU was loaded again", net.runUntil(1000) { cpu().scheduler.isIdle } && waiting && net.target.count(Items.COAL) == 1) { "waited $waiting, idle ${cpu().scheduler.isIdle}" }

        PlatformServices.modState.stopScript(level, net.freePos)
        for (pos in listOf(net.freePos, setsPos)) level.removeBlock(pos, false)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.target.clearContent()
        net.run(20)
        net.storage.clearContent()
        NetworkStorageHelper.extractVariantAcrossNetwork(level, NetworkDiscovery.discoverNetwork(level, net.origin), "minecraft:diamond", ItemStack(Items.DIAMOND).componentsPatch, 64)
        check("and nothing else changed in it", counts(star) == before) { counts(star) }
    }

    /** `/setblock` and `/fill` put a block in place of another without the usual notice. */
    private fun replacing(net: LiveNetwork, corner: BlockPos) {
        val level = net.level
        val star = star(level, corner)!!
        val before = counts(star)
        command(level, "setblock ${corner.x} ${corner.y} ${corner.z} minecraft:barrel")
        (level.getBlockEntity(corner) as Container).setItem(0, ItemStack(Items.EMERALD, 9))
        net.run(3)
        check("a block set in place of one of its own takes it apart", star.corner == null && star(level, corner) == null && star.blocks.size == MicroStars.BLOCKS - 1 &&
            MicroStars.cube(corner).none { isBuilt(level, it) }) { star.corner }
        check("and is no storage of the network", counted(net, Items.EMERALD) == 0L && insert(net, ItemStack(GRASS)) == 1 && net.storage.count(GRASS) == 1)
        net.storage.clearContent()
        (level.getBlockEntity(corner) as Container).clearContent()
        SmokeScenarios.place(level, corner, AnBlocks.MICRO_STAR_STORAGE.defaultBlockState())
        net.run(3)
        check("whole again it has everything", star(level, corner) === star && star.corner == corner && counts(star) == before) { counts(star) }
    }

    private fun breaking(net: LiveNetwork, corner: BlockPos) {
        val level = net.level
        val star = star(level, corner)!!
        val player = FakePlayerFactory.getMinecraft(level)
        val state = level.getBlockState(corner)
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack(Items.IRON_PICKAXE))
        player.setShiftKeyDown(false)
        check("it can't be mined without sneaking", state.getDestroyProgress(player, level, corner) == 0f && !player.gameMode.destroyBlock(corner) && star.corner == corner)

        val breakerPos = corner.west()
        SmokeScenarios.place(level, breakerPos.west(), ModBlocks.PIPE.defaultBlockState())
        SmokeScenarios.place(level, breakerPos, ModBlocks.BREAKER.defaultBlockState().setValue(BreakerBlock.FACING, Direction.EAST))
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val breaker = level.getBlockEntity(breakerPos) as BreakerBlockEntity
        val started = breaker.startBreak(level)
        net.runUntil(400) { !breaker.isBreaking }
        check("a Breaker can't break it", breaker.targetPos == corner && !breaker.isBreaking && star.corner == corner) { "started $started, breaking ${breaker.isBreaking}, ${breaker.targetPos}" }
        level.removeBlock(breakerPos, false)
        level.removeBlock(breakerPos.west(), false)
        // Behind it, so it shields the rest of the network.
        val blast = corner.offset(0, 1, -2)
        SmokeScenarios.place(level, blast.west(), Blocks.COBBLESTONE.defaultBlockState())
        level.explode(null, blast.x + 0.5, blast.y.toDouble(), blast.z + 0.5, 3f, Level.ExplosionInteraction.BLOCK)
        check("an explosion doesn't break it", star.corner == corner && level.getBlockState(blast.west()).isAir)

        player.setShiftKeyDown(true)
        check("sneaking it is mined", state.getDestroyProgress(player, level, corner) > 0f)
        val drops = ArrayList<ItemStack>()
        val listener = Consumer<EntityJoinLevelEvent> { event -> (event.entity as? ItemEntity)?.let { drops += it.item.copy() } }
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent::class.java, listener)
        val broken = try {
            player.gameMode.destroyBlock(corner)
        } finally {
            NeoForge.EVENT_BUS.unregister(listener)
        }
        check("and drops itself", broken && drops.singleOrNull()?.let { it.`is`(AnBlocks.MICRO_STAR_STORAGE.asItem()) && it.count == 1 } == true) { drops }
        net.run(2)
        check("the others show that it isn't whole", star.corner == null && MicroStars.cube(corner).none { isBuilt(level, it) } &&
            counted(net, GRASS) == 0L && star.items.used > 0) { counts(star) }
        check("and take no FE", MicroStars.cube(corner).drop(1).none { energyAt(level, it, Direction.UP) != null })
        SmokeScenarios.place(level, corner, AnBlocks.MICRO_STAR_STORAGE.defaultBlockState())
        net.run(3)
        check("put back it is whole again", star(level, corner) === star && star.corner == corner && counted(net, GRASS) > 0) { counted(net, GRASS) }
        player.setShiftKeyDown(false)
    }

    /** Where the storages in the world's files are. */
    private fun savedCorners(level: ServerLevel): List<BlockPos> = Files.walk(level.server.getWorldPath(LevelResource.ROOT)).use { files ->
        files.filter { it.fileName.toString() == "micro_stars.dat" }.toList()
    }.flatMap { file ->
        val stars = runCatching { NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()) }.getOrNull()?.getCompoundOrEmpty("data")?.getListOrEmpty("stars")
        stars.orEmpty().mapNotNull { tag -> (tag as CompoundTag).getIntArray("corner").orElse(null)?.let { BlockPos(it[0], it[1], it[2]) } }
    }

    private fun moving(net: LiveNetwork, corner: BlockPos) {
        val level = net.level
        val star = star(level, corner)!!
        val before = counts(star)
        // Half of it goes to the other side, twice, and then back again.
        fun move(from: BlockPos, to: BlockPos) {
            val old = MicroStars.cube(from).toSet()
            val new = MicroStars.cube(to).toSet()
            (old - new).forEach { level.destroyBlock(it, false) }
            (new - old).forEach { SmokeScenarios.place(level, it, AnBlocks.MICRO_STAR_STORAGE.defaultBlockState()) }
            net.run(3)
        }
        val half = corner.north(SIZE / 2)
        val next = corner.north(SIZE)
        move(corner, half)
        check("built again on its other side it keeps everything", star(level, half) === star && star.corner == half && counts(star) == before &&
            star.blocks == MicroStars.cube(half).toSet() && star(level, front(corner)) == null) { "${star.corner}, ${counts(star)}" }
        // Right away, the blocks are saved long before the next autosave.
        check("where it is now is saved", net.runUntil(40) { half in savedCorners(level) }) { savedCorners(level) }
        move(half, next)
        check("and once more", star.corner == next && counts(star) == before) { "${star.corner}, ${counts(star)}" }

        // A second one next to it. Half of each is a cube of two storages.
        placeCube(level, corner)
        net.run(3)
        val other = star(level, corner)!!
        check("a storage next to it is another one", other !== star && other.corner == corner && star.corner == next)
        val halves = MicroStars.cube(half)
        for (pos in MicroStars.cube(corner) + MicroStars.cube(next)) if (pos !in halves) level.destroyBlock(pos, false)
        net.run(3)
        check("two halves don't become one", other.corner == null && star.corner == null && MicroStars.of(level).isMixed(corner) &&
            counts(star) == before) { "${other.corner}, ${star.corner}" }
        for (pos in halves) if (star(level, pos) === other) level.destroyBlock(pos, false)
        check("the second is gone with its half", halves.count { star(level, it) === star } == MicroStars.BLOCKS / 2)
        (halves.filter { level.getBlockState(it).isAir }).forEach { SmokeScenarios.place(level, it, AnBlocks.MICRO_STAR_STORAGE.defaultBlockState()) }
        net.run(3)
        move(half, corner)
        check("back in its place it works as before", star.corner == corner && counts(star) == before && net.runUntil(5) { counted(net, GRASS) > 0 }) { "${star.corner}, ${counts(star)}, running ${star.running}" }
        net.reload(corner)
        check("a block that loads finds its storage", (level.getBlockEntity(corner) as MicroStarBlockEntity).star === star)
    }

    private fun snapshot(level: ServerLevel, pos: BlockPos) =
        level.getBlockState(pos) to level.getBlockEntity(pos)!!.saveWithFullMetadata(level.registryAccess())

    /** Takes [cube] away as the Cut and Paste Gadget of Building Gadgets does. Gives back what each block was. */
    private fun cut(level: ServerLevel, cube: List<BlockPos>) = cube.map { pos ->
        val was = snapshot(level, pos)
        level.removeBlockEntity(pos)
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_KNOWN_SHAPE or Block.UPDATE_SUPPRESS_DROPS)
        was
    }

    private fun paste(level: ServerLevel, blocks: List<Pair<BlockState, CompoundTag>>, cube: List<BlockPos>) = cube.forEachIndexed { i, pos ->
        level.setBlockAndUpdate(pos, blocks[i].first)
        level.getBlockEntity(pos)!!.loadCustomOnly(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), blocks[i].second))
    }

    private fun look(level: ServerLevel, cube: List<BlockPos>) = cube.forEach { level.getBlockState(it).tick(level, it, level.random) }

    /** Moved by other mods, all blocks at once. */
    private fun carrying(net: LiveNetwork, corner: BlockPos) {
        val level = net.level
        val stars = MicroStars.of(level)
        val star = star(level, corner)!!
        val before = counts(star)
        val here = MicroStars.cube(corner)
        val there = MicroStars.cube(corner.offset(0, SIZE + 2, 0))
        fun isAway() = star.blocks.isEmpty() && star in stars.all && star.goneSince != null

        // A mover can reach a block from an older world before it has had a tick to learn its id.
        paste(level, here.map { snapshot(level, it).also { (_, tag) -> tag.remove("storage") } }, here)
        val blocks = cut(level, here)
        net.run(1)
        check("cut out it has no blocks and is kept", isAway() && counts(star) == before) { star.blocks }
        check("an admin finds it", star in stars.abandoned() && star.lastCorner == corner) { star.lastCorner }
        val ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        val saved = MicroStar.CODEC.parse(ops, MicroStar.CODEC.encodeStart(ops, star).getOrThrow()).getOrThrow()
        check("it is saved without blocks", saved.id == star.id && saved.lastCorner == corner && saved.goneSince == star.goneSince && saved.isScattered && counts(saved) == before)

        paste(level, blocks, there)
        net.run(3)
        check("pasted elsewhere it has everything", star.corner == there[0] && there.all { star(level, it) === star } && here.none { star(level, it) != null } &&
            counts(star) == before && star.goneSince == null) { "${star.corner}, ${star.blocks.size}" }
        paste(level, blocks, here)
        net.run(3)
        val copy = star(level, corner)
        check("a copy is a new one with nothing in it", copy != null && copy !== star && copy.isUntouched && star.corner == there[0] && counts(star) == before) { copy?.id }
        val ids = here.map { (level.getBlockEntity(it) as MicroStarBlockEntity).starId }.distinct()
        check("and its blocks know", ids == listOf(copy?.id)) { ids }
        cut(level, here)
        net.run(1)
        check("one that was never used isn't kept", copy !in stars.all)

        // Even if the original needs a repair, a distant copy must not take its contents.
        level.destroyBlock(there.last(), false)
        paste(level, blocks, here)
        net.run(2)
        check("a copy leaves a damaged original alone", star(level, corner)?.isUntouched == true && star(level, there[0]) === star &&
            star.corner == null && star.blocks.size == 63)
        cut(level, here)
        SmokeScenarios.place(level, there.last(), AnBlocks.MICRO_STAR_STORAGE.defaultBlockState())
        net.run(2)
        check("the repaired original has everything", star.corner == there[0] && counts(star) == before)

        // Half of it, with a block mined while the rest is away.
        val again = cut(level, there)
        paste(level, again.take(32), there.take(32))
        net.run(3)
        check("half of it is pasted, not whole yet", star.corner == null && star.blocks == there.take(32).toSet() && star.goneSince == null) { star.blocks.size }
        val player = FakePlayerFactory.getMinecraft(level)
        player.setShiftKeyDown(true)
        there.take(32).forEach { player.gameMode.destroyBlock(it) }
        player.setShiftKeyDown(false)
        check("mining that half doesn't delete what the others may bring back", isAway())
        paste(level, again, here)
        net.run(3)
        check("back where it was the network has it", star.corner == corner && counts(star) == before && net.runUntil(5) { counted(net, GRASS) > 0 }) { "${star.corner}, ${counts(star)}" }

        // The section first and without a word, as spatial storage does it. Its chunk doesn't tick there.
        val nether = level.server.getLevel(Level.NETHER)!!
        val far = MicroStars.cube(BlockPos(4, 100, 4))
        fun swap(from: ServerLevel, old: List<BlockPos>, to: ServerLevel, new: List<BlockPos>) {
            val taken = old.map { pos ->
                val was = from.getBlockState(pos) to from.getBlockEntity(pos)!!.saveWithFullMetadata(from.registryAccess())
                val chunk = from.getChunkAt(pos)
                chunk.getSection(chunk.getSectionIndex(pos.y)).setBlockState(pos.x and 15, pos.y and 15, pos.z and 15, Blocks.AIR.defaultBlockState())
                chunk.removeBlockEntity(pos)
                was
            }
            new.forEachIndexed { i, pos ->
                val chunk = to.getChunkAt(pos)
                chunk.getSection(chunk.getSectionIndex(pos.y)).setBlockState(pos.x and 15, pos.y and 15, pos.z and 15, taken[i].first)
                to.setBlockEntity(BlockEntity.loadStatic(pos, taken[i].first, taken[i].second, to.registryAccess())!!)
            }
        }
        swap(level, here, nether, far)
        look(nether, far)
        check("in another dimension it has everything", star(nether, far[0]) === star && star.corner == far[0] && star !in stars.all && counts(star) == before) { star.corner }
        swap(nether, far, level, here)
        net.run(3)
        check("and back again", star(level, corner) === star && star.corner == corner && star !in MicroStars.of(nether).all && counts(star) == before) { star.corner }

        // A tool in the hand of a player who isn't sneaking. A stick is one here.
        fun mayTake(item: Item): Boolean {
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack(item))
            return !NeoForge.EVENT_BUS.post(BreakBlockEvent(level, corner, level.getBlockState(corner), player)).isCanceled
        }
        check("only a tool that moves blocks may take it without sneaking", mayTake(Items.STICK) && !mayTake(Items.IRON_PICKAXE))
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack(Items.STICK))
        player.gameMode.destroyBlock(corner)
        check("holding a mover doesn't allow accidental mining", level.getBlockState(corner).block is MicroStarBlock && star.corner == corner)
        player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY)

        // The command, on another one.
        placeCube(level, there[0])
        net.run(3)
        val lost = star(level, there[0])!!
        lost.addStars(3)
        fun commanded(text: String): Int {
            var result = -1
            level.server.commands.performPrefixedCommand(level.server.createCommandSourceStack().withSuppressedOutput().withCallback { _, n -> result = n }, "advanced_nodes micro_star $text")
            return result
        }
        val others = commanded("check")
        check("one that has blocks can't be deleted", commanded("delete ${lost.id}") == 0 && lost in stars.all)
        val lifted = cut(level, there)
        net.run(1)
        paste(level, lifted, there)
        check("a paste is protected even before its first tick", commanded("delete ${lost.id}") == 0 && lost in stars.all)
        net.run(2)

        // Exchange just the block data, without clearing either cube first.
        fun exchange() {
            val a = here.map { snapshot(level, it) }
            val b = there.map { snapshot(level, it) }
            paste(level, a, there)
            paste(level, b, here)
            net.run(2)
        }
        exchange()
        check("two storages can exchange places", star(level, corner) === lost && star(level, there[0]) === star && counts(star) == before)
        exchange()
        check("they can exchange places again", star(level, corner) === star && star(level, there[0]) === lost)
        command(level, "fill ${there[0].x} ${there[0].y} ${there[0].z} ${there.last().x} ${there.last().y} ${there.last().z} minecraft:air")
        check("the command finds one more", commanded("check") == others + 1 && lost in stars.all) { "$others before, ${commanded("check")} now" }
        check("and deletes it when told to", commanded("delete ${lost.id.toString().take(13)}") == 1 && lost !in stars.all && star in stars.all && commanded("check") == others)
        check("an unknown id does nothing", commanded("delete ${lost.id}") == 0)

        placeCube(level, there[0])
        net.run(2)
        fill(level, there[0], 200)
        val charged = cut(level, there)
        net.run(1)
        paste(level, charged, there)
        net.run(2)
        check("a storage with only FE keeps its charge", star(level, there[0])?.energy?.stored == 200L)
        cut(level, there)
        net.run(1)
    }

    /** Pulls out of tanks at [tankPos] with more than fits in a number, and after them. */
    private fun manyFluids(net: LiveNetwork, corner: BlockPos, star: MicroStar, tankPos: BlockPos) = with(TestTanks) {
        val level = net.level
        val water = FluidResource.of(Fluids.WATER)
        fun pulls(ticks: Int, done: () -> Boolean) = net.runUntil(ticks) {
            fill(level, corner, star.capacity)
            done()
        }
        fun use(tank: TestTanks.Tank) {
            level.removeBlock(tankPos, false)
            place(level, tankPos)
            set(tankPos, tank)
        }
        use(object : TestTanks.Tank() {
            override fun getResource(index: Int) = water
            override fun getAmountAsLong(index: Int) = if (index == 0) Long.MAX_VALUE else 1000L
            override fun extract(index: Int, resource: FluidResource, amount: Int, transaction: TransactionContext) =
                if (index == 0 && resource == water) minOf(amount, 1000) else 0
        })
        // The first round can still go by the count from before.
        pulls(60) { false }
        val before = star.fluids.countOf(water)
        check("it keeps pulling from an endless tank sharing a block with another water tank", pulls(60) { star.fluids.countOf(water) > before }) { counts(star) }
        val small = TestTanks.Tank().also { it.put(0, Fluids.WATER, 5000) }
        use(small)
        check("and from an ordinary one after that", pulls(100) { small.count(Fluids.WATER) == 0 }) { "${small.count(Fluids.WATER)} left, ${counts(star)}" }
        val cache = NetworkInventoryCache.getOrCreate(level, net.origin)
        check("the network's count is right again", pulls(60) { cache.fluidAmount("minecraft:water") == star.fluids.countOf(water) }) { "${cache.fluidAmount("minecraft:water")}, ${counts(star)}" }
        val big = TestTanks.Tank(Int.MAX_VALUE).also { it.put(0, Fluids.WATER, 2_000_000_000) }
        use(big)
        check("billions of a fluid take no time", pulls(100) { big.count(Fluids.WATER) == 0 }) { "${big.count(Fluids.WATER)} left" }
    }

    /** With the storage as it is when it was just built. */
    private fun fluids(net: LiveNetwork, corner: BlockPos) {
        val level = net.level
        val star = star(level, corner)!!
        val player = FakePlayerFactory.getMinecraft(level)
        val water = FluidResource.of(Fluids.WATER)
        fun set(change: StarSettings.() -> StarSettings) {
            star.settings = star.settings.change()
            MicroStars.changed(level, star)
        }
        fun network() = NetworkDiscovery.discoverNetwork(level, net.origin)
        fun pour(id: String, amount: Long) = NetworkStorageHelper.insertFluidAcrossNetwork(level, network(), id, amount)
        fun stored() = NetworkStorageHelper.countFluid(level, network(), "minecraft:water")
        fun put(amount: Int) = Transaction.openRoot().use { t -> star.fluids.insert(water, amount, t).also { t.commit() } }

        star.addStars(10)
        set { copy(fluids = true) }
        check("with ten stars there is room for three fluids", star.items.size() == 0 && star.fluids.size() == 3 && star.contents === star.fluids) { star.fluids.size() }
        val input = MicroStarMenu(9, player.inventory, StarOpenData(corner, StarView.of(star), star.settings), star).getSlot(0)
        input.set(ItemStack(Items.NETHER_STAR))
        check("one more star is a slot, but no room for another", star.stars == 11 && star.fluids.size() == 3 && !input.hasItem()) { "${star.stars} stars, ${input.item} left" }
        input.set(ItemStack(Items.NETHER_STAR))
        check("the fourth slot is", star.stars == 12 && star.fluids.size() == 4 && !input.hasItem()) { "${star.stars} stars, ${input.item} left" }
        check("empty it costs the same as for items", star.cost == StarRules.cost(0) && star.capacity == 1000 * star.cost) { star.cost }
        fill(level, corner, star.capacity)
        net.run(2)

        check("the empty list keeps fluids out as well", star.running && pour("minecraft:water", 1000) == 0L && star.fluids.used == 0)
        star.fluids.list(water)
        check("the network puts in what is on the list", pour("minecraft:water", 5000) == 5000L && pour("minecraft:lava", 1000) == 0L && counts(star) == listOf(5000L)) { counts(star) }
        check("other mods see no tank", level.getCapability(Capabilities.Fluid.BLOCK, corner, Direction.UP) == null)
        set { copy(autoAccept = true, priority = 5) }
        check("items go elsewhere", insert(net, ItemStack(Items.DIRT, 5)) == 5 && net.storage.count(Items.DIRT) == 5 && star.items.used == 0)
        net.storage.clearContent()
        pour("minecraft:lava", 2000)
        check("each fluid is on its own", counts(star) == listOf(5000L, 2000L)) { counts(star) }
        set { copy(fluids = false) }
        check("it can't be switched with something in it", star.settings.fluids && counts(star) == listOf(5000L, 2000L)) { star.settings }
        val printed = ScriptChecks.script(net, "print(network:get('micro_star'):count('\$fluid:minecraft:water'))")
        val bare = MicroStar(settings = StarSettings(fluids = true)).also { it.corner = null }
        check("nothing is offered for one that isn't built", StarSuggestion.of(level, bare).isEmpty())
        val offered = StarSuggestion.of(level, star)
        check("nor fluids that have a slot", offered.none { it.entry.fluid == water }) { offered }
        check("scripts find its fluids", printed.any { "5000" in it }) { printed }

        put(Int.MAX_VALUE)
        check("what is above the limit is taken and gone", counts(star).first() == MAX_32 && star.cost == 50_000L) { "${counts(star)}, ${star.cost}" }
        star.addStars(127 - StarRules.slots(star.stars))
        set { copy(limit = StarLimit.BITS_64) }
        check("two fluids need 128 slots for the 64-bit limit", star.settings.limit == StarLimit.BITS_32)
        star.addStars(1)
        set { copy(limit = StarLimit.BITS_64) }
        check("with those it can be chosen", star.settings.limit == StarLimit.BITS_64 && star.fluids.size() == 2)
        put(Int.MAX_VALUE)
        put(Int.MAX_VALUE)
        fill(level, corner, star.capacity)
        net.run(2)
        check("the network counts all of it", stored() == 3 * MAX_32) { stored() }
        check("also in the terminal", net.runUntil(100) { NetworkInventoryCache.getOrCreate(level, net.origin).fluidAmount("minecraft:water") == 3 * MAX_32 }) {
            NetworkInventoryCache.getOrCreate(level, net.origin).fluidAmount("minecraft:water")
        }
        val ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        val loaded = MicroStar.CODEC.parse(ops, MicroStar.CODEC.encodeStart(ops, star).getOrThrow()).getOrThrow()
        check("fluids are saved", counts(loaded) == counts(star) && loaded.stars == 124 && loaded.settings == star.settings && loaded.fluids.getResource(0) == water) { counts(loaded) }

        val tankPos = net.nodePos.above()
        level.removeBlock(tankPos, false)
        SmokeScenarios.place(level, tankPos, Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 3))
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))
        val had = counts(star).first()
        fun card(priority: Int) = net.node.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD).also { StorageCard.setPriority(it, priority) })
        card(1)
        set { copy(pull = true, priority = 0) }
        net.run(120)
        check("a tank with a higher priority is left alone", level.getBlockState(tankPos).`is`(Blocks.WATER_CAULDRON) && counts(star).first() == had) { "${level.getBlockState(tankPos)}, ${counts(star)}" }
        card(0)
        check("it pulls more of a fluid it has", net.runUntil(100) { level.getBlockState(tankPos).`is`(Blocks.CAULDRON) } && counts(star).first() == had + 1000) { "${level.getBlockState(tankPos)}, ${counts(star)}" }
        manyFluids(net, corner, star, tankPos)
        set { copy(pull = false, priority = 5) }
        Transaction.openRoot().use { t ->
            var extra = star.fluids.countOf(water) - had
            while (extra > 0) {
                val taken = star.fluids.extract(0, water, minOf(extra, MAX_32).toInt(), t)
                require(taken > 0) { "Could not remove the remaining $extra mB of water" }
                extra -= taken
            }
            t.commit()
        }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        level.removeBlock(tankPos, false)
        SmokeScenarios.place(level, tankPos, Blocks.BARREL.defaultBlockState())
        net.run(2)

        star.energy.stored = 0L
        net.run(3)
        check("out of FE its fluids are locked", !star.running && stored() == 0L && pour("minecraft:water", 1000) == 0L && counts(star).first() == 3 * MAX_32) { stored() }
        fill(level, corner, star.capacity)
        net.run(2)
        val out = NetworkStorageHelper.extractResource(level, network(), Resource(FluidResourceType, "minecraft:water"), 1500)
        check("the network takes fluids out", out == 1500L && counts(star).first() == 3 * MAX_32 - 1500) { "$out, ${counts(star)}" }

        Transaction.openRoot().use { t ->
            for ((index, slot) in star.fluids.slots.withIndex()) while (slot.count > 0L) star.fluids.extract(index, slot.resource, Int.MAX_VALUE, t)
            t.commit()
        }
        set { copy(fluids = false) }
        check("empty slots for fluids still keep it from items", star.settings.fluids && star.fluids.used == 2) { star.settings }
        for (index in 0..1) star.fluids.free(index, star.fluids.slots[index].resource)
        set { copy(fluids = false) }
        check("once its list is empty it is for items again, with all its stars", !star.settings.fluids && star.items.size() == 8 && star.fluids.size() == 0) { star.settings }
    }

    private fun saving(level: ServerLevel, star: MicroStar) {
        val ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        fun save(it: MicroStar) = MicroStar.CODEC.encodeStart(ops, it).getOrThrow() as CompoundTag
        val saved = save(star)
        val loaded = MicroStar.CODEC.parse(ops, saved).getOrThrow()
        check("it is saved with everything in it", counts(loaded) == counts(star) && loaded.items.slots.map { it.resource } == star.items.slots.map { it.resource } &&
            loaded.energy.stored == star.energy.stored && loaded.running == star.running && loaded.corner == star.corner && loaded.blocks == star.blocks && loaded.settings == star.settings) { saved }
        val gaps = MicroStar(stars = 4, settings = StarSettings(autoAccept = true))
        for (item in listOf(GRASS, STONE, Items.DIRT)) put(gaps, ItemResource.of(item), 1)
        empty(gaps, ItemResource.of(STONE))
        val kept = MicroStar.CODEC.parse(ops, save(gaps)).getOrThrow()
        check("an empty slot is saved with what it is for", kept.items.used == 3 && kept.items.slots[1].let { it.resource == ItemResource.of(STONE) && it.count == 0L }) { save(gaps) }
        remove(gaps, ItemResource.of(STONE))
        val same = MicroStar.CODEC.parse(ops, save(gaps)).getOrThrow()
        check("each item stays in its slot", same.items.slots.map { it.resource } == gaps.items.slots.map { it.resource } && same.items.used == 2 && put(same, ItemResource.of(STONE), 1) == 1 &&
            same.items.getResource(1) == ItemResource.of(STONE)) { save(gaps) }
        // One from when the cube was 2x2x2.
        val small = saved.copy()
        small.store("blocks", BlockPos.CODEC.listOf(), star.blocks.take(8))
        val old = MicroStar.CODEC.parse(ops, small).getOrThrow()
        check("a smaller cube is no longer whole and keeps everything", old.corner == null && old.blocks.size == 8 && counts(old) == counts(star) && old.stars == star.stars) { old.corner }
        // One from when the 64-bit limit took no more slots.
        put(gaps, ItemResource.of(STONE), 1)
        val over = MicroStar.CODEC.parse(ops, save(gaps).also { it.store("settings", StarSettings.Saved.CODEC, StarSettings.Saved(StarSettings(limit = StarLimit.BITS_64, autoAccept = true))) }).getOrThrow()
        fun take(item: Item) = remove(over, ItemResource.of(item))
        check("more items than there is room for stay", over.items.room == 0 && over.items.used == 3 && put(over, ItemResource.of(STONE), 5) == 5 && put(over, ItemResource.of(Items.COAL), 1) == 0) { counts(over) }
        over.addStars(20)
        take(Items.DIRT)
        val noRoom = put(over, ItemResource.of(Items.COAL), 1) == 0
        take(GRASS)
        val full = over.items.room == 1 && over.items.used == 1 && put(over, ItemResource.of(Items.COAL), 1) == 0
        val reloaded = MicroStar.CODEC.parse(ops, save(over)).getOrThrow()
        check("a gap in an old 64-bit storage keeps the next item at its script index",
            reloaded.items.size() == 2 && reloaded.items.getResource(1) == ItemResource.of(STONE) &&
                reloaded.items.room == 1 && put(reloaded, ItemResource.of(Items.COAL), 1) == 0) { save(reloaded) }
        over.addStars(4)
        check("and nothing new goes in until there is room", noRoom && full && put(over, ItemResource.of(Items.COAL), 1) == 1) { counts(over) }
        // The item of a mod that is missing.
        val first = saved.getListOrEmpty("items").getCompoundOrEmpty(0)
        first.getCompoundOrEmpty("item").putString("id", "missing_mod:thing")
        val without = MicroStar.CODEC.parse(ops, saved).getOrThrow()
        check("what can't be read keeps its slot and isn't lost", without.items.used == loaded.items.used && without.items.slots[0].resource.isEmpty &&
            put(without, ItemResource.of(STONE), 1) == loaded.items.slots.count { it.isFree }.coerceAtMost(1) &&
            save(without).getListOrEmpty("items").getCompoundOrEmpty(0) == first) { save(without) }
        check("nor can it be removed", !without.items.free(0, ItemResource.EMPTY) && StarEntry.of(without.items.slots[0]).let { it.missing == "missing_mod:thing" && it.count == counts(loaded)[0] }) { StarEntry.of(without.items.slots[0]) }
        first.putLong("count", 0L)
        val none = MicroStar.CODEC.parse(ops, saved).getOrThrow()
        check("without any inside it can", none.items.slots[0].unknown != null && none.items.free(0, ItemResource.EMPTY) && none.items.slots[0].isFree)
        first.putLong("count", MAX_32 + 1)
        saved.getCompoundOrEmpty("settings").putString("limit", StarLimit.BITS_64.name)
        val much = MicroStar.CODEC.parse(ops, saved).getOrThrow()
        much.settings = much.settings.copy(limit = StarLimit.BITS_32)
        check("nor does the limit go below how much of it there is", much.settings.limit == StarLimit.BITS_64 && much.items.slots[0].unknown != null) { much.settings }
        olderFilters(::save) { MicroStar.CODEC.parse(ops, it).getOrThrow() }
    }

    /** Storages from when they had rules as a Storage Card has. */
    private fun olderFilters(save: (MicroStar) -> CompoundTag, load: (CompoundTag) -> MicroStar) {
        val stone = ItemResource.of(STONE)
        val dirt = ItemResource.of(Items.DIRT)
        val grass = ItemResource.of(GRASS)
        fun older(mode: String, vararg rules: String, data: String = "ANY", pull: String = "OFF"): MicroStar {
            val star = MicroStar(stars = 4, settings = StarSettings(autoAccept = true))
            put(star, dirt, 5)
            val tag = save(star)
            tag.put("settings", CompoundTag().also { settings ->
                settings.putString("filterMode", mode)
                settings.putString("filterNbt", data)
                settings.putString("pull", pull)
                settings.put("filterRules", ListTag().also { list -> rules.forEach { list.add(StringTag.valueOf(it)) } })
            })
            return load(tag)
        }
        val white = older("ALLOW", "minecraft:stone", "#c:ores", "minecraft:dirt", "mod:*", "\$not:minecraft:sand", "minecraft:grass_block", pull = "WHITELIST")
        check("an older whitelist becomes slots, behind what is inside", !white.settings.autoAccept && white.settings.pull && white.items.used == 3 &&
            listOf(dirt, stone, grass) == white.items.slots.take(3).map { it.resource } && counts(white) == listOf(5L)) { save(white) }
        check("and is saved as that", load(save(white)).let { it.settings == white.settings && it.items.slots.map { slot -> slot.resource } == white.items.slots.map { slot -> slot.resource } }) { save(white) }
        val all = older("DENY", pull = "WHITELIST")
        check("a blacklist without rules becomes auto accept", all.settings.autoAccept && !all.settings.pull && all.items.used == 1) { all.settings }
        val black = older("DENY", "minecraft:stone", pull = "CONTENTS")
        check("one with rules lets nothing new in", !black.settings.autoAccept && black.settings.pull && black.items.used == 1 && stone !in black.items) { black.settings }
        check("nor does one that only kept out data", !older("DENY", data = "NO_DATA").settings.autoAccept)
        val fluid = load(save(MicroStar(stars = 4)).also { tag ->
            tag.put("settings", CompoundTag().also { settings ->
                settings.putBoolean("fluids", true)
                settings.put("filterRules", ListTag().also { it.add(StringTag.valueOf("\$fluid:minecraft:water")) })
            })
        })
        check("a whitelist for fluids does too", fluid.settings.fluids && FluidResource.of(Fluids.WATER) in fluid.fluids && fluid.fluids.used == 1) { save(fluid) }
    }

    // ---- Reload ----

    private val kept = StarSettings(false, StarLimit.BITS_64, 5, DyeColor.WHITE, autoAccept = true, pull = true)

    fun leave(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build()
        SmokeScenarios.place(level, origin.north(), ModBlocks.PIPE.defaultBlockState())
        val corner = corner(origin)
        placeCube(level, corner)
        net.run(3)
        val star = star(level, corner)!!
        star.addStars(44)
        star.settings = kept
        MicroStars.changed(level, star)
        repeat(3) { put(star, ItemResource.of(GRASS), Int.MAX_VALUE) }
        put(star, ItemResource.of(named), 10)
        star.items.list(ItemResource.of(STONE))
        fill(level, corner, star.capacity)
        net.run(3)
        check("a storage is left for the reload", star.running && counted(net, GRASS) == 3 * MAX_32 + 10) { counts(star) }

        // Two at identical coordinates, with one moved to the Nether. Only its location should change on disk.
        val source = MicroStars.cube(corner.above(SIZE + 2))
        placeCube(level, source.first())
        net.run(2)
        val moving = star(level, source.first())!!
        moving.addStars(7)
        val nether = server.getLevel(Level.NETHER)!!
        paste(nether, cut(level, source), MicroStars.cube(corner))
        net.run(2)
        check("the other storage is left in the Nether", star(nether, corner) === moving && moving.corner == corner && star(level, corner) === star)
        moving.addStars(4)
    }

    fun reloaded(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.resume()
        val star = star(level, corner(origin))
        check("reload: the storage is there", star != null && star.corner == corner(origin) && star.items.size() == 3 && star.settings == kept) { star?.settings }
        check("reload: with everything in it", star != null && counts(star) == listOf(3 * MAX_32, 10L)) { star?.let(::counts) }
        check("reload: the empty slot is still for its item", star?.items?.slots?.get(2)?.resource == ItemResource.of(STONE))
        check("reload: it goes on running", net.runUntil(20) { star!!.running && counted(net, GRASS) == 3 * MAX_32 + 10 }) { "${star?.energy?.stored} FE, ${counted(net, GRASS)}" }
        // Blocks from an older version learn it on their first tick.
        net.run(1)
        val ids = MicroStars.cube(corner(origin)).map { (level.getBlockEntity(it) as MicroStarBlockEntity).starId }.distinct()
        check("reload: its blocks know which one it is", ids == listOf(star?.id)) { ids }
        val nether = server.getLevel(Level.NETHER)!!
        val moved = star(nether, corner(origin))
        check("reload: the moved storage kept later changes in its new dimension", moved != null && moved !== star &&
            moved.stars == 11 && moved.corner == corner(origin) && (nether.getBlockEntity(corner(origin)) as? MicroStarBlockEntity)?.starId == moved.id)
        check("reload: the moved storage only exists once", server.allLevels.sumOf { l -> MicroStars.of(l).all.count { it.id == moved?.id } } == 1)
    }
}
