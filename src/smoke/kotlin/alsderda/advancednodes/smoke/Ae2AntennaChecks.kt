package alsderda.advancednodes.smoke

import alsderda.advancednodes.antenna.AdvancedAntennaMenu
import alsderda.advancednodes.card.CraftingCardSettings
import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.smoke.LiveNetwork.Companion.LOG
import alsderda.advancednodes.smoke.LiveNetwork.Companion.PLANKS
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.smoke.SmokeScenarios.place
import appeng.api.config.Actionable
import appeng.api.features.GridLinkables
import appeng.api.features.IGridLinkableHandler
import appeng.api.implementations.blockentities.IWirelessAccessPoint
import appeng.api.networking.IGrid
import appeng.api.networking.IGridNode
import appeng.api.networking.IInWorldGridNodeHost
import appeng.api.networking.crafting.CalculationStrategy
import appeng.api.networking.crafting.CraftingSubmitErrorCode
import appeng.api.networking.crafting.ICraftingLink
import appeng.api.networking.crafting.ICraftingPlan
import appeng.api.networking.crafting.ICraftingRequester
import appeng.api.networking.security.IActionSource
import appeng.api.stacks.AEFluidKey
import appeng.api.stacks.AEItemKey
import appeng.api.stacks.AEKey
import appeng.api.stacks.GenericStack
import appeng.blockentity.misc.InterfaceBlockEntity
import appeng.blockentity.storage.DriveBlockEntity
import alsderda.advancednodes.star.MicroStars
import alsderda.advancednodes.star.StarSettings
import appeng.spatial.SpatialStorageHelper
import com.google.common.collect.ImmutableSet
import damien.nodeworks.block.entity.BroadcastAntennaBlockEntity
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.InstructionStorageBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.card.StorageCard
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.script.NetworkStorageHelper
import damien.nodeworks.script.RecipeIngredient
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.GlobalPos
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.Container
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.alchemy.PotionContents
import net.minecraft.world.item.alchemy.Potions
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.ChestBlock
import net.minecraft.world.level.block.state.properties.ChestType
import net.minecraft.world.level.material.Fluids
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.transfer.fluid.FluidResource

/**
 * The Advanced Broadcast Antenna through AE2's interfaces, with the calls Building Gadgets 2
 * and Logistics Networks make. Only loaded with AE2 (`-Pae2`).
 */
internal object Ae2AntennaChecks {
    private lateinit var net: LiveNetwork
    private lateinit var player: ServerPlayer

    fun run(network: LiveNetwork, asking: ServerPlayer, antenna: BroadcastAntennaBlockEntity) {
        net = network
        player = asking
        val be = net.level.getBlockEntity(antenna.blockPos)
        val point = be as IWirelessAccessPoint
        val grid = point.grid
        check("ae2: the antenna is an active access point", point.isActive && grid != null && point.location.pos == antenna.blockPos)
        val node = (be as IInWorldGridNodeHost).getGridNode(null)
        check("ae2: its node is active and keeps its grid", node != null && node.isActive && node.grid === grid && point.grid === grid && node.level === net.level)
        check("ae2: no side takes a cable", Direction.entries.all { be.getGridNode(it) == null })
        links(antenna)
        items(grid!!)
        me(grid)
        fluids(grid)
        star(grid)
        crafting(grid, node!!)
        limits(grid, point, antenna)
    }

    // ---- Linking -------------------------------------------------------------

    /** Keeps an older link like Logistics Networks' wrench does. */
    private object Handler : IGridLinkableHandler {
        var at: GlobalPos? = null
        override fun canLink(stack: ItemStack) = stack.item === Items.SPYGLASS
        override fun link(stack: ItemStack, pos: GlobalPos) {
            if (at == null) at = pos
        }
        override fun unlink(stack: ItemStack) {
            at = null
        }
    }

    private fun links(antenna: BroadcastAntennaBlockEntity) {
        GridLinkables.register(Items.SPYGLASS, Handler)
        Handler.at = GlobalPos.of(net.level.dimension(), net.origin.above(50))
        player.inventory.clearContent()
        player.inventory.setItem(9, ItemStack(Items.SPYGLASS))
        val terminal = BuiltInRegistries.ITEM.getValue(Identifier.parse("ae2:wireless_terminal"))
        player.inventory.setItem(10, ItemStack(terminal))
        val menu = AdvancedAntennaMenu.createServer(92, player.inventory, antenna)
        menu.quickMoveStack(player, AdvancedAntennaMenu.UPGRADE + 2)
        check("ae2: AE2's own terminal is refused", terminal !== Items.AIR && antenna.getItem(0).isEmpty && player.inventory.getItem(10).item === terminal)
        menu.quickMoveStack(player, AdvancedAntennaMenu.UPGRADE + 1)
        check("ae2: an item is linked, over its older link", antenna.getItem(0).item === Items.SPYGLASS && Handler.at == GlobalPos.of(net.level.dimension(), antenna.blockPos)) { Handler.at }
        menu.removed(player)
        check("ae2: it stays in the slot like a crystal", antenna.getItem(0).item === Items.SPYGLASS)
        menu.quickMoveStack(player, AdvancedAntennaMenu.CRYSTAL)
        check("ae2: it can be taken out", antenna.getItem(0).isEmpty && player.inventory.countItem(Items.SPYGLASS) == 1)
        player.inventory.clearContent()
    }

    // ---- Storage -------------------------------------------------------------

    private val source get() = IActionSource.ofPlayer(player)
    private fun IGrid.extract(what: AEKey, n: Long, mode: Actionable = Actionable.MODULATE) = storageService.inventory.extract(what, n, mode, source)
    private fun IGrid.insert(what: AEKey, n: Long, mode: Actionable = Actionable.MODULATE) = storageService.inventory.insert(what, n, mode, source)
    private fun IGrid.stored(what: AEKey) = storageService.inventory.availableStacks.get(what)

    private fun items(grid: IGrid) {
        val stone = AEItemKey.of(Items.STONE)
        val named = ItemStack(Items.STONE, 5).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("other")) }
        val other = AEItemKey.of(named)!!
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.STONE, 64))
        net.storage.setItem(1, ItemStack(Items.STONE, 36))
        net.storage.setItem(2, named)
        net.recount()
        check("ae2: storage is listed, each variant apart", grid.stored(stone) == 100L && grid.stored(other) == 5L)
        check("ae2: a simulated extract takes nothing", grid.extract(stone, 70, Actionable.SIMULATE) == 70L && net.storage.count(Items.STONE) == 105)
        check("ae2: more than there is gives what there is", grid.extract(stone, 500, Actionable.SIMULATE) == 100L)
        check("ae2: an extract takes exactly that", grid.extract(stone, 70) == 70L && net.storage.count(Items.STONE) == 35 && grid.stored(stone) == 30L) { net.storage.count(Items.STONE) }
        check("ae2: the other variant is untouched", net.storage.getItem(2).count == 5 && grid.extract(other, 9) == 5L)

        check("ae2: a simulated insert adds nothing", grid.insert(stone, 200, Actionable.SIMULATE) == 200L && net.storage.count(Items.STONE) == 30)
        check("ae2: an insert larger than a stack fits", grid.insert(stone, 200) == 200L && net.storage.count(Items.STONE) == 230 && grid.stored(stone) == 230L) { net.storage.count(Items.STONE) }
        val room = 27L * 64 - 230
        check("ae2: an insert stops where storage is full", grid.insert(stone, 5000, Actionable.SIMULATE) == room && grid.insert(stone, 5000) == room &&
            net.storage.count(Items.STONE) == 27 * 64) { net.storage.count(Items.STONE) }
        net.storage.clearContent()

        // From below, a furnace shows its fuel but only gives out its result.
        val barrel = net.level.getBlockState(net.storagePos)
        place(net.level, net.storagePos, Blocks.FURNACE.defaultBlockState())
        net.storage.setItem(1, ItemStack(Items.COAL, 10))
        net.storage.setItem(2, ItemStack(Items.IRON_INGOT, 5))
        val coal = AEItemKey.of(Items.COAL)
        val iron = AEItemKey.of(Items.IRON_INGOT)
        check("ae2: what a storage won't give out isn't promised", grid.extract(coal, 4, Actionable.SIMULATE) == 0L && grid.extract(coal, 4) == 0L && net.storage.count(Items.COAL) == 10) {
            grid.extract(coal, 4, Actionable.SIMULATE)
        }
        check("ae2: what it does give out is", grid.extract(iron, 9, Actionable.SIMULATE) == 5L && grid.extract(iron, 9) == 5L)
        net.storage.clearContent()
        net.level.removeBlock(net.storagePos, false)

        // Both halves of a double chest with a Storage Card each are still one chest.
        net.doubleChest()
        check("ae2: a double chest has two Storage Cards", NetworkDiscovery.discoverNetwork(net.level, net.origin).storageCards.size == 2 &&
            net.level.getBlockState(net.storagePos).getValue(ChestBlock.TYPE) == ChestType.LEFT) {
            "${NetworkDiscovery.discoverNetwork(net.level, net.origin).storageCards.map { it.capability }}, ${net.level.getBlockState(net.storagePos)}"
        }
        net.storage.setItem(0, ItemStack(Items.STONE, 10))
        net.recount()
        check("ae2: it is listed once", grid.stored(stone) == 10L) { grid.stored(stone) }
        check("ae2: it promises what it has", grid.extract(stone, 64, Actionable.SIMULATE) == 10L) { grid.extract(stone, 64, Actionable.SIMULATE) }
        val got = grid.extract(stone, 64)
        check("ae2: and gives no more", got == 10L && net.storage.count(Items.STONE) == 0) { got }
        val space = grid.insert(stone, 5000, Actionable.SIMULATE)
        check("ae2: its room counts once", space == 54L * 64 && grid.insert(stone, 5000) == space) { space }
        net.storage.clearContent()
        net.singleBarrel()
    }

    /** Two ME Interfaces of one ME network as Nodeworks storage. */
    private fun me(grid: IGrid) {
        fun block(id: String) = BuiltInRegistries.BLOCK.getValue(Identifier.parse("ae2:$id")).defaultBlockState()
        fun item(id: String) = ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("ae2:$id")))
        val barrel = net.level.getBlockState(net.storagePos)
        net.level.removeBlock(net.storagePos, false)
        val second = net.origin.east().south()
        val placed = listOf(second to ModBlocks.NODE.defaultBlockState(), net.storagePos to block("interface"), second.above() to block("interface"),
            net.storagePos.above() to block("drive"), second.above(2) to block("creative_energy_cell"))
        for ((at, state) in placed) place(net.level, at, state)
        (net.level.getBlockEntity(second) as NodeBlockEntity).setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))
        val drive = (net.level.getBlockEntity(net.storagePos.above()) as DriveBlockEntity).internalInventory
        drive.setItemDirect(0, item("item_storage_cell_1k"))
        drive.setItemDirect(1, item("fluid_storage_cell_1k"))
        NodeConnectionHelper.propagateNetworkId(net.level, net.origin)
        net.run(100)
        val stone = AEItemKey.of(Items.STONE)
        val dirt = AEItemKey.of(Items.DIRT)
        val lava = AEFluidKey.of(Fluids.LAVA)
        check("ae2: an ME network is on the network", NetworkDiscovery.discoverNetwork(net.level, net.origin).storageCards.size == 2 && grid.insert(stone, 100) == 100L)
        check("ae2: what came in this tick is promised as far as it is given", grid.extract(stone, 500, Actionable.SIMULATE) <= grid.extract(stone, 500).also { grid.insert(stone, it) })
        net.run(5)
        check("ae2: an ME network is listed once", grid.stored(stone) == 100L) { grid.stored(stone) }
        check("ae2: it promises what it has", grid.extract(stone, 500, Actionable.SIMULATE) == 100L && grid.extract(stone, 500) == 100L)
        for ((name, key) in listOf("items" to dirt, "fluids" to lava)) {
            val room = grid.insert(key, 100_000_000, Actionable.SIMULATE)
            val put = grid.insert(key, 100_000_000)
            check("ae2: an ME network's room for $name counts once", room > 0 && put == room) { "$room promised, $put taken" }
            net.run(5)
            check("ae2: its $name come out again", grid.stored(key) == put && grid.extract(key, 100_000_000, Actionable.SIMULATE) == put && grid.extract(key, 100_000_000) == put) { grid.stored(key) }
        }
        // A cauldron takes and gives a bucket at once or nothing, the ME network whatever there is.
        val cauldron = net.origin.east().below()
        val node = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        place(net.level, cauldron, Blocks.CAULDRON.defaultBlockState())
        node.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD).also { StorageCard.setPriority(it, 5) })
        node.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        net.run(5)
        val all = grid.insert(lava, 100_000_000, Actionable.SIMULATE)
        grid.insert(lava, all - 500)
        net.level.setBlockAndUpdate(cauldron, Blocks.CAULDRON.defaultBlockState())
        net.run(5)
        val fits = grid.insert(lava, 1000, Actionable.SIMULATE)
        val put = grid.insert(lava, 1000)
        check("ae2: a cauldron and the last of an ME network's room take what was promised", fits == 1000L && put == fits) { "$fits promised, $put taken" }
        net.level.setBlockAndUpdate(cauldron, Blocks.CAULDRON.defaultBlockState())
        net.run(5)
        grid.extract(lava, 100_000_000)
        grid.insert(lava, 500)
        net.level.setBlockAndUpdate(cauldron, Blocks.LAVA_CAULDRON.defaultBlockState())
        net.run(5)
        val there = grid.extract(lava, 1000, Actionable.SIMULATE)
        val out = grid.extract(lava, 1000)
        check("ae2: a cauldron and a little in an ME network give what was promised", there == 1000L && out == there) { "$there promised, $out given" }

        net.level.removeBlock(cauldron, false)
        val whole = TestInventories.place(net.level, cauldron, TestInventories.Inventory(wholeStacks = true))
        whole.put(0, Items.STONE, 64)
        check("ae2: ten stone go to the ME network", grid.insert(stone, 10) == 10L && whole.count(Items.STONE) == 64)
        net.run(5)
        val promised = grid.extract(stone, 64, Actionable.SIMULATE)
        val delivered = grid.extract(stone, 64)
        check("ae2: an ME network and a whole stack give what was promised", promised == 64L && delivered == promised && whole.count(Items.STONE) == 0) {
            "$promised promised, $delivered given, ${whole.count(Items.STONE)} left in whole stack"
        }
        check("ae2: the ten stone are still in the ME network", grid.extract(stone, 64) == 10L)
        node.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        node.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))
        net.level.removeBlock(cauldron, false)
        net.run(5)
        grid.extract(lava, 100_000_000)
        // One with a stock of its own shows only that, the other still the whole network.
        grid.insert(dirt, 64)
        grid.insert(stone, 10)
        (net.level.getBlockEntity(second.above()) as InterfaceBlockEntity).config.setStack(0, GenericStack(dirt, 20))
        net.run(100)
        check("ae2: an Interface's own stock is listed beside the network", grid.stored(dirt) == 64L && grid.stored(stone) == 10L) { "${grid.stored(dirt)} dirt, ${grid.stored(stone)} stone" }
        val sure = grid.extract(dirt, 64, Actionable.SIMULATE)
        val got = grid.extract(dirt, 64)
        check("ae2: no more is promised than both give", sure in 1..got) { "$sure promised, $got given" }
        drive.setItemDirect(0, ItemStack.EMPTY)
        drive.setItemDirect(1, ItemStack.EMPTY)
        for ((at, _) in placed.reversed()) net.level.removeBlock(at, false)
        place(net.level, net.storagePos, barrel)
        net.run(5)
    }

    private fun fluids(grid: IGrid) {
        val node = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        val tank = net.origin.east().below()
        place(net.level, tank, Blocks.CAULDRON.defaultBlockState())
        node.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        val lava = AEFluidKey.of(Fluids.LAVA)
        check("ae2: a fluid fits in", grid.insert(lava, 1000, Actionable.SIMULATE) == 1000L && net.level.getBlockState(tank).block === Blocks.CAULDRON &&
            grid.insert(lava, 1000) == 1000L && net.level.getBlockState(tank).block === Blocks.LAVA_CAULDRON)
        check("ae2: the fluid is listed", grid.stored(lava) == 1000L) { grid.stored(lava) }
        check("ae2: the fluid comes out", grid.extract(lava, 1000, Actionable.SIMULATE) == 1000L && grid.stored(lava) == 1000L &&
            grid.extract(lava, 1000) == 1000L && net.level.getBlockState(tank).block === Blocks.CAULDRON)
        node.setStack(Direction.DOWN, 0, FluidChecks.storageCard("\$fluid:minecraft:water"))
        net.run(2)
        check("ae2: a Storage Card's rules keep a fluid out", grid.insert(lava, 1000, Actionable.SIMULATE) == 0L && grid.insert(lava, 1000) == 0L &&
            net.level.getBlockState(tank).block === Blocks.CAULDRON)
        node.setStack(Direction.DOWN, 1, FluidChecks.storageCard("\$fluid:minecraft:lava"))
        net.run(2)
        check("ae2: a second card on the block can still let it in", grid.insert(lava, 1000, Actionable.SIMULATE) == 1000L && grid.insert(lava, 1000) == 1000L)
        node.setStack(Direction.DOWN, 1, ItemStack.EMPTY)
        val second = net.origin.east().north()
        with(TestTanks) { place(net.level, tank).put(0, Fluids.LAVA, 5000) }
        TestTanks.extend(net.level, tank, second)
        for (side in listOf(Direction.DOWN, Direction.NORTH)) node.setStack(side, 0, ItemStack(ModItems.STORAGE_CARD))
        net.run(2)
        check("ae2: a tank of two blocks is listed once", grid.stored(lava) == 5000L) { grid.stored(lava) }
        check("ae2: and all of it comes out", grid.extract(lava, 9000, Actionable.SIMULATE) == 5000L && grid.extract(lava, 9000) == 5000L && grid.stored(lava) == 0L) { grid.stored(lava) }
        for (side in listOf(Direction.DOWN, Direction.NORTH)) node.setStack(side, 0, ItemStack.EMPTY)
        net.level.removeBlock(second, false)
        sides(grid, node, tank)
        net.level.removeBlock(tank, false)
    }

    /** A Micro Star Storage has no tank other mods can see, only the network does. */
    private fun star(grid: IGrid) {
        val level = net.level
        val pipe = net.origin.north()
        val cube = MicroStars.cube(net.origin.offset(0, 0, -5))
        check("ae2: there is room for a storage", (cube + pipe).all { level.getBlockState(it).isAir })
        place(level, pipe, ModBlocks.PIPE.defaultBlockState())
        for (pos in cube) place(level, pos, AnBlocks.MICRO_STAR_STORAGE.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        net.run(3)
        val star = MicroStars.of(level).at(cube[0])!!
        star.settings = StarSettings(fluids = true, autoAccept = true)
        star.energy.stored = star.capacity
        MicroStars.changed(level, star)
        net.run(2)
        val water = AEFluidKey.of(Fluids.WATER)
        check("ae2: a fluid fits in a Micro Star Storage", grid.insert(water, 3000, Actionable.SIMULATE) == 3000L && star.fluids.used == 0 && grid.insert(water, 3000) == 3000L && star.fluids.largest?.count == 3000L)
        net.run(1)
        check("ae2: it is listed", grid.stored(water) == 3000L) { grid.stored(water) }
        check("ae2: and comes out", grid.extract(water, 5000, Actionable.SIMULATE) == 3000L && grid.extract(water, 1000) == 1000L && star.fluids.largest?.count == 2000L) { star.fluids.largest?.count }

        // Into the Nether and back, as spatial storage moves it.
        val nether = level.server.getLevel(Level.NETHER)!!
        val there = BlockPos(36, 100, 36)
        val size = MicroStars.SIZE - 1
        fun swap() = SpatialStorageHelper.getInstance().swapRegions(level, cube[0].x, cube[0].y, cube[0].z, nether, there.x, there.y, there.z, size, size, size)
        swap()
        net.run(2)
        check("ae2: a storage in a chunk that doesn't tick isn't abandoned", star !in MicroStars.of(level).abandoned() &&
            MicroStars.of(nether).at(there) === star)
        check("ae2: spatial storage takes it along with everything in it", star.corner == there && MicroStars.of(nether).at(there) === star && star.fluids.largest?.count == 2000L) { star.corner }
        for (pos in cube) place(level, pos, AnBlocks.MICRO_STAR_STORAGE.defaultBlockState())
        net.run(2)
        val other = MicroStars.of(level).at(cube[0])!!
        other.addStars(9)
        swap()
        net.run(3)
        check("ae2: and brings it back", star.corner == cube[0] && MicroStars.of(level).at(cube[0]) === star && grid.stored(water) == 2000L) { "${star.corner}, ${grid.stored(water)}" }
        check("ae2: the second storage went the other way", MicroStars.of(nether).at(there) === other && other.corner == there && other.stars == 9)
        for (pos in MicroStars.cube(there)) nether.removeBlock(pos, false)
        for (pos in cube + pipe) level.removeBlock(pos, false)
        net.run(2)
    }

    /** A machine that shows other items and fluids on its top than on its side. */
    private fun sides(grid: IGrid, node: NodeBlockEntity, machine: BlockPos) {
        val beside = machine.north()
        val above = beside.above()
        for (pos in listOf(beside, above)) place(net.level, pos, ModBlocks.NODE.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(net.level, net.origin)
        node.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        (net.level.getBlockEntity(beside) as NodeBlockEntity).setStack(Direction.SOUTH, 0, ItemStack(ModItems.STORAGE_CARD))

        place(net.level, machine, Blocks.FURNACE.defaultBlockState())
        val inside = net.level.getBlockEntity(machine) as Container
        inside.setItem(0, ItemStack(Items.EMERALD, 3))
        inside.setItem(1, ItemStack(Items.COAL, 8))
        net.run(2)
        net.recount()
        for ((item, n) in listOf(Items.EMERALD to 3L, Items.COAL to 8L)) {
            val key = AEItemKey.of(item)
            check("ae2: $item in one side of a furnace is listed and comes out", grid.stored(key) == n && grid.extract(key, 64, Actionable.SIMULATE) == n && grid.extract(key, 64) == n) {
                "${grid.stored(key)} listed, ${inside.countItem(item)} left"
            }
        }
        inside.clearContent()

        with(TestTanks) {
            place(net.level, machine, TestTanks.MACHINE).put(0, Fluids.LAVA, 700)
            sides[machine to Direction.NORTH] = TestTanks.Tank().also {
                it.put(0, Fluids.LAVA, 700)
                it.put(1, Fluids.WATER, 300)
            }
        }
        net.run(2)
        net.recount()
        val lava = AEFluidKey.of(Fluids.LAVA)
        val water = AEFluidKey.of(Fluids.WATER)
        check("ae2: fluids on two sides of a machine are listed once", grid.stored(lava) == 700L && grid.stored(water) == 300L) { "${grid.stored(lava)} lava, ${grid.stored(water)} water" }
        check("ae2: a fluid only the second side shows comes out", grid.extract(water, 300, Actionable.SIMULATE) == 300L && grid.extract(water, 300) == 300L)
        val network = NetworkDiscovery.discoverNetwork(net.level, net.origin)
        fun amount(fluid: net.minecraft.world.level.material.Fluid) = NetworkStorageHelper.amountOf(net.level, network, FluidRules.resource(fluid))
        TestTanks.sides.getValue(machine to Direction.NORTH).set(1, FluidResource.of(Fluids.WATER), 300)
        check("a craft counts them the same", amount(Fluids.LAVA) == 700L && amount(Fluids.WATER) == 300L) { "${amount(Fluids.LAVA)} lava, ${amount(Fluids.WATER)} water" }
        TestTanks.sides.remove(machine to Direction.NORTH)

        node.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        for (pos in listOf(above, beside)) net.level.removeBlock(pos, false)
        net.run(2)
    }

    // ---- Crafting ------------------------------------------------------------

    private class Asker(val node: IGridNode, val room: Long = Long.MAX_VALUE) : ICraftingRequester {
        var got = 0L
        var told = 0
        override fun getActionableNode(): IGridNode = node
        override fun getRequestedJobs(): ImmutableSet<ICraftingLink> = ImmutableSet.of()
        override fun insertCraftedItems(link: ICraftingLink, what: AEKey, amount: Long, mode: Actionable): Long {
            val takes = minOf(amount, room - got)
            if (mode == Actionable.MODULATE) got += takes
            return takes
        }
        override fun jobStateChange(link: ICraftingLink) {
            told++
        }
    }

    private fun plan(grid: IGrid, what: AEKey, n: Long): ICraftingPlan =
        grid.craftingService.beginCraftingCalculation(net.level, { source }, what, n, CalculationStrategy.REPORT_MISSING_ITEMS).get()

    private fun submit(grid: IGrid, plan: ICraftingPlan, asker: ICraftingRequester?) = grid.craftingService.submitJob(plan, asker, null, false, source)

    private fun cpus() = NetworkDiscovery.discoverNetwork(net.level, net.origin).cpus.map { net.level.getBlockEntity(it.pos) as CraftingCoreBlockEntity }
    private fun idle() = cpus().all { it.scheduler.isIdle && !it.isCrafting && it.bufferUsed == 0L }

    private fun crafting(grid: IGrid, node: IGridNode) {
        val sets = net.origin.south()
        place(net.level, sets, ModBlocks.PROCESSING_STORAGE.defaultBlockState())
        (net.level.getBlockEntity(sets) as ProcessingStorageBlockEntity).setItem(0, SmokeScenarios.recipe(net.level, ModItems.PROCESSING_SET, Items.RAW_IRON, Items.IRON_INGOT))
        NodeConnectionHelper.propagateNetworkId(net.level, net.origin)
        net.storage.setItem(0, ItemStack(Items.RAW_IRON, 64))
        net.run(30)
        val ingot = AEItemKey.of(Items.IRON_INGOT)
        val bars = ItemStack(ModItems.INSTRUCTION_SET)
        InstructionSet.setRecipe(bars, List(6) { "minecraft:iron_ingot" } + List(3) { "" }, "minecraft:iron_bars", outputCount = 16)
        val instructions = net.level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity
        instructions.setItem(1, bars)
        net.run(30)
        val unhandled = plan(grid, AEItemKey.of(Items.IRON_BARS), 16)
        check("ae2: what has a recipe but no handler counts as missing", !grid.craftingService.isCraftable(ingot) && unhandled.simulation() && (unhandled.missingItems().get(ingot) ?: 0L) > 0L) { "${unhandled.missingItems()}" }
        instructions.setItem(1, ItemStack.EMPTY)
        net.storage.clearContent()
        net.level.removeBlock(sets, false)
        net.run(30)
        check("ae2: the CPU is ready", net.runUntil(100) { cpus().singleOrNull()?.isFormed == true })
        val planks = AEItemKey.of(PLANKS)
        val crafting = grid.craftingService
        check("ae2: the network's recipes are craftable", crafting.isCraftable(planks) && !crafting.isCraftable(AEItemKey.of(LOG)) &&
            planks in crafting.getCraftables(AEItemKey.filter()))

        net.storage.setItem(0, ItemStack(LOG, 1))
        val short = plan(grid, planks, 8)
        check("ae2: missing ingredients are named", short.simulation() && short.missingItems().get(AEItemKey.of(LOG)) == 1L) { short.missingItems().keySet() }
        check("ae2: such a plan is not started", !submit(grid, short, Asker(node)).successful())

        net.storage.setItem(0, ItemStack(LOG, 10))
        val good = plan(grid, planks, 6)
        val asker = Asker(node)
        val result = submit(grid, good, asker)
        check("ae2: a craft starts", !good.simulation() && result.successful() && result.link() != null) { result.errorCode() }
        val busy = submit(grid, good, Asker(node))
        check("ae2: a second one hears that the CPU is busy", busy.errorCode() == CraftingSubmitErrorCode.CPU_BUSY) { busy.errorCode() }
        val link = result.link()!!
        check("ae2: the craft finishes", net.runUntil(4000) { link.isDone || link.isCanceled } && link.isDone && !link.isCanceled && asker.told == 1)
        check("ae2: the asker gets what it asked for, storage the rest", asker.got == 6L && net.storage.count(PLANKS) == 2 && net.storage.count(LOG) == 8 && idle()) {
            "${asker.got} given, ${net.storage.count(PLANKS)} planks, ${net.storage.count(LOG)} logs"
        }

        val full = Asker(node, room = 1)
        val partly = submit(grid, plan(grid, planks, 4), full).link()!!
        check("ae2: what the asker has no room for goes to storage", net.runUntil(4000) { partly.isDone } && full.got == 1L && net.storage.count(PLANKS) == 5 && idle()) { net.storage.count(PLANKS) }

        val stopped = Asker(node)
        val cancelled = submit(grid, plan(grid, planks, 4), stopped).link()!!
        cancelled.cancel()
        check("ae2: a cancelled craft gives its ingredients back", cancelled.isCanceled && !cancelled.isDone && idle() && net.storage.count(LOG) == 7 && stopped.got == 0L) { net.storage.count(LOG) }

        fluidCrafting(grid, node)

        val lost = Asker(node)
        val orphan = submit(grid, plan(grid, planks, 4), lost).link()!!
        val cpu = cpus().single().blockPos
        net.level.destroyBlock(cpu, false)
        check("ae2: a craft on a broken CPU counts as cancelled", orphan.isCanceled && !orphan.isDone)
        net.run(2)
        val none = submit(grid, plan(grid, planks, 4), Asker(node))
        check("ae2: without a CPU that is the reason", none.errorCode() == CraftingSubmitErrorCode.NO_CPU_FOUND) { none.errorCode() }
        place(net.level, cpu, ModBlocks.CRAFTING_CORE.defaultBlockState())
        net.run(40)
        net.storage.clearContent()
    }

    /** A Crafting Card whose machine turns water into lava, asked for by an AE2 device. */
    private fun fluidCrafting(grid: IGrid, node: IGridNode) = with(TestTanks) {
        val sets = net.origin.south()
        place(net.level, sets, ModBlocks.PROCESSING_STORAGE.defaultBlockState())
        fun fluid(fluid: net.minecraft.world.level.material.Fluid, amount: Int) = RecipeIngredient.of(FluidRules.resource(fluid), amount)
        val set = ItemStack(ModItems.PROCESSING_SET)
        ProcessingSet.setRecipe(set, "", listOf(fluid(Fluids.WATER, 1000)), listOf(fluid(Fluids.LAVA, 500)), 0, registryAccess = net.level.registryAccess())
        (net.level.getBlockEntity(sets) as ProcessingStorageBlockEntity).setItem(0, set)
        val tankPos = net.origin.east().below()
        val tank = place(net.level, tankPos)
        val wall = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        val before = wall.getStack(Direction.DOWN, 0).copy()
        wall.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        val target = net.level.getBlockState(net.targetPos)
        val machine = place(net.level, net.targetPos)
        val card = net.node.getStack(Direction.UP, 0).copy()
        net.node.setStack(Direction.UP, 0, ItemStack(AnItems.CRAFTING_CARD).also { CraftingCardSettings.set(it, CraftingCardSettings(listOf(ProcessingSet.computeRecipeId(set, net.level.registryAccess())))) })
        NodeConnectionHelper.propagateNetworkId(net.level, net.origin)
        tank.put(0, Fluids.WATER, 5000)
        net.run(40)
        val lava = AEFluidKey.of(Fluids.LAVA)
        check("ae2: a fluid with a recipe is craftable", grid.craftingService.isCraftable(lava) && !grid.craftingService.isCraftable(AEFluidKey.of(Fluids.WATER)))
        val good = plan(grid, lava, 700)
        check("ae2: the plan names the fluid it uses", !good.simulation() && good.usedItems().get(AEFluidKey.of(Fluids.WATER)) == 2000L) { "${good.usedItems()} ${good.missingItems()}" }
        val asker = Asker(node)
        val link = submit(grid, good, asker).link()
        check("ae2: the machine gets the fluid", net.runUntil(4000) { machine.count(Fluids.WATER) == 2000 }) { machine.count(Fluids.WATER) }
        machine.empty()
        machine.put(0, Fluids.LAVA, 1000)
        check("ae2: the asker gets its fluid, storage the rest", net.runUntil(4000) { link?.isDone == true } && asker.got == 700L && net.runUntil(100) { tank.count(Fluids.LAVA) == 300 }) { "${asker.got}, ${tank.count(Fluids.LAVA)}" }
        net.runUntil(400) { idle() }

        val swift = FluidStack(Fluids.WATER, 1, DataComponentPatch.builder()
            .set(DataComponents.POTION_CONTENTS, PotionContents(Potions.SWIFTNESS)).build())
        val potion = AEFluidKey.of(swift)!!
        tank.empty()
        tank.put(0, Fluids.WATER, 3000)
        check("ae2: a fluid with data goes in as itself", grid.insert(potion, 2000) == 2000L && tank.getResource(1) == FluidResource.of(swift) && tank.getAmountAsInt(1) == 2000)
        check("ae2: and is listed apart", grid.stored(potion) == 2000L && grid.stored(AEFluidKey.of(Fluids.WATER)) == 3000L) { "${grid.stored(potion)} ${grid.stored(AEFluidKey.of(Fluids.WATER))}" }
        check("ae2: and comes out", grid.extract(potion, 1500) == 1500L && tank.getAmountAsInt(1) == 500 && tank.getAmountAsInt(0) == 3000)
        tank.empty()
        net.node.setStack(Direction.UP, 0, card)
        wall.setStack(Direction.DOWN, 0, before)
        net.level.removeBlock(tankPos, false)
        net.level.removeBlock(sets, false)
        net.level.setBlockAndUpdate(net.targetPos, target)
        net.run(30)
    }

    // ---- Limits --------------------------------------------------------------

    private fun limits(grid: IGrid, point: IWirelessAccessPoint, antenna: BroadcastAntennaBlockEntity) {
        val logs = AEItemKey.of(LOG)
        net.storage.setItem(0, ItemStack(LOG, 10))
        val home = player.position()
        val near = plan(grid, AEItemKey.of(PLANKS), 4)
        player.setPos(home.x + 500, home.y, home.z)
        check("ae2: out of range nothing moves", grid.extract(logs, 5) == 0L && grid.insert(logs, 5) == 0L && net.storage.count(LOG) == 10)
        check("ae2: out of range nothing is crafted", plan(grid, AEItemKey.of(PLANKS), 4).simulation() && !submit(grid, near, null).successful())
        antenna.setItem(1, ItemStack(ModItems.DIMENSION_RANGE_UPGRADE))
        check("ae2: a range upgrade lets it", grid.extract(logs, 5) == 5L && net.storage.count(LOG) == 5)
        antenna.setItem(1, ItemStack.EMPTY)
        player.setPos(home)

        val controller = net.level.getBlockState(net.origin)
        net.level.removeBlock(net.origin, false)
        check("ae2: without a network the access point is off", !point.isActive && point.grid == null && point.actionableNode?.isActive == false && grid.extract(logs, 1) == 0L)
        place(net.level, net.origin, controller)
        net.storage.clearContent()
    }
}
