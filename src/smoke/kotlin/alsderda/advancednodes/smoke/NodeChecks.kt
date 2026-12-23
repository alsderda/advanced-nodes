package alsderda.advancednodes.smoke

import alsderda.advancednodes.node.AdvancedNodeBlockEntity
import alsderda.advancednodes.node.NodeCardEdit
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.smoke.SmokeScenarios.place
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.StorageCard
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.CardSettingsMenu
import damien.nodeworks.screen.NodeSideScreenHandler
import damien.nodeworks.screen.StorageCardMenu
import java.util.function.Consumer
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.inventory.ContainerLevelAccess
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.block.entity.HopperBlockEntity
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.BlockHitResult
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.level.BlockEvent

/** The Advanced Node on a small network, and configuring its cards in place. */
internal object NodeChecks {

    fun run(level: ServerLevel, origin: BlockPos) {
        val pos = origin.east()
        place(level, origin, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
        place(level, pos, ModBlocks.NODE.defaultBlockState())
        place(level, pos.east(), Blocks.CHEST.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, origin)
        val old = level.getBlockEntity(pos) as NodeBlockEntity
        old.setStack(Direction.EAST, 0, ItemStack(ModItems.STORAGE_CARD))
        val player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level)
        player.setPos(pos.x + 0.5, pos.y + 1.5, pos.z + 0.5)
        // A protection mod's no comes while the item is used, and must leave everything as it is.
        var asked: BlockEvent.EntityPlaceEvent? = null
        val no = Consumer<BlockEvent.EntityPlaceEvent> {
            it.isCanceled = true
            asked = it
        }
        val kit = ItemStack(AnItems.ADVANCED_UPGRADE, 2)
        player.setItemInHand(InteractionHand.MAIN_HAND, kit)
        fun use() = kit.useOn(UseOnContext(player, InteractionHand.MAIN_HAND, BlockHitResult(pos.center, Direction.UP, pos, false)))
        NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent::class.java, no)
        val refused = use()
        NeoForge.EVENT_BUS.unregister(no)
        check("a refused upgrade changes nothing", refused == InteractionResult.FAIL && kit.count == 2 && level.getBlockEntity(pos) === old &&
            old.getStack(Direction.EAST, 0).item === ModItems.STORAGE_CARD) { "$refused ${level.getBlockState(pos)}" }
        check("it was asked for the block it would become", asked?.placedBlock?.block === AnBlocks.ADVANCED_NODE && asked?.state === asked?.placedBlock &&
            asked?.blockSnapshot?.state?.block === ModBlocks.NODE) { "${asked?.placedBlock}" }
        intoPipe(level, pos.above(2), player, no)
        player.setItemInHand(InteractionHand.MAIN_HAND, kit)
        openNode(player, level, old, 79)
        // Only players in the level's own list are found.
        @Suppress("UNCHECKED_CAST") val players = level.players() as MutableList<ServerPlayer>
        players.add(player)
        check("node upgrade", use() == InteractionResult.SUCCESS_SERVER && kit.count == 1 && level.capturedBlockSnapshots.isEmpty())
        players.remove(player)
        check("a screen open during the upgrade closes", player.containerMenu === player.inventoryMenu)
        val node = level.getBlockEntity(pos) as AdvancedNodeBlockEntity
        check("advanced node keeps its card and network", node.type === AnBlockEntities.ADVANCED_NODE &&
            node.getStack(Direction.EAST, 0).item === ModItems.STORAGE_CARD && node.networkId != null)
        check("the network sees the advanced node's Storage Card", NetworkDiscovery.discoverNetwork(level, origin).storageCards.size == 1)

        val inHand = ItemStack(Items.STICK)
        player.setItemInHand(InteractionHand.MAIN_HAND, inHand)

        openNode(player, level, node, 80)
        check("a wrong container id is refused", NodeCardEdit.begin(player, 81, EAST_SLOT) == null)
        check("an empty slot is refused", NodeCardEdit.begin(player, 80, EAST_SLOT + 1) == null)
        check("a card on another side is refused", NodeCardEdit.begin(player, 80, 0) == null)
        check("a card in the node can be opened", NodeCardEdit.begin(player, 80, EAST_SLOT) != null)
        var menu = StorageCardMenu(82, player.inventory, InteractionHand.MAIN_HAND)
        player.containerMenu = menu
        check("the card menu is valid though the card is not in hand", menu.stillValid(player))
        menu.clickMenuButton(player, 107)
        menu.replaceFilterRules(listOf("minecraft:dirt"))
        menu.setCardName(player, "ore chest")
        check("the node's card is unchanged until the menu closes", StorageCard.getPriority(node.getStack(Direction.EAST, 0)) == 0)
        menu.removed(player)
        val edited = node.getStack(Direction.EAST, 0)
        check("the edit is written into the node", StorageCard.getPriority(edited) == 7 &&
            StorageCard.getFilterRules(edited) == listOf("minecraft:dirt") && edited.hoverName.string == "ore chest") { edited }
        check("the item in hand is untouched", ItemStack.matches(player.mainHandItem, inHand))
        check("the network uses the new settings", NetworkDiscovery.discoverNetwork(level, origin).storageCards.single().alias == "ore chest")

        // A card taken out meanwhile must not come back.
        openNode(player, level, node, 83)
        NodeCardEdit.begin(player, 83, EAST_SLOT)
        menu = StorageCardMenu(84, player.inventory, InteractionHand.MAIN_HAND)
        menu.clickMenuButton(player, 109)
        val taken = node.removeItem(EAST_SLOT, 1)
        check("the menu closes when the card is taken out", !menu.stillValid(player))
        menu.removed(player)
        check("a removed card is not written back", node.getStack(Direction.EAST, 0).isEmpty && StorageCard.getPriority(taken) == 7)

        // IO, Redstone and Observer Cards share one settings menu.
        node.setStack(Direction.EAST, 2, ItemStack(ModItems.IO_CARD))
        openNode(player, level, node, 85)
        NodeCardEdit.begin(player, 85, EAST_SLOT + 2)
        val settings = CardSettingsMenu(86, player.inventory, InteractionHand.MAIN_HAND)
        settings.clickMenuButton(player, DyeColor.RED.id)
        settings.removed(player)
        check("channel set in place", CardChannel.get(node.getStack(Direction.EAST, 2)) == DyeColor.RED)

        // Without an edit the menus still work on the hand.
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack(ModItems.STORAGE_CARD))
        val handheld = StorageCardMenu(87, player.inventory, InteractionHand.MAIN_HAND)
        handheld.clickMenuButton(player, 103)
        handheld.removed(player)
        check("a card in hand is still edited in hand", StorageCard.getPriority(player.mainHandItem) == 3)

        // One card per slot, though these stack.
        val transfer = AnItems.ADVANCED_TRANSFER_CARD
        fun inNode() = (0 until NodeBlockEntity.TOTAL_SLOTS).map(node::getItem).filter { it.item === transfer }.map { it.count }
        player.inventory.clearContent()
        openNode(player, level, node, 89)
        val screen = player.containerMenu
        screen.carried = ItemStack(transfer, 4)
        screen.clicked(EAST_SLOT + 4, 0, ContainerInput.PICKUP, player)
        check("clicking with a stack places one card", inNode() == listOf(1) && screen.carried.count == 3) { "${inNode()}, ${screen.carried}" }
        screen.clicked(EAST_SLOT + 4, 0, ContainerInput.PICKUP, player)
        check("a slot with a card takes no more", inNode() == listOf(1) && screen.carried.count == 3) { "${inNode()}, ${screen.carried}" }
        screen.carried = ItemStack.EMPTY
        player.inventory.setItem(9, ItemStack(transfer, 4))
        screen.clicked(NodeBlockEntity.TOTAL_SLOTS, 0, ContainerInput.QUICK_MOVE, player)
        check("shift-clicking a stack places one card", inNode() == listOf(1, 1) && player.inventory.getItem(9).count == 3) { "${inNode()}, ${player.inventory.getItem(9)}" }
        // A hopper hands over one item at a time.
        repeat(2) { HopperBlockEntity.addItem(null, node, ItemStack(transfer), Direction.UP) }
        check("automation places one per slot too", inNode() == listOf(1, 1, 1, 1)) { inNode() }
        for (i in 0 until NodeBlockEntity.TOTAL_SLOTS) if (node.getItem(i).item === transfer) node.setItem(i, ItemStack.EMPTY)

        node.setStack(Direction.EAST, 0, taken)
        place(level, pos.above(6), ModBlocks.NODE.defaultBlockState())
        (level.getBlockEntity(pos.above(6)) as NodeBlockEntity).setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))
        player.setPos(pos.x + 0.5, pos.y + 6.5, pos.z + 0.5)
        player.containerMenu = NodeSideScreenHandler(88, player.inventory, level.getBlockEntity(pos.above(6)) as NodeBlockEntity,
            Direction.UP, pos.above(6), ContainerLevelAccess.create(level, pos.above(6)))
        check("an ordinary node's cards can't be opened", NodeCardEdit.begin(player, 88, Direction.UP.ordinal * 9) == null)
        level.removeBlock(pos.above(6), false)
        player.containerMenu = player.inventoryMenu
        player.inventory.clearContent()
        NodeCardEdit.reset()
    }

    /** A Node put into a Pipe gives the Pipe back, but not when it may not be placed there. */
    private fun intoPipe(level: ServerLevel, pos: BlockPos, player: ServerPlayer, no: Consumer<BlockEvent.EntityPlaceEvent>) {
        place(level, pos, ModBlocks.PIPE.defaultBlockState())
        player.inventory.clearContent()
        val nodes = ItemStack(AnBlocks.ADVANCED_NODE, 2)
        player.setItemInHand(InteractionHand.MAIN_HAND, nodes)
        fun use() = nodes.useOn(UseOnContext(player, InteractionHand.MAIN_HAND, BlockHitResult(pos.center, Direction.UP, pos, false)))
        fun pipes() = player.inventory.countItem(ModBlocks.PIPE.asItem())
        NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent::class.java, no)
        use()
        NeoForge.EVENT_BUS.unregister(no)
        check("a refused node leaves the pipe and gives none", level.getBlockState(pos).block === ModBlocks.PIPE && pipes() == 0 && nodes.count == 2) { "${level.getBlockState(pos)}, ${pipes()} pipes, ${nodes.count} nodes" }
        use()
        check("an allowed one gives the pipe back", level.getBlockState(pos).block === AnBlocks.ADVANCED_NODE && pipes() == 1 && nodes.count == 1) { "${level.getBlockState(pos)}, ${pipes()} pipes, ${nodes.count} nodes" }
        // Another mod changes a block when it is asked, then says no to that change.
        place(level, pos, ModBlocks.PIPE.defaultBlockState())
        player.inventory.clearContent()
        nodes.count = 2
        player.setItemInHand(InteractionHand.MAIN_HAND, nodes)
        val aside = pos.above(2)
        var times = 0
        val meddler = Consumer<BlockEvent.EntityPlaceEvent> {
            if (times++ == 0) level.setBlockAndUpdate(aside, Blocks.STONE.defaultBlockState()) else it.isCanceled = true
        }
        NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent::class.java, meddler)
        use()
        NeoForge.EVENT_BUS.unregister(meddler)
        check("a mod that changes blocks when asked doubles nothing", level.getBlockState(pos).block === AnBlocks.ADVANCED_NODE && pipes() == 1 && nodes.count == 1 && times == 1) { "${level.getBlockState(pos)}, ${pipes()} pipes, ${nodes.count} nodes, asked $times times" }
        level.removeBlock(aside, false)
        // Or it puts something else in the very place.
        place(level, pos, ModBlocks.PIPE.defaultBlockState())
        player.inventory.clearContent()
        nodes.count = 2
        player.setItemInHand(InteractionHand.MAIN_HAND, nodes)
        val swapper = Consumer<BlockEvent.EntityPlaceEvent> { level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState()) }
        NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent::class.java, swapper)
        use()
        NeoForge.EVENT_BUS.unregister(swapper)
        check("a block another mod put there when asked stays", level.getBlockState(pos).block === Blocks.STONE && pipes() == 0 && nodes.count == 2) { "${level.getBlockState(pos)}, ${pipes()} pipes, ${nodes.count} nodes" }
        level.removeBlock(pos, false)
        player.inventory.clearContent()
    }

    fun reloaded(level: ServerLevel, origin: BlockPos) {
        val node = level.getBlockEntity(origin.east()) as? AdvancedNodeBlockEntity
        check("reload: advanced node keeps its configured cards", node != null &&
            StorageCard.getPriority(node.getStack(Direction.EAST, 0)) == 7 && node.blockState.block === AnBlocks.ADVANCED_NODE)
    }

    private val EAST_SLOT = Direction.EAST.ordinal * NodeBlockEntity.SLOTS_PER_SIDE

    private fun openNode(player: ServerPlayer, level: ServerLevel, node: NodeBlockEntity, id: Int) {
        player.containerMenu = NodeSideScreenHandler(id, player.inventory, node, Direction.EAST, node.blockPos, ContainerLevelAccess.create(level, node.blockPos))
    }
}
