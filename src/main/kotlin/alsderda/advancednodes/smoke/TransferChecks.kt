package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.AdvancedTransferCardMenu
import alsderda.advancednodes.card.TransferCardOpenData
import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.node.NodeCardEdit
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.registry.AnMenus
import alsderda.advancednodes.smoke.LiveNetwork.Companion.LOG
import alsderda.advancednodes.smoke.LiveNetwork.Companion.PLANKS
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.NodeBlock
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.CardChannel
import damien.nodeworks.screen.NodeSideScreenHandler
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.nbt.NbtOps
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.inventory.ContainerLevelAccess
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.Items
import net.neoforged.neoforge.common.util.FakePlayerFactory

/** Where add-on cards fit, and the Advanced Transfer Card in a running network. */
internal object TransferChecks {

    private val UP_SLOT = Direction.UP.ordinal * NodeBlockEntity.SLOTS_PER_SIDE

    private fun entry(slot: Int, item: Item, amount: Int) = TransferSettings.Entry(slot, ItemStackTemplate(item), amount)

    fun card(settings: TransferSettings): ItemStack = ItemStack(AnItems.ADVANCED_TRANSFER_CARD).also { TransferSettings.set(it, settings) }

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build(cpu = false)
        onlyInAdvancedNodes(net)
        settingsInPlace(net)
        moves(net)
        crafts(net)
        net.clear()
    }

    private fun onlyInAdvancedNodes(net: LiveNetwork) {
        val level = net.level
        val plain = level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        val stack = ItemStack(AnItems.ADVANCED_TRANSFER_CARD)
        val player = FakePlayerFactory.getMinecraft(level)
        check("automation can't put an add-on card in a Node", !plain.canPlaceItem(UP_SLOT + 1, stack) &&
            !plain.canPlaceItemThroughFace(UP_SLOT + 1, stack, Direction.UP))
        check("automation can put one in an Advanced Node", net.node.canPlaceItem(UP_SLOT, stack) && net.node.canPlaceItemThroughFace(UP_SLOT, stack, Direction.UP))
        fun slot(node: NodeBlockEntity) = NodeSideScreenHandler(90, player.inventory, node, Direction.UP, node.blockPos, ContainerLevelAccess.create(level, node.blockPos)).slots[UP_SLOT]
        check("a Node's screen refuses it", !slot(plain).mayPlace(stack))
        check("an Advanced Node's screen takes it", slot(net.node).mayPlace(stack))
        fun click(node: NodeBlockEntity) = NodeBlock.tryQuickPlaceCard(stack, level, NodeBlock.Companion.PlacementTarget(node.blockPos, Direction.UP), player)
        check("clicking it onto a Node fails", click(plain) == InteractionResult.FAIL && stack.count == 1 && plain.getStack(Direction.UP, 1).isEmpty)
        check("clicking it onto an Advanced Node works", click(net.node) == InteractionResult.SUCCESS && net.node.getStack(Direction.UP, 0).item === AnItems.ADVANCED_TRANSFER_CARD)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
    }

    private fun settingsInPlace(net: LiveNetwork) {
        val level = net.level
        val player = FakePlayerFactory.getMinecraft(level)
        player.setPos(net.nodePos.x + 0.5, net.nodePos.y + 2.5, net.nodePos.z + 0.5)
        net.node.setStack(Direction.UP, 0, ItemStack(AnItems.ADVANCED_TRANSFER_CARD))
        player.containerMenu = NodeSideScreenHandler(91, player.inventory, net.node, Direction.UP, net.nodePos, ContainerLevelAccess.create(level, net.nodePos))
        check("an Advanced Transfer Card opens in place", NodeCardEdit.begin(player, 91, UP_SLOT) != null)
        val menu = AdvancedTransferCardMenu(AnMenus.ADVANCED_TRANSFER_CARD, 92, player.inventory, InteractionHand.MAIN_HAND, TransferCardOpenData(TransferSettings(), -1, null))
        val wild = TransferSettings(TransferMode.STOCK, true, 999_999, null, listOf(entry(3, PLANKS, 50_000), entry(3, LOG, 1), entry(77, LOG, -5)))
        menu.apply(player, wild, DyeColor.RED.id)
        menu.removed(player)
        player.containerMenu = player.inventoryMenu
        val saved = net.node.getStack(Direction.UP, 0)
        check("its settings are saved in range", TransferSettings.of(saved) ==
            TransferSettings(TransferMode.STOCK, true, TransferSettings.MAX_INTERVAL, null, listOf(entry(3, PLANKS, TransferSettings.MAX_AMOUNT))) &&
            CardChannel.get(saved) == DyeColor.RED) { TransferSettings.of(saved) }
        val ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        val reread = ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, saved).getOrThrow()).getOrThrow()
        check("its settings survive saving", ItemStack.matches(saved, reread)) { reread.components }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        NodeCardEdit.reset()
    }

    private fun moves(net: LiveNetwork) {
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 64))
        net.storage.setItem(1, ItemStack(Items.DIRT, 64))
        net.node.setStack(Direction.UP, 0, card(TransferSettings(TransferMode.STOCK, interval = 1, entries = listOf(entry(0, Items.COBBLESTONE, 10)))))
        check("stock brings the set amount", net.runUntil(40) { net.target.count(Items.COBBLESTONE) >= 10 })
        net.run(30)
        check("stock stops at the set amount", net.target.count(Items.COBBLESTONE) == 10 && net.storage.count(Items.COBBLESTONE) == 54) { net.target.count(Items.COBBLESTONE) }

        net.node.setStack(Direction.UP, 0, card(TransferSettings(TransferMode.INSERT, interval = 1, entries = listOf(entry(0, Items.COBBLESTONE, 1)))))
        check("insert brings all of the listed item", net.runUntil(40) { net.target.count(Items.COBBLESTONE) == 64 })
        check("insert leaves other items", net.storage.count(Items.DIRT) == 64 && net.target.count(Items.DIRT) == 0)

        net.target.setItem(5, ItemStack(Items.DIAMOND, 3))
        net.node.setStack(Direction.UP, 0, card(TransferSettings(TransferMode.EXTRACT, interval = 1, entries = listOf(entry(0, Items.DIAMOND, 1)))))
        check("extract takes the listed item", net.runUntil(40) { net.storage.count(Items.DIAMOND) == 3 })
        check("extract leaves other items", net.target.count(Items.COBBLESTONE) == 64)
        net.node.setStack(Direction.UP, 0, card(TransferSettings(TransferMode.EXTRACT, interval = 1)))
        check("extract without items takes everything", net.runUntil(40) { net.target.isEmpty && net.storage.count(Items.COBBLESTONE) == 64 })

        val blue = card(TransferSettings(TransferMode.INSERT, interval = 1, entries = listOf(entry(0, Items.DIRT, 1))))
        CardChannel.set(blue, DyeColor.BLUE)
        net.node.setStack(Direction.UP, 0, blue)
        net.run(20)
        check("another channel's storage is left alone", net.target.isEmpty)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.storage.clearContent()
    }

    private fun crafts(net: LiveNetwork) {
        net.storage.setItem(0, ItemStack(LOG, 16))
        val stock = TransferSettings(TransferMode.STOCK, interval = 1, entries = listOf(entry(0, PLANKS, 10)))
        net.node.setStack(Direction.UP, 0, card(stock))
        net.run(30)
        check("without crafting nothing is ordered", net.storage.count(LOG) == 16 && net.node.runtime(Direction.UP, 0)?.problem() == null)
        net.node.setStack(Direction.UP, 0, card(stock.copy(craft = true)))
        net.run(10)
        check("a missing CPU is reported", net.node.runtime(Direction.UP, 0)?.problem() != null)
        net.placeCpu()
        check("the missing items are crafted and brought", net.runUntil(4000) { net.target.count(PLANKS) == 10 }) {
            "${net.target.count(PLANKS)} planks, ${net.storage.count(LOG)} logs, ${net.node.runtime(Direction.UP, 0)?.problem()?.string}"
        }
        net.run(100)
        check("only what is missing is crafted", net.storage.count(LOG) == 13 && net.storage.count(PLANKS) == 2 && net.target.count(PLANKS) == 10) {
            "${net.storage.count(LOG)} logs, ${net.storage.count(PLANKS)} planks left"
        }
        check("no problem is left", net.node.runtime(Direction.UP, 0)?.problem() == null)
    }
}
