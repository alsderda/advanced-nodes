package alsderda.advancednodes.smoke

import alsderda.advancednodes.antenna.AntennaLinks
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.tool.CardPanel
import alsderda.advancednodes.tool.FreeTool
import alsderda.advancednodes.tool.InstantBuilding
import alsderda.advancednodes.tool.NetworkTool
import alsderda.advancednodes.tool.ToolBuilding
import alsderda.advancednodes.tool.ToolMenu
import alsderda.advancednodes.tool.ToolNetwork
import alsderda.advancednodes.tool.ToolOpenData
import alsderda.advancednodes.tool.ToolOrders
import alsderda.advancednodes.tool.ToolSettings
import damien.nodeworks.block.entity.InstructionStorageBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.NodeSideScreenHandler
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.GlobalPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtOps
import net.minecraft.nbt.StringTag
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.ContainerLevelAccess
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.Items
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.item.component.ItemContainerContents
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.RecipeType
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.SnowLayerBlock
import net.minecraft.world.level.block.entity.BarrelBlockEntity
import net.minecraft.world.phys.BlockHitResult
import net.neoforged.neoforge.common.util.FakePlayerFactory

/** The Advanced Network Tool and the Advanced Building Tool: linking, building, ordering and the card panel. */
internal object ToolChecks {
    private val PIPE = ItemStackTemplate(ModBlocks.PIPE.asItem())
    private val IO_CARD = ItemStackTemplate(ModItems.IO_CARD)

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build()
        val antenna = net.freePos
        SmokeScenarios.place(level, antenna, AnBlocks.ADVANCED_BROADCAST_ANTENNA.defaultBlockState())
        AnBlocks.ADVANCED_BROADCAST_ANTENNA.setPlacedBy(level, antenna, level.getBlockState(antenna), null, ItemStack(AnBlocks.ADVANCED_BROADCAST_ANTENNA))
        val player = FakePlayerFactory.getMinecraft(level)
        player.setGameMode(GameType.SURVIVAL)
        player.inventory.clearContent()
        player.setPos(origin.x + 2.5, origin.y + 1.0, origin.z - 3.0)
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack(AnItems.ADVANCED_NETWORK_TOOL))

        linking(player, level, antenna)
        check("a new network tool starts empty", !click(player, origin.below(), Direction.UP).consumesAction() &&
            (AnItems.ADVANCED_NETWORK_TOOL as NetworkTool).options(ToolSettings.of(player.mainHandItem)).isEmpty())
        ToolSettings.set(player.mainHandItem, ToolSettings.of(player.mainHandItem).copy(slots = mapOf(0 to PIPE, 1 to ItemStackTemplate(ModBlocks.NODE.asItem()))))
        building(net, player)
        ordering(net, player)
        cards(net, player)
        settings(player)
        freeTool(net, player)
        instant(net, player)
        pickup(net, player)

        player.setShiftKeyDown(false)
        player.containerMenu = player.inventoryMenu
        player.inventory.clearContent()
        for (x in 0..6) for (y in 3 downTo -1) level.removeBlock(origin.offset(x, y, -2), false)
        level.destroyBlock(antenna, false)
        net.clear()
    }

    private fun linking(player: ServerPlayer, level: ServerLevel, antenna: BlockPos) {
        check("a new tool has no network", ToolNetwork.find(player, player.mainHandItem) == (null to "unlinked"))
        player.setShiftKeyDown(true)
        click(player, antenna.above(2), Direction.NORTH)
        check("sneaking on any part of the antenna links the tool", ToolSettings.of(player.mainHandItem).antenna == GlobalPos.of(level.dimension(), antenna))
        check("the linked tool finds the network", ToolNetwork.find(player, player.mainHandItem).first != null)
        player.setShiftKeyDown(false)
        val other = ItemStack(AnItems.ADVANCED_NETWORK_TOOL)
        AntennaLinks.link(other, GlobalPos.of(level.dimension(), antenna))
        check("the antenna's slot takes and links the tool", AntennaLinks.canLink(other) && ToolSettings.of(other).antenna?.pos == antenna)
        val home = player.position()
        player.setPos(home.x + 1000, home.y, home.z)
        check("out of range it says so", ToolNetwork.find(player, player.mainHandItem).second == "too_far")
        player.setPos(home)
    }

    private fun building(net: LiveNetwork, player: ServerPlayer) {
        val level = net.level
        val floor = net.origin.offset(0, 0, -2)
        SmokeScenarios.place(level, floor, Blocks.STONE.defaultBlockState())
        net.storage.setItem(0, ItemStack(ModBlocks.PIPE.asItem(), 3))
        net.storage.setItem(1, ItemStack(ModBlocks.NODE.asItem(), 1))
        net.recount()
        ToolBuilding.select(player, PIPE)
        val placed = click(player, floor, Direction.UP)
        check("the tool places a block from the network", placed.consumesAction() && level.getBlockState(floor.above()).block === ModBlocks.PIPE) { placed }
        check("it takes just that one", net.storage.count(PIPE.item().value()) == 2)

        player.inventory.setItem(5, ItemStack(ModBlocks.PIPE.asItem(), 1))
        click(player, floor.above(), Direction.UP)
        check("the inventory goes first", level.getBlockState(floor.above(2)).block === ModBlocks.PIPE && player.inventory.getItem(5).isEmpty &&
            net.storage.count(PIPE.item().value()) == 2)

        player.setShiftKeyDown(true)
        click(player, floor.above(2), Direction.UP)
        check("sneaking on a pipe turns it into a Node", level.getBlockState(floor.above(2)).block === ModBlocks.NODE && level.isEmptyBlock(floor.above(3)))
        check("the pipe goes to storage", net.storage.count(PIPE.item().value()) == 3 && player.inventory.countItem(ModBlocks.PIPE.asItem()) == 0 && player.isShiftKeyDown)
        ToolSettings.set(player.mainHandItem, ToolSettings.of(player.mainHandItem).copy(advancedNodes = true))
        player.inventory.setItem(6, ItemStack(AnBlocks.ADVANCED_NODE))
        player.inventory.setItem(8, ItemStack(ModBlocks.PIPE.asItem(), 5))
        click(player, floor.above(), Direction.UP)
        check("or into an Advanced Node", level.getBlockState(floor.above()).block === AnBlocks.ADVANCED_NODE)
        check("and carried pipes stay as many", net.storage.count(PIPE.item().value()) == 4 && player.inventory.countItem(ModBlocks.PIPE.asItem()) == 5)
        player.setShiftKeyDown(false)
        for (slot in 1 until 36) player.inventory.setItem(slot, ItemStack.EMPTY)

        val side = floor.above(3)
        SmokeScenarios.place(level, side, ModBlocks.PIPE.defaultBlockState())
        ToolBuilding.select(player, ItemStackTemplate(ModBlocks.NODE.asItem()))
        player.inventory.setItem(7, ItemStack(ModBlocks.NODE.asItem(), 2))
        click(player, side, Direction.EAST)
        check("without sneaking a Node goes next to a pipe", level.getBlockState(side).block === ModBlocks.PIPE &&
            level.getBlockState(side.east()).block === ModBlocks.NODE && player.inventory.getItem(7).count == 1 && !player.isShiftKeyDown)
        player.inventory.setItem(7, ItemStack.EMPTY)
        level.removeBlock(side.east(), false)
        level.removeBlock(side, false)
        ToolBuilding.select(player, PIPE)

        // The stone is in the way.
        val blocked = click(player, floor.above(2), Direction.DOWN)
        check("a block that doesn't fit goes back", !blocked.consumesAction() && net.storage.count(PIPE.item().value()) == 4 &&
            player.inventory.countItem(ModBlocks.PIPE.asItem()) == 0) { blocked }
    }

    private fun ordering(net: LiveNetwork, player: ServerPlayer) {
        val level = net.level
        val instructions = level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity
        val (d, g, c) = listOf(Items.DEEPSLATE, Items.GLASS_PANE, ModItems.CELESTINE_SHARD)
        instructions.setItem(3, recipe(level, listOf(d, g, d, d, c, d, d, g, d)))
        instructions.setItem(4, recipe(level, listOf(ModItems.BLANK_CARD, Items.LIME_DYE, Items.HOPPER)))
        net.storage.clearContent()
        listOf(ItemStack(PIPE.item(), 4), ItemStack(d, 64), ItemStack(g, 32), ItemStack(c, 16)).forEachIndexed { i, s -> net.storage.setItem(i, s) }
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        net.recount()
        ToolSettings.set(player.mainHandItem, ToolSettings.of(player.mainHandItem).copy(batch = 8, orderAt = 2))
        val pipes = { net.storage.count(PIPE.item().value()) }
        val row = net.origin.offset(1, -1, -2)
        for (x in 0..5) SmokeScenarios.place(level, row.east(x), Blocks.STONE.defaultBlockState())
        click(player, row, Direction.UP)
        net.run(40)
        check("with enough left nothing is ordered", pipes() == 3) { pipes() }
        click(player, row.east(), Direction.UP)
        check("at the set amount more are ordered", net.runUntil(6000) { pipes() == 10 }) { pipes() }
        val network = ToolNetwork.find(player, player.mainHandItem).first!!; var ticks = 0
        check("the order ends once it arrived", net.runUntil(6000) { ticks++; !ToolOrders.isCrafting(network, PIPE) }) { ticks }

        ToolSettings.set(player.mainHandItem, ToolSettings.of(player.mainHandItem).copy(orderAt = 0))
        for (slot in 0 until net.storage.containerSize) if (net.storage.getItem(slot).item === PIPE.item().value()) net.storage.setItem(slot, ItemStack.EMPTY)
        net.recount()
        val none = click(player, row.east(2), Direction.UP)
        check("with none left it places nothing and orders", !none.consumesAction() && level.isEmptyBlock(row.east(2).above()) &&
            ToolOrders.isCrafting(network, PIPE))
        click(player, row.east(2), Direction.UP)
        check("the batch arrives once", net.runUntil(6000) { pipes() == 8 } && !net.runUntil(60) { pipes() != 8 }) { pipes() }
    }

    private fun cards(net: LiveNetwork, player: ServerPlayer) {
        val level = net.level
        val node = level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        val named = ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("furnace")) }
        net.storage.clearContent()
        listOf(ItemStack(ModItems.IO_CARD), ItemStack(ModItems.IO_CARD), named.copy(), ItemStack(AnItems.CRAFTING_CARD), ItemStack(ModItems.BLANK_CARD, 4), ItemStack(Items.LIME_DYE, 4), ItemStack(Items.HOPPER, 4))
            .forEachIndexed { i, s -> net.storage.setItem(i, s) }
        net.recount()
        val menu = NodeSideScreenHandler(77, player.inventory, node, Direction.SOUTH, node.blockPos, ContainerLevelAccess.create(level, node.blockPos))
        player.containerMenu = menu
        player.setPos(node.blockPos.x + 0.5, node.blockPos.y + 1.0, node.blockPos.z - 2.0)
        val view = CardPanel.view(player, menu)
        check("the panel lists blank and configured cards", view?.cards?.map { it.stored to it.blank } == listOf(2L to true, 1L to false)) { view }
        check("it leaves out cards that don't fit this node", view?.cards?.none { it.card.item().value() === AnItems.CRAFTING_CARD } == true)

        CardPanel.take(player, 77, ItemStackTemplate.fromNonEmptyStack(named))
        check("a configured card goes in the side that is shown", ItemStack.matches(node.getStack(Direction.SOUTH, 0), named))
        repeat(2) { CardPanel.take(player, 77, IO_CARD) }
        check("blank ones go in the next slots", (1..2).all { node.getStack(Direction.SOUTH, it).item === ModItems.IO_CARD } && net.storage.count(ModItems.IO_CARD) == 0)
        // The one CPU can't take the second order until the first is done.
        repeat(2) { CardPanel.take(player, 77, IO_CARD) }
        check("those that have to be crafted follow by themselves", net.runUntil(12000) { (3..4).all { node.getStack(Direction.SOUTH, it).item === ModItems.IO_CARD } } &&
            net.storage.count(ModItems.IO_CARD) == 0)

        for (slot in 5 until 8) node.setStack(Direction.SOUTH, slot, ItemStack(ModItems.IO_CARD))
        repeat(3) { CardPanel.take(player, 77, IO_CARD) }
        val into = ToolOrders.Destination(level, node.blockPos, Direction.SOUTH)
        check("no more are crafted than fit", ToolOrders.onTheWay(into) == 1) { ToolOrders.onTheWay(into) }
        check("and that one goes in", net.runUntil(6000) { ToolOrders.onTheWay(into) == 0 } && node.getStack(Direction.SOUTH, 8).item === ModItems.IO_CARD &&
            net.storage.count(ModItems.IO_CARD) == 0)

        menu.setCarried(named.copyWithCount(3))
        CardPanel.store(player, 77, true)
        check("one card is stored with a right-click", menu.carried.count == 2 && net.storage.count(ModItems.IO_CARD) == 1)
        CardPanel.store(player, 77, false)
        check("and the rest with a left-click", menu.carried.isEmpty && net.storage.count(ModItems.IO_CARD) == 3)
        menu.setCarried(ItemStack(Items.STICK))
        CardPanel.store(player, 77, false)
        check("the panel takes only cards", menu.carried.count == 1)
        menu.setCarried(ItemStack.EMPTY)
        for (slot in 0 until 9) node.setStack(Direction.SOUTH, slot, ItemStack.EMPTY)

        val tool = player.mainHandItem.copy()
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY)
        check("without the tool there is no panel", CardPanel.view(player, menu) == null)
        player.setItemInHand(InteractionHand.MAIN_HAND, tool)
        player.containerMenu = player.inventoryMenu
    }

    private fun settings(player: ServerPlayer) {
        val tool = AnItems.ADVANCED_NETWORK_TOOL as NetworkTool
        val before = ToolSettings.of(player.mainHandItem)
        val menu = ToolMenu(78, player.inventory, ToolOpenData(tool, before, ""))
        val meter = ItemStackTemplate(AnBlocks.ADVANCED_STORAGE_METER.asItem())
        menu.apply(player, ToolSettings(batch = -5, slots = mapOf(3 to PIPE, 1 to meter, 2 to ItemStackTemplate(Items.STONE), 18 to ItemStackTemplate(ModBlocks.NODE.asItem()))))
        val after = ToolSettings.of(player.mainHandItem)
        check("settings keep the link and stay in range", after.antenna == before.antenna && after.batch == 1)
        check("the network tool takes parts of a network only, in 18 slots", tool.options(after) == listOf(meter, PIPE)) { after.slots }
        player.setItemInHand(InteractionHand.MAIN_HAND, player.mainHandItem.copy())
        menu.apply(player, ToolSettings(batch = 7))
        check("another tool in the hand keeps its settings", ToolSettings.of(player.mainHandItem) == after && !menu.stillValid(player))
        check("the list has parts of both mods and no plain Celestine", tool.choices(player.inventory).any { it.item().value() === AnBlocks.STOCK_MANAGER.asItem() } &&
            tool.choices(player.inventory).none { it.item().value() === ModBlocks.CELESTINE_ORE.asItem() }) { NetworkTool.PARTS.size }

        val ops = player.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        val (first, second) = NetworkTool.PARTS.drop(1)
        fun id(block: ItemStackTemplate) = StringTag.valueOf(BuiltInRegistries.ITEM.getKey(block.item().value()).toString())
        val old = CompoundTag().also { tag ->
            tag.put("hidden", ListTag().also { it.add(id(PIPE)) })
            tag.put("order", ListTag().also { it.add(id(second)); it.add(id(first)) })
        }
        val read = ToolSettings.CODEC.parse(ops, old).result().orElse(null)
        check("a tool from before slots keeps its blocks and their order", read?.slots?.size == minOf(18, NetworkTool.PARTS.size - 1) &&
            tool.options(read).take(2) == listOf(second, first) && PIPE !in read.slots.values) { read }
        val emptied = ToolSettings.CODEC.encodeStart(ops, read!!.copy(slots = emptyMap())).flatMap { ToolSettings.CODEC.parse(ops, it) }.result().orElse(null)
        check("and can be emptied", emptied?.slots?.isEmpty() == true) { emptied }
    }

    private fun freeTool(net: LiveNetwork, player: ServerPlayer) {
        val level = net.level
        val tool = AnItems.ADVANCED_BUILDING_TOOL as FreeTool
        val stack = ItemStack(tool)
        ToolBuilding.link(stack, ToolSettings.of(player.mainHandItem).antenna!!)
        player.setItemInHand(InteractionHand.MAIN_HAND, stack)
        val floor = net.origin.offset(3, -1, -2)
        check("an empty building tool places nothing", !click(player, floor, Direction.UP).consumesAction())
        val planks = ItemStackTemplate(LiveNetwork.PLANKS)
        player.inventory.setItem(9, ItemStack(LiveNetwork.PLANKS, 3))
        player.inventory.setItem(10, ItemStack(LiveNetwork.PLANKS, 5))
        player.inventory.setItem(11, ItemStack(Items.STICK))
        check("its list has the blocks the player carries, each once", tool.choices(player.inventory) == listOf(planks)) { tool.choices(player.inventory) }
        for (slot in 9..11) player.inventory.setItem(slot, ItemStack.EMPTY)
        val named = ItemStackTemplate.fromNonEmptyStack(ItemStack(Items.BARREL).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("loot")) })
        val menu = ToolMenu(79, player.inventory, ToolOpenData(tool, ToolSettings.of(stack), ""))
        menu.apply(player, ToolSettings(batch = 4, slots = mapOf(5 to planks, 2 to named, 7 to ItemStackTemplate(Items.STICK), 8 to ItemStackTemplate(Items.LILY_PAD), 40 to planks)))
        val settings = ToolSettings.of(stack)
        check("its slots take blocks only", settings.slots == mapOf(5 to planks, 2 to named) && settings.antenna != null) { settings }
        check("scrolling follows the slots", tool.options(settings) == listOf(named, planks))
        check("a block moves to its new slot", settings.withSlot(0, planks).slots == mapOf(2 to named, 0 to planks))
        check("two slots can be swapped, an empty one too", settings.withSwapped(5, 2).slots == mapOf(2 to planks, 5 to named) &&
            settings.withSwapped(5, 9).slots == mapOf(9 to planks, 2 to named))

        net.storage.clearContent()
        net.storage.setItem(0, named.create())
        net.storage.setItem(1, ItemStack(LiveNetwork.PLANKS))
        net.storage.setItem(2, ItemStack(LiveNetwork.LOG, 4))
        net.recount()
        ToolBuilding.select(player, named)
        click(player, floor, Direction.UP)
        check("it places a block with its data", (level.getBlockEntity(floor.above()) as? BarrelBlockEntity)?.customName?.string == "loot")
        ToolBuilding.select(player, planks)
        click(player, floor.east(), Direction.UP)
        check("placing the last one orders more", level.getBlockState(floor.east().above()).block === Blocks.OAK_PLANKS &&
            net.runUntil(6000) { net.storage.count(LiveNetwork.PLANKS) == 4 })
        val snow = ItemStackTemplate(Items.POWDER_SNOW_BUCKET)
        val pumpkin = ItemStackTemplate(Items.CARVED_PUMPKIN)
        menu.apply(player, settings.copy(slots = settings.slots + mapOf(6 to snow, 7 to pumpkin)))
        ToolBuilding.select(player, snow)
        player.inventory.setItem(9, ItemStack(Items.POWDER_SNOW_BUCKET))
        click(player, floor.above(), Direction.UP)
        check("powder snow leaves the tool in the hand", level.getBlockState(floor.above(2)).block === Blocks.POWDER_SNOW && player.mainHandItem === stack) { player.mainHandItem }
        check("and its bucket in storage", net.storage.count(Items.BUCKET) == 1 && player.inventory.getItem(9).isEmpty) { player.inventory.getItem(9) }
        level.removeBlock(floor.above(2), false)
        player.inventory.setItem(9, ItemStack.EMPTY)
        val huge = ItemStackTemplate.fromNonEmptyStack(ItemStack(Items.STONE).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("x".repeat(60_000))) })
        val box = ItemStack(Items.SHULKER_BOX).also { it.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List(27) { player.mainHandItem.copy() })) }
        val berries = ItemStackTemplate(Items.SWEET_BERRIES)
        menu.apply(player, settings.copy(slots = settings.slots + mapOf(6 to huge, 7 to pumpkin, 8 to berries, 9 to ItemStackTemplate.fromNonEmptyStack(box))))
        check("a block with too much data for clients is left out, a full box isn't", ToolSettings.of(stack).slots.keys == setOf(2, 5, 7, 8, 9)) { ToolSettings.of(stack).slots.keys }
        player.inventory.setItem(9, ItemStack(Items.SWEET_BERRIES, 3))
        player.foodData.foodLevel = 5
        ToolBuilding.select(player, berries)
        val eaten = click(player, floor.above(), Direction.UP)
        check("food that can't be planted isn't eaten", !eaten.consumesAction() && !player.isUsingItem && player.inventory.getItem(9).count == 3) { eaten }
        player.foodData.foodLevel = 20
        player.inventory.setItem(9, ItemStack.EMPTY)
        ToolBuilding.select(player, pumpkin)
        player.setItemSlot(EquipmentSlot.HEAD, pumpkin.create())
        val worn = click(player, floor.above(), Direction.UP)
        check("a worn block stays on", !worn.consumesAction() && player.getItemBySlot(EquipmentSlot.HEAD).item === Items.CARVED_PUMPKIN)
        player.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY)
        ToolBuilding.select(player, planks)

        val pipe = floor.east(2).above()
        SmokeScenarios.place(level, pipe, ModBlocks.PIPE.defaultBlockState())
        player.setShiftKeyDown(true)
        click(player, pipe, Direction.UP)
        check("it leaves pipes as they are", level.getBlockState(pipe).block === ModBlocks.PIPE && level.getBlockState(pipe.above()).block === Blocks.OAK_PLANKS)
    }

    private fun instant(net: LiveNetwork, player: ServerPlayer) {
        val level = net.level
        player.setShiftKeyDown(false)
        val row = net.origin.offset(0, 6, -2)
        for (x in 0..6) for (y in 0..2) level.removeBlock(row.offset(x, y, 0), false)
        SmokeScenarios.place(level, row, Blocks.STONE.defaultBlockState())
        player.setPos(row.x + 3.5, row.y + 1.0, row.z - 1.5)
        val log = ItemStackTemplate(LiveNetwork.LOG)
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(LiveNetwork.LOG, 5))
        net.recount()
        fun set(instant: Boolean) = ToolSettings.set(player.mainHandItem, ToolSettings.of(player.mainHandItem).copy(slots = mapOf(0 to log), instant = instant))
        fun logs() = (0..6).filter { level.getBlockState(row.offset(it, 1, 0)).block === Blocks.OAK_LOG }
        val first = row.above()
        set(false)
        click(player, row, Direction.UP)
        InstantBuilding.place(player, first, listOf(first.east()))
        check("without instant placing a held button does nothing more", logs() == listOf(0)) { logs() }
        level.removeBlock(first, false)

        set(true)
        click(player, row, Direction.UP)
        InstantBuilding.place(player, first.above(), listOf(first.east()))
        check("a second click on a block the client hasn't seen yet places nothing", !click(player, row, Direction.UP).consumesAction() && logs() == listOf(0))
        check("instant placing needs the click it goes on from", logs() == listOf(0)) { logs() }
        InstantBuilding.place(player, first, listOf(first.east(), first.east(2), first.east(4), first.east(40)))
        check("it builds over air, but not in mid-air or out of reach", logs() == listOf(0, 1, 2) && level.isEmptyBlock(first.east(40))) { logs() }
        check("each block is taken from the network", net.storage.count(LiveNetwork.LOG) == 1) { net.storage.count(LiveNetwork.LOG) }
        check("they face the same way", (0..2).all { level.getBlockState(first.east(it)) == level.getBlockState(first) })
        InstantBuilding.place(player, first, listOf(first.east(), first.east(3), first.east(4)))
        check("it stops when none are left", logs() == listOf(0, 1, 2, 3) && net.storage.count(LiveNetwork.LOG) == 0) { logs() }
        net.storage.setItem(0, ItemStack(LiveNetwork.LOG, 2))
        net.recount()
        SmokeScenarios.place(level, row.east(4), Blocks.STONE.defaultBlockState())
        SmokeScenarios.place(level, first.east(4), Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 3))
        InstantBuilding.place(player, first, listOf(first.east(4)))
        check("deep snow is in the way", level.getBlockState(first.east(4)).block === Blocks.SNOW && level.isEmptyBlock(first.east(4).above()))
        SmokeScenarios.place(level, first.east(4), Blocks.SNOW.defaultBlockState())
        InstantBuilding.place(player, first, listOf(first.east(4), first.east(5)))
        check("blocks that were missing are placed later, thin snow makes room", logs() == listOf(0, 1, 2, 3, 4, 5)) { logs() }
        net.storage.setItem(0, ItemStack(LiveNetwork.LOG, 3))
        net.recount()
        level.removeBlock(first.east(2), false)
        InstantBuilding.place(player, first, listOf(first.east(2)))
        check("one hold fills a place once, or falling sand would fill the hole below", level.isEmptyBlock(first.east(2)) && net.storage.count(LiveNetwork.LOG) == 3)
        click(player, first.east(), Direction.EAST)
        check("a new click can fill it again", logs() == listOf(0, 1, 2, 3, 4, 5) && net.storage.count(LiveNetwork.LOG) == 2) { logs() }
        for (x in 0..6) for (y in 0..2) level.removeBlock(row.offset(x, y, 0), false)
    }

    private fun pickup(net: LiveNetwork, player: ServerPlayer) {
        val inventory = player.inventory
        val log = ItemStackTemplate(LiveNetwork.LOG)
        val antenna = ToolSettings.of(player.mainHandItem).antenna!!
        val building = ItemStack(AnItems.ADVANCED_BUILDING_TOOL)
        ToolSettings.set(building, ToolSettings(antenna = antenna, slots = mapOf(0 to log)))
        inventory.clearContent()
        inventory.setItem(inventory.selectedSlot, ItemStack(Items.IRON_PICKAXE))
        inventory.setItem(4, building)
        net.storage.clearContent()
        net.recount()
        /** What is left on the ground. */
        fun pick(stack: ItemStack, delay: Int = 0): Int {
            val entity = ItemEntity(net.level, player.x, player.y, player.z, stack)
            entity.setPickUpDelay(delay)
            entity.playerTouch(player)
            return if (entity.isRemoved) 0 else entity.item.count.also { entity.discard() }
        }
        fun stored(item: Item) = net.storage.count(item)
        val logs = { stored(LiveNetwork.LOG) to inventory.countItem(LiveNetwork.LOG) }
        pick(ItemStack(LiveNetwork.LOG, 5))
        check("picked up blocks go to the inventory by default", logs() == (0 to 5)) { logs() }
        inventory.clearOrCountMatchingItems({ it.item === LiveNetwork.LOG }, -1, player.inventoryMenu.craftSlots)

        val held = player.mainHandItem
        inventory.setSelectedItem(building)
        ToolMenu(80, inventory, ToolOpenData(building.item, ToolSettings.of(building), "")).apply(player, ToolSettings.of(building).copy(pickup = true))
        inventory.setSelectedItem(held)
        val ops = net.level.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        val saved = ToolSettings.CODEC.encodeStart(ops, ToolSettings.of(building)).flatMap { ToolSettings.CODEC.parse(ops, it) }.result().orElse(null)
        check("the setting is applied, saved and sent", saved?.pickup == true && saved == ToolSettings.of(building)) { saved }
        check("the tool in the hotbar puts them in storage", pick(ItemStack(LiveNetwork.LOG, 5)) == 0 && logs() == (5 to 0)) { logs() }
        check("items that just dropped wait as usual", pick(ItemStack(LiveNetwork.LOG, 5), 10) == 5 && logs() == (5 to 0)) { logs() }
        pick(ItemStack(Items.DIRT))
        val named = ItemStack(LiveNetwork.LOG).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("mine")) }
        pick(named)
        check("other blocks and renamed ones go to the inventory", inventory.countItem(Items.DIRT) == 1 && logs() == (5 to 1)) { logs() }
        inventory.clearContent()
        inventory.setItem(20, building)
        pick(ItemStack(LiveNetwork.LOG, 2))
        check("a tool in the backpack does nothing", logs() == (5 to 2)) { logs() }
        inventory.clearContent()
        inventory.setItem(Inventory.SLOT_OFFHAND, building)
        pick(ItemStack(LiveNetwork.LOG, 2))
        check("one in the offhand works", logs() == (7 to 0)) { logs() }

        val network = ItemStack(AnItems.ADVANCED_NETWORK_TOOL)
        val (node, advanced) = listOf(false, true).map(NetworkTool::nodeOf)
        ToolSettings.set(network, ToolSettings(antenna = antenna, pickup = true, slots = mapOf(0 to PIPE)))
        inventory.setItem(8, network)
        pick(PIPE.withCount(3).create())
        pick(node.create())
        pick(advanced.create())
        check("the network tool stores the blocks in its slots", stored(PIPE.item().value()) == 3)
        check("and the node it turns pipes into, not another without a slot", stored(node.item().value()) == 1 &&
            stored(advanced.item().value()) == 0 && inventory.countItem(advanced.item().value()) == 1)

        for (slot in 0 until net.storage.containerSize) net.storage.setItem(slot, ItemStack(Items.STONE, 64))
        net.storage.setItem(0, ItemStack(LiveNetwork.LOG, 60))
        net.recount()
        check("what storage has no room for goes to the inventory", pick(ItemStack(LiveNetwork.LOG, 10)) == 0 && logs() == (64 to 6)) { logs() }
        net.storage.clearContent()
        net.recount()
        val home = player.position()
        player.setPos(home.x + 1000, home.y, home.z)
        pick(ItemStack(LiveNetwork.LOG, 2))
        check("out of range it all goes to the inventory", logs() == (0 to 8)) { logs() }
        player.setPos(home)
    }

    private fun recipe(level: ServerLevel, items: List<Item>): ItemStack {
        val grid = items + List(9 - items.size) { Items.AIR }
        val input = CraftingInput.of(3, 3, grid.map(::ItemStack))
        val made = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, level).orElseThrow().value().assemble(input)
        return ItemStack(ModItems.INSTRUCTION_SET).also { set ->
            InstructionSet.setRecipe(set, grid.map { if (it === Items.AIR) "" else BuiltInRegistries.ITEM.getKey(it).toString() },
                BuiltInRegistries.ITEM.getKey(made.item).toString(), outputCount = made.count)
        }
    }

    private fun click(player: ServerPlayer, pos: BlockPos, face: Direction): InteractionResult =
        player.mainHandItem.useOn(UseOnContext(player, InteractionHand.MAIN_HAND, BlockHitResult(pos.center.relative(face, 0.3), face, pos, false)))
}
