package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.AdvancedTransferCardMenu
import alsderda.advancednodes.card.CraftMode
import alsderda.advancednodes.card.DetectRules
import alsderda.advancednodes.card.TransferCardOpenData
import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.card.TransferType
import alsderda.advancednodes.craft.CraftOrder
import alsderda.advancednodes.craft.CpuWait
import alsderda.advancednodes.craft.CraftProblems
import alsderda.advancednodes.node.NodeCardEdit
import alsderda.advancednodes.network.DetectedRulesPayload
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.registry.AnMenus
import alsderda.advancednodes.smoke.LiveNetwork.Companion.LOG
import alsderda.advancednodes.smoke.LiveNetwork.Companion.PLANKS
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.NodeBlock
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.InstructionStorageBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.screen.widget.RelDir
import alsderda.advancednodes.node.AddonCard
import alsderda.advancednodes.card.CraftingCardSettings
import damien.nodeworks.screen.CardProgrammerMenu
import damien.nodeworks.item.CardProgrammerItem
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.card.TransferCard
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.platform.ScanCursor
import damien.nodeworks.platform.RoundRobinTarget
import damien.nodeworks.platform.Refusals
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.platform.OfferPass
import damien.nodeworks.card.StorageCard
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.NodeSideScreenHandler
import damien.nodeworks.script.ServerPolicy
import com.mojang.serialization.Codec
import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.Registries
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.Identifier
import net.neoforged.neoforge.registries.RegisterEvent
import net.minecraft.nbt.NbtOps
import net.minecraft.nbt.TagParser
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.contents.TranslatableContents
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.inventory.ContainerLevelAccess
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.FireworkExplosion
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.material.Fluids
import net.neoforged.neoforge.common.util.FakePlayerFactory
import damien.nodeworks.platform.FluidStacks
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.transfer.fluid.FluidResource

/** Data a mod saves but doesn't send to clients. */
internal object TestData {
    lateinit var UNSENT: DataComponentType<Int>
        private set

    fun register(event: RegisterEvent) = event.register(Registries.DATA_COMPONENT_TYPE) {
        UNSENT = DataComponentType.builder<Int>().persistent(Codec.INT).networkSynchronized(StreamCodec.of({ _, _ -> }, { 0 })).build()
        it.register(Identifier.fromNamespaceAndPath("advanced_nodes_smoke", "unsent"), UNSENT)
    }
}

/** Where add-on cards fit, and the Advanced Transfer Card in a running network. */
internal object TransferChecks {

    private val UP_SLOT = Direction.UP.ordinal * NodeBlockEntity.SLOTS_PER_SIDE

    private fun entry(item: Item, amount: Int) = TransferSettings.Entry(ItemStackTemplate(item), amount)

    fun card(settings: TransferSettings): ItemStack = ItemStack(AnItems.ADVANCED_TRANSFER_CARD).also { TransferSettings.set(it, settings) }

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build(cpu = false)
        onlyInAdvancedNodes(net)
        settingsInPlace(net)
        settingsInHand(net)
        detects(net)
        programmed(net)
        takenOut(net)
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
        val wild = TransferSettings(TransferMode.STOCK, CraftMode.ALWAYS, 999_999, null, redstone = 9, entries = listOf(entry(PLANKS, 50_000), entry(LOG, -5)) + List(40) { entry(LOG, 1) })
        menu.apply(player, wild, DyeColor.RED.id)
        menu.removed(player)
        player.containerMenu = player.inventoryMenu
        val saved = net.node.getStack(Direction.UP, 0)
        check("its settings are saved in range", TransferSettings.of(saved) ==
            TransferSettings(TransferMode.STOCK, CraftMode.ALWAYS, TransferSettings.MAX_INTERVAL, null, redstone = 2, entries = listOf(entry(PLANKS, TransferSettings.MAX_AMOUNT)) + List(TransferSettings.MAX_RULES - 1) { entry(LOG, 1) }) &&
            CardChannel.get(saved) == DyeColor.RED) { TransferSettings.of(saved) }
        val ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        val reread = ItemStack.CODEC.parse(ops, ItemStack.CODEC.encodeStart(ops, saved).getOrThrow()).getOrThrow()
        check("its settings survive saving", ItemStack.matches(saved, reread)) { reread.components }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        NodeCardEdit.reset()
    }

    /** Auto-detect finds what the block holds, but for what a rule matches already. */
    private fun detects(net: LiveNetwork) {
        val level = net.level
        val player = FakePlayerFactory.getMinecraft(level)
        player.setPos(net.nodePos.x + 0.5, net.nodePos.y + 2.5, net.nodePos.z + 0.5)
        val sword = ItemStack(Items.IRON_SWORD).also { it.damageValue = 5 }
        val held = listOf(ItemStack(LOG, 3), ItemStack(PLANKS, 4), ItemStack(Items.COAL, 5), ItemStack(Items.COAL, 6), sword, ItemStack(Items.IRON_SWORD))
        // The machine has room for items and fluids.
        val tank = TestTanks.place(level, net.targetPos, TestTanks.MACHINE)
        held.forEachIndexed { i, stack -> net.target.setItem(i, stack) }
        net.node.setStack(Direction.UP, 0, ItemStack(AnItems.ADVANCED_TRANSFER_CARD))
        player.containerMenu = NodeSideScreenHandler(95, player.inventory, net.node, Direction.UP, net.nodePos, ContainerLevelAccess.create(level, net.nodePos))
        NodeCardEdit.begin(player, 95, UP_SLOT)
        val menu = AdvancedTransferCardMenu(AnMenus.ADVANCED_TRANSFER_CARD, 96, player.inventory, InteractionHand.MAIN_HAND, TransferCardOpenData(TransferSettings(), -1, null))
        fun found(vararg entries: TransferSettings.Entry, types: Set<TransferType> = TransferSettings.DEFAULT_TYPES, mode: TransferMode = TransferMode.EXTRACT): List<TransferSettings.Entry>? {
            menu.apply(player, TransferSettings(mode, entries = entries.toList(), types = types), -1)
            return menu.detect(player)
        }
        check("auto-detect lists each item in the block once", found() == listOf(entry(LOG, 64), entry(PLANKS, 64), entry(Items.COAL, 64), entry(Items.IRON_SWORD, 64))) { found() }
        fun exactly(stack: ItemStack) = TransferSettings.Entry(ItemStackTemplate(stack.item, stack.componentsPatch), 64)
        fun paper(name: String) = ItemStack(Items.PAPER, 2).also { it.set(DataComponents.CUSTOM_NAME, Component.literal(name)) }
        val plain = ItemStack(Items.PAPER)
        val (one, two, endless) = listOf(paper("tier 1"), paper("tier 2"), paper("x".repeat(3000)))
        val others = arrayOf(entry(LOG, 1), entry(PLANKS, 1), entry(Items.COAL, 1))
        listOf(sword, one, two, endless).forEachIndexed { i, stack -> net.target.setItem(4 + i, stack) }
        val variants = found(*others)
        check("with data, what stacks gets exact rules and what doesn't the plain one", variants == listOf(entry(Items.IRON_SWORD, 64), exactly(one), exactly(two))) { variants.toString().take(400) }
        val matches = variants!!.drop(1).map { it.matcher(level.registryAccess()) }
        check("the exact ones match nothing else", listOf(one, two, plain, endless).map { stack -> matches.count { it(stack) } } == listOf(1, 1, 0, 0))
        val known = found(*others, entry(Items.IRON_SWORD, 1), entry(Items.PAPER, 1))
        check("a rule for the plain item covers them", known == emptyList<TransferSettings.Entry>()) { known }
        val oneKnown = found(*others, entry(Items.IRON_SWORD, 1), exactly(two))
        check("one for another variant doesn't", oneKnown == listOf(exactly(one))) { oneKnown.toString().take(400) }
        net.target.setItem(7, plain)
        val withPlain = found(*others, entry(Items.IRON_SWORD, 1))
        check("with a plain one in the block only its rule is added", withPlain == listOf(entry(Items.PAPER, 64))) { withPlain.toString().take(400) }
        // One rule stands for all paper, which leaves room for the glass between them.
        listOf(one, two, ItemStack(Items.GLASS), plain).forEachIndexed { i, stack -> net.target.setItem(4 + i, stack) }
        val dirt = Array(TransferSettings.MAX_RULES - 5) { entry(Items.DIRT, 1) }
        val lastTwo = found(*others, *dirt)
        check("variants a plain rule covers take no room", lastTwo == listOf(entry(Items.PAPER, 64), entry(Items.GLASS, 64))) { lastTwo.toString().take(400) }
        net.target.setItem(4, sword)
        for (slot in 5..7) net.target.setItem(slot, ItemStack.EMPTY)
        net.target.setItem(5, ItemStack(Items.PAPER).also { it.set(TestData.UNSENT, 2) })
        val unsent = found(*others, entry(Items.IRON_SWORD, 1))
        check("an item with data the client doesn't get has no rule", unsent == emptyList<TransferSettings.Entry>()) { unsent }
        net.target.setItem(5, ItemStack(Items.IRON_SWORD))
        val stocked = found(entry(Items.COAL, 9), mode = TransferMode.STOCK)
        check("in Stock mode with an amount of 1", stocked == listOf(entry(LOG, 1), entry(PLANKS, 1), entry(Items.IRON_SWORD, 1))) { stocked }
        val saved = TransferSettings.of(NodeCardEdit.held(player, ItemStack.EMPTY)).entries
        check("the card has the new rules after the old ones", saved == listOf(entry(Items.COAL, 9)) + stocked!!) { saved }
        val sent = DetectedRulesPayload(96, stocked + TransferSettings.Entry("\$fluid:minecraft:lava", 1))
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess())
        DetectedRulesPayload.CODEC.encode(buf, sent)
        check("the client is told of them", DetectedRulesPayload.CODEC.decode(buf) == sent)
        val inserted = found(mode = TransferMode.INSERT)
        check("in Insert mode too", inserted?.size == 4 && inserted.all { it.amount == 64 }) { inserted }
        // The client changed something else before it knew what was found.
        val late = AdvancedTransferCardMenu(AnMenus.ADVANCED_TRANSFER_CARD, 97, player.inventory, InteractionHand.MAIN_HAND, TransferCardOpenData(TransferSettings(), -1, null))
        fun now() = TransferSettings.of(NodeCardEdit.held(player, ItemStack.EMPTY))
        val empty = TransferSettings(TransferMode.EXTRACT)
        late.apply(player, empty, -1, taken = 0)
        val onItsWay = late.detect(player)
        late.apply(player, empty.copy(interval = 7), -1, taken = 0)
        check("a change made before the answer arrives keeps the new rules", now() == empty.copy(interval = 7, entries = onItsWay!!) && onItsWay.size == 4) { now() }
        late.apply(player, empty.copy(entries = listOf(TransferSettings.Entry("#minecraft:logs", 1))), -1, taken = 0)
        check("but for those it covers", now().entries == listOf(TransferSettings.Entry("#minecraft:logs", 1)) + onItsWay.drop(1)) { now() }
        late.apply(player, empty.copy(face = RelDir.UP), -1, taken = 0)
        check("and none for another side", now().entries.isEmpty()) { now() }
        late.apply(player, empty, -1, taken = 1)
        check("rules deleted after the answer stay deleted", now().entries.isEmpty()) { now() }
        val nearlyFull = found(*Array(TransferSettings.MAX_RULES - 1) { entry(Items.DIRT, 1) })
        check("no more than the list has room for", nearlyFull == listOf(entry(LOG, 64))) { nearlyFull }
        check("nothing for a full list", found(*Array(TransferSettings.MAX_RULES) { entry(Items.DIRT, 1) }) == emptyList<TransferSettings.Entry>())
        val later = DetectRules.missing(stocked, TransferSettings(entries = listOf(TransferSettings.Entry("#minecraft:logs", 1))), level.registryAccess())
        check("a tag typed meanwhile counts as well", later == stocked.drop(1)) { later }
        val rest = found(entry(Items.COAL, 1), TransferSettings.Entry("#minecraft:logs", 1), entry(Items.IRON_SWORD, 1))
        check("it leaves out what an item or tag on the list matches", rest == listOf(entry(PLANKS, 64))) { rest }
        check("it finds no items while they are off", found(types = setOf(TransferType.FLUID)) == emptyList<TransferSettings.Entry>())
        tank.set(0, FluidResource.of(Fluids.LAVA), 1000)
        tank.set(1, FluidResource.of(Fluids.WATER), 1000)
        val fluids = found(TransferSettings.Entry("\$fluid:minecraft:water", 1000), types = setOf(TransferType.FLUID))
        check("it lists fluids when they are on", fluids == listOf(TransferSettings.Entry("\$fluid:minecraft:lava", 1000))) { fluids }
        // Too long for a rule, and too long for an id, which then has a hash.
        for (length in listOf(3000, 20_000)) {
            val named = DataComponentPatch.builder().set(DataComponents.CUSTOM_NAME, Component.literal("x".repeat(length))).build()
            tank.set(0, FluidResource.of(Fluids.LAVA.builtInRegistryHolder(), named), 1000)
            val none = found(TransferSettings.Entry("\$fluid:minecraft:water", 1), types = setOf(TransferType.FLUID))
            check("a fluid with $length letters of data gets no rule, not one for any lava", none == emptyList<TransferSettings.Entry>()) { none.toString().take(200) }
        }
        val named = DataComponentPatch.builder().set(DataComponents.CUSTOM_NAME, Component.literal("short")).build()
        tank.set(0, FluidResource.of(Fluids.LAVA.builtInRegistryHolder(), named), 1000)
        val exact = found(TransferSettings.Entry("\$fluid:minecraft:water", 1), types = setOf(TransferType.FLUID))?.singleOrNull()?.fluidMatcher(level.registryAccess())
        check("one with data that fits gets a rule for just that", exact != null && exact(FluidStacks.idOf(FluidStack(Fluids.LAVA.builtInRegistryHolder(), 1, named))) && !exact("minecraft:lava"))
        tank.set(1, FluidResource.of(Fluids.LAVA), 1000)
        val lastOne = found(*others, *dirt, TransferSettings.Entry("minecraft:stone", 1), types = setOf(TransferType.FLUID))
        check("also when there is room for just one", lastOne == listOf(TransferSettings.Entry("\$fluid:minecraft:lava", 1000))) { lastOne }
        val both = found(types = setOf(TransferType.FLUID))
        check("with the plain fluid in the block only its rule is added", both == listOf(TransferSettings.Entry("\$fluid:minecraft:lava", 1000))) { both }
        check("a player can't look again right away", DetectRules.mayLook(player) && !DetectRules.mayLook(player))
        net.target.clearContent()
        SmokeScenarios.place(level, net.targetPos, Blocks.BARREL.defaultBlockState())
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        check("it finds nothing once the card is taken out", menu.detect(player) == null)
        menu.removed(player)
        player.containerMenu = player.inventoryMenu
        NodeCardEdit.reset()
    }

    /** Another card can end up in the hand while the screen is open. */
    private fun settingsInHand(net: LiveNetwork) {
        val player = FakePlayerFactory.getMinecraft(net.level)
        val first = card(TransferSettings(interval = 7))
        val second = card(TransferSettings(interval = 9))
        player.setItemInHand(InteractionHand.MAIN_HAND, first)
        val menu = AdvancedTransferCardMenu(AnMenus.ADVANCED_TRANSFER_CARD, 93, player.inventory, InteractionHand.MAIN_HAND, TransferCardOpenData(TransferSettings(), -1, null))
        check("a card in hand can be set up", menu.stillValid(player))
        player.setItemInHand(InteractionHand.MAIN_HAND, second)
        check("its screen closes when another card is in hand", !menu.stillValid(player))
        menu.apply(player, TransferSettings(interval = 50), -1)
        check("the other card keeps its settings", TransferSettings.of(second).interval == 9 && TransferSettings.of(first).interval == 7) { TransferSettings.of(second) }
        player.setItemInHand(InteractionHand.MAIN_HAND, first)
        menu.apply(player, TransferSettings(interval = 50), -1)
        check("the card it was opened for is set up", TransferSettings.of(first).interval == 50)
        menu.removed(player)
        player.inventory.clearContent()
    }

    /** A Card Programmer copies the channel as it is, where all channels, white and red are three different ones. */
    private fun programmed(net: LiveNetwork) {
        val player = FakePlayerFactory.getMinecraft(net.level)
        val channels = listOf(ChannelFilter.All, ChannelFilter.Color(DyeColor.WHITE), ChannelFilter.Color(DyeColor.RED))
        for (from in channels) for (before in channels) {
            player.inventory.clearContent()
            player.inventory.selectedSlot = 0
            val template = card(TransferSettings()).also { TransferCard.setChannelFilter(it, from) }
            player.inventory.setItem(0, ItemStack(ModItems.CARD_PROGRAMMER).also { CardProgrammerItem.setTemplate(it, template) })
            player.inventory.setItem(9, card(TransferSettings()).also { TransferCard.setChannelFilter(it, before) })
            val menu = CardProgrammerMenu(94, player.inventory, InteractionHand.MAIN_HAND)
            menu.quickMoveStack(player, menu.slots.indexOfFirst { it.container === player.inventory && it.containerSlot == 9 })
            val now = TransferCard.getChannelFilter(player.inventory.getItem(9))
            check("a Card Programmer copies the channel ${from.toNbtInt()} over ${before.toNbtInt()}", now == from) { now.toNbtInt() }
        }

        /** What becomes of [card] when it is put through a programmer with [template]. */
        fun put(template: ItemStack, card: ItemStack): ItemStack {
            player.inventory.clearContent()
            player.inventory.setItem(0, ItemStack(ModItems.CARD_PROGRAMMER).also { CardProgrammerItem.setTemplate(it, template) })
            player.inventory.setItem(9, card)
            val menu = CardProgrammerMenu(94, player.inventory, InteractionHand.MAIN_HAND)
            menu.quickMoveStack(player, menu.slots.indexOfFirst { it.container === player.inventory && it.containerSlot == 9 })
            return player.inventory.getItem(9)
        }
        val transfer = TransferSettings(TransferMode.STOCK, CraftMode.MISSING, 40, RelDir.UP, redstone = 1, roundRobin = true, entries = listOf(entry(PLANKS, 50)))
        val copied = put(card(transfer), card(TransferSettings(interval = 7)))
        check("a Card Programmer copies an Advanced Transfer Card's settings", TransferSettings.of(copied) == transfer) { TransferSettings.of(copied) }
        check("also when nothing is set", put(card(TransferSettings()), card(transfer)).get(TransferSettings.COMPONENT) == null)
        fun crafting(item: Item, settings: CraftingCardSettings) = ItemStack(item).also { CraftingCardSettings.set(it, settings) }
        val plain = CraftingCardSettings(listOf("a", "b"))
        val advanced = CraftingCardSettings(listOf("c"), true, "smelting", RelDir.UP, RelDir.DOWN, true)
        check("and a Crafting Card's", CraftingCardSettings.of(put(crafting(AnItems.CRAFTING_CARD, plain), ItemStack(AnItems.CRAFTING_CARD))) == plain)
        check("and an Advanced Crafting Card's", CraftingCardSettings.of(put(crafting(AnItems.ADVANCED_CRAFTING_CARD, advanced), ItemStack(AnItems.ADVANCED_CRAFTING_CARD))) == advanced)
        check("a plain one takes just the recipes of an advanced one", CraftingCardSettings.of(put(crafting(AnItems.ADVANCED_CRAFTING_CARD, advanced), crafting(AnItems.CRAFTING_CARD, plain))) == CraftingCardSettings(listOf("c")))
        check("an advanced one takes those of a plain one", CraftingCardSettings.of(put(crafting(AnItems.CRAFTING_CARD, plain), crafting(AnItems.ADVANCED_CRAFTING_CARD, advanced))) == plain)
        fun dropped(from: CraftingCardSettings, to: Item) = AddonCard.copySettings(crafting(AnItems.ADVANCED_CRAFTING_CARD, from), ItemStack(to), false)?.string
        val told = listOf(dropped(advanced, AnItems.CRAFTING_CARD), dropped(CraftingCardSettings(extractFace = RelDir.UP), AnItems.CRAFTING_CARD), dropped(plain, AnItems.CRAFTING_CARD), dropped(advanced, AnItems.ADVANCED_CRAFTING_CARD))
        check("the player is told what was left out", told == listOf("Not copied to the Crafting Card: sides, recipe label, Parallel", "Not copied to the Crafting Card: sides", null, null)) { told }
        player.inventory.clearContent()
    }

    private fun takenOut(net: LiveNetwork) {
        net.node.setStack(Direction.UP, 0, card(TransferSettings()))
        net.run(3)
        check("a card in the node works", net.node.runtime(Direction.UP, 0) != null)
        val taken = net.node.removeItem(UP_SLOT, 1)
        net.run(3)
        check("a card a hopper took out stops", taken.count == 1 && net.node.runtime(Direction.UP, 0) == null)
    }

    private fun moves(net: LiveNetwork) {
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 64))
        net.storage.setItem(1, ItemStack(Items.DIRT, 64))
        net.node.setStack(Direction.UP, 0, card(TransferSettings(TransferMode.STOCK, interval = 1, entries = listOf(entry(Items.COBBLESTONE, 10)))))
        check("stock brings the set amount", net.runUntil(40) { net.target.count(Items.COBBLESTONE) >= 10 })
        net.run(30)
        check("stock stops at the set amount", net.target.count(Items.COBBLESTONE) == 10 && net.storage.count(Items.COBBLESTONE) == 54) { net.target.count(Items.COBBLESTONE) }

        net.node.setStack(Direction.UP, 0, card(TransferSettings(TransferMode.INSERT, interval = 1, entries = listOf(entry(Items.COBBLESTONE, 1)))))
        check("insert brings all of the listed item", net.runUntil(40) { net.target.count(Items.COBBLESTONE) == 64 })
        check("insert leaves other items", net.storage.count(Items.DIRT) == 64 && net.target.count(Items.DIRT) == 0)

        net.target.setItem(5, ItemStack(Items.DIAMOND, 3))
        net.node.setStack(Direction.UP, 0, card(TransferSettings(TransferMode.EXTRACT, interval = 1, entries = listOf(entry(Items.DIAMOND, 1)))))
        check("extract takes the listed item", net.runUntil(40) { net.storage.count(Items.DIAMOND) == 3 })
        check("extract leaves other items", net.target.count(Items.COBBLESTONE) == 64)
        net.node.setStack(Direction.UP, 0, card(TransferSettings(TransferMode.EXTRACT, interval = 1)))
        check("extract without items takes everything", net.runUntil(40) { net.target.isEmpty && net.storage.count(Items.COBBLESTONE) == 64 })

        rules(net)
        refusals(net)
        refusedExtracts(net)
        extractsByPriority(net)
        roundRobinTargets(net)
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 64))
        net.storage.setItem(1, ItemStack(Items.DIRT, 64))
        slowMachines(net)

        val blue = card(TransferSettings(TransferMode.INSERT, interval = 1, entries = listOf(entry(Items.DIRT, 1))))
        CardChannel.set(blue, DyeColor.BLUE)
        net.node.setStack(Direction.UP, 0, blue)
        net.run(20)
        check("another channel's storage is left alone", net.target.isEmpty)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.storage.clearContent()
        wholeChests(net)
    }

    /** What the block has refused for long is offered less often, but always again. */
    private fun refusals(net: LiveNetwork) {
        val plain = ItemStack(ModItems.TRANSFER_CARD).also {
            TransferCard.setMode(it, TransferCard.Companion.Mode.EXPORT)
            TransferCard.setFilterRules(it, listOf("minecraft:*"))
            TransferCard.setTickInterval(it, 1)
        }
        val advanced = card(TransferSettings(TransferMode.INSERT, interval = 1, entries = listOf(TransferSettings.Entry("minecraft:*", 1))))
        for ((name, card) in listOf("a plain card" to plain, "an advanced card" to advanced)) {
            net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
            net.storage.clearContent()
            for (i in 0 until net.target.containerSize) net.target.setItem(i, ItemStack(Items.DIRT, 64))
            net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 64))
            net.node.setStack(Direction.UP, 0, card)
            net.run(1500)
            net.target.setItem(0, ItemStack(Items.COAL, 1))
            net.storage.setItem(1, ItemStack(Items.COAL, 8))
            check("$name brings what is new right away", net.runUntil(40) { net.target.count(Items.COAL) == 9 }) { net.target.count(Items.COAL) }
            net.target.setItem(1, ItemStack.EMPTY)
            check("$name brings what was refused before within 30 seconds", net.runUntil(610) { net.target.count(Items.COBBLESTONE) == 64 }) { net.target.count(Items.COBBLESTONE) }
        }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.target.clearContent()
        net.storage.clearContent()

        // A furnace shows other slots at its bottom than at its side. A search that takes many ticks still gets to both.
        val barrel = net.level.getBlockState(net.storagePos)
        val beside = net.storagePos.north()
        net.level.removeBlock(net.storagePos, false)
        SmokeScenarios.place(net.level, net.storagePos, Blocks.FURNACE.defaultBlockState())
        SmokeScenarios.place(net.level, beside, ModBlocks.NODE.defaultBlockState())
        SmokeScenarios.place(net.level, net.origin.north().east(), ModBlocks.NODE.defaultBlockState())
        (net.level.getBlockEntity(beside) as NodeBlockEntity).setStack(Direction.SOUTH, 0, ItemStack(ModItems.STORAGE_CARD))
        NodeConnectionHelper.propagateNetworkId(net.level, net.origin)
        net.run(20)
        check("both sides of a furnace are on the network", NetworkDiscovery.discoverNetwork(net.level, net.nodePos).storageCards.size == 2)
        for ((name, card) in listOf("a plain card" to plain, "an advanced card" to advanced)) for (micros in listOf(1, 100)) {
            val before = ServerPolicy.current
            ServerPolicy.update(before.copy(transferCardSearchMicrosPerTick = micros))
            try {
                net.storage.setItem(1, ItemStack(Items.COAL, 5))
                net.storage.setItem(2, ItemStack(Items.IRON_INGOT, 7))
                net.node.setStack(Direction.UP, 0, card.copy())
                check("$name takes from both sides with $micros µs a tick", net.runUntil(200) { net.target.count(Items.COAL) == 5 && net.target.count(Items.IRON_INGOT) == 7 }) {
                    "${net.target.count(Items.COAL)} coal, ${net.target.count(Items.IRON_INGOT)} iron"
                }
            } finally { ServerPolicy.update(before) }
            net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
            net.target.clearContent()
        }
        net.level.removeBlock(beside, false)
        net.level.removeBlock(net.origin.north().east(), false)
        net.level.removeBlock(net.storagePos, false)
        SmokeScenarios.place(net.level, net.storagePos, barrel)
        net.run(5)

        // With the shortest search a tick, every pass takes many.
        val before = ServerPolicy.current
        ServerPolicy.update(before.copy(transferCardSearchMicrosPerTick = 1))
        try {
            val items = listOf(Items.DIRT, Items.STONE, Items.GRAVEL, Items.SAND, Items.CLAY, Items.OAK_LOG, Items.BRICKS, Items.GLASS)
            items.forEachIndexed { i, item -> net.storage.setItem(i, ItemStack(item, 64)) }
            net.storage.setItem(20, ItemStack(Items.EMERALD, 9))
            net.node.setStack(Direction.UP, 0, card(TransferSettings(TransferMode.STOCK, interval = 100, entries = listOf(
                TransferSettings.Entry("/minecraft:(dirt|stone|gravel|sand|clay|oak_log|bricks|glass)/", 100), entry(Items.EMERALD, 5), TransferSettings.Entry("/minecraft:emerald.*/", 7)))))
            check("a slow search stocks every rule", net.runUntil(1200) { net.target.count(Items.EMERALD) == 7 && items.sumOf { net.target.count(it) } == 100 }) {
                "${net.target.count(Items.EMERALD)} emeralds, ${items.sumOf { net.target.count(it) }} others"
            }
            net.run(300)
            check("and no more than that", net.target.count(Items.EMERALD) == 7 && items.sumOf { net.target.count(it) } == 100)

            net.node.setStack(Direction.UP, 0, ItemStack(ModItems.TRANSFER_CARD).also {
                TransferCard.setMode(it, TransferCard.Companion.Mode.EXPORT)
                TransferCard.setFilterRules(it, listOf("minecraft:nothing*"))
                TransferCard.setTickInterval(it, 200)
            })
            net.run(210)
            net.node.setStack(Direction.UP, 0, net.node.getStack(Direction.UP, 0).copy().also { TransferCard.setFilterRules(it, emptyList()) })
            net.run(300)
            val due = net.node.transferStatus().firstNotNullOf { Regex("due in (\\d+)t").find(it) }.groupValues[1].toInt()
            check("a card that lost its rules keeps to its interval", due > 1) { due }
        } finally { ServerPolicy.update(before) }

        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.target.clearContent()
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 64))
        net.storage.setItem(1, ItemStack(Items.DIRT, 64))
    }

    /** Imports keep to the priority of the Storage Cards, also while a search goes on over many ticks, and use every card. */
    private fun extractsByPriority(net: LiveNetwork) {
        val storageNode = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        val below = net.origin.east().below()
        fun storageCard(priority: Int, vararg rules: String) = ItemStack(ModItems.STORAGE_CARD).also {
            StorageCard.setPriority(it, priority)
            StorageCard.setFilterRules(it, rules.toList())
        }
        val plain = ItemStack(ModItems.TRANSFER_CARD).also { TransferCard.setTickInterval(it, 1) }
        val advanced = card(TransferSettings(TransferMode.EXTRACT, interval = 1))
        SmokeScenarios.place(net.level, below, Blocks.BARREL.defaultBlockState())
        val low = net.level.getBlockEntity(below) as Container
        for ((name, card) in listOf("a plain card" to plain, "an advanced card" to advanced)) for (micros in listOf(1, 100)) {
            val before = ServerPolicy.current
            ServerPolicy.update(before.copy(transferCardSearchMicrosPerTick = micros))
            try {
                for (c in listOf(net.target, net.storage, low)) c.clearContent()
                val junk = listOf(Items.BEDROCK, Items.BARRIER, Items.STICK, Items.BOWL, Items.STRING, Items.FEATHER)
                junk.forEachIndexed { i, item -> net.target.setItem(i, ItemStack(item, 5)) }
                val takes = listOf("minecraft:coal", "minecraft:iron_ingot")
                storageNode.setStack(Direction.UP, 0, storageCard(10, *takes.toTypedArray()))
                storageNode.setStack(Direction.DOWN, 0, storageCard(0, *takes.toTypedArray()))
                net.run(5)
                net.node.setStack(Direction.UP, 0, card.copy())
                repeat(300) { n ->
                    val slot = 6 + n * 7 % 21
                    if (net.target.getItem(slot).isEmpty) net.target.setItem(slot, ItemStack(if (n % 2 == 0) Items.COAL else Items.IRON_INGOT, 3))
                    net.run(1)
                }
                check("$name fills the first storage only with $micros µs a tick", net.storage.count(Items.COAL) > 0 && net.storage.count(Items.IRON_INGOT) > 0 && low.isEmpty) {
                    "${net.storage.count(Items.COAL)} coal, ${low.count(Items.COAL) + low.count(Items.IRON_INGOT)} in the other"
                }

                net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
                for (c in listOf(net.target, net.storage, low)) c.clearContent()
                storageNode.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
                storageNode.setStack(Direction.UP, 0, storageCard(0, "minecraft:coal"))
                storageNode.setStack(Direction.UP, 1, storageCard(0, "minecraft:iron_ingot"))
                net.run(5)
                net.target.setItem(0, ItemStack(Items.COAL, 9))
                net.target.setItem(1, ItemStack(Items.IRON_INGOT, 9))
                net.node.setStack(Direction.UP, 0, card.copy())
                check("$name uses both Storage Cards on one side with $micros µs a tick", net.runUntil(100) { net.target.isEmpty && net.storage.count(Items.IRON_INGOT) == 9 }) {
                    "${net.storage.count(Items.COAL)} coal, ${net.storage.count(Items.IRON_INGOT)} iron"
                }
                storageNode.setStack(Direction.UP, 1, ItemStack.EMPTY)
                net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
            } finally { ServerPolicy.update(before) }
        }
        net.level.removeBlock(below, false)
        storageNode.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))
        net.target.clearContent()
        net.storage.clearContent()
        net.run(5)
    }

    /** Also with a search that takes many ticks, a round robin asks all targets each time and takes the slots in turn. */
    private fun roundRobinTargets(net: LiveNetwork) {
        val storage = PlatformServices.storage
        var micros = 1L
        val pass = OfferPass({ micros * 1000L })
        val cursor = ScanCursor().also { it.refusals = Refusals(pass) { 0L } }
        fun handle(pos: BlockPos) = storage.getItemStorage(net.level, pos, Direction.DOWN)!!
        net.target.clearContent()
        net.target.setItem(0, ItemStack(Items.COAL, 1))
        val asked = HashSet<Int>()
        var next = 0
        fun run(targets: Int, takes: Boolean): Long {
            pass.begin(PlatformServices.modState.tickCount)
            cursor.refusals!!.movingInto(this, null)
            val result = storage.moveItemsRoundRobin(handle(net.targetPos), targets, { i -> RoundRobinTarget({ handle(net.storagePos) }, { asked += i; takes }, i) }, { true }, 8192L, cursor, next, 16)
            next = result.nextIndex
            return result.moved
        }
        val counts = List(5) {
            asked.clear()
            do {
                run(160, takes = false)
                net.run(1)
            } while (pass.unfinished)
            asked.size
        }
        check("a round-robin asks every Storage Card on each pass", counts.all { it == 160 }) { counts }

        micros = 50_000L
        net.target.setItem(0, ItemStack(Items.COAL, 64))
        net.target.setItem(1, ItemStack(Items.COAL, 64))
        net.target.setItem(2, ItemStack(Items.IRON_INGOT, 64))
        net.run(1)
        run(1, takes = true)
        check("a round-robin that has the time empties the block", net.target.isEmpty && net.storage.count(Items.COAL) == 128 && net.storage.count(Items.IRON_INGOT) == 64)
        net.storage.clearContent()
    }

    /** The same the other way round, also with the shortest search a tick. */
    private fun refusedExtracts(net: LiveNetwork) {
        fun plain(roundRobin: Boolean, rule: String?) = ItemStack(ModItems.TRANSFER_CARD).also {
            TransferCard.setRoundRobin(it, roundRobin)
            TransferCard.setFilterRules(it, listOfNotNull(rule))
            TransferCard.setTickInterval(it, 1)
        }
        fun advanced(roundRobin: Boolean, rule: String?) =
            card(TransferSettings(TransferMode.EXTRACT, interval = 1, roundRobin = roundRobin, entries = listOfNotNull(rule?.let { TransferSettings.Entry(it, 1) })))
        for (micros in listOf(1, 100)) for (roundRobin in listOf(false, true)) for ((kind, make) in listOf("plain" to ::plain, "advanced" to ::advanced)) {
            val name = "a $kind card's ${if (roundRobin) "round-robin" else "extract"} with $micros µs a tick"
            val before = ServerPolicy.current
            ServerPolicy.update(before.copy(transferCardSearchMicrosPerTick = micros))
            try {
                net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
                net.target.clearContent()
                for (i in 0 until net.storage.containerSize) net.storage.setItem(i, ItemStack(Items.DIRT, 64))
                net.storage.setItem(26, ItemStack(Items.COAL, 1))
                net.target.setItem(3, ItemStack(Items.COBBLESTONE, 40))
                net.target.setItem(9, ItemStack(Items.STONE, 30))
                net.node.setStack(Direction.UP, 0, make(roundRobin, null))
                net.run(1500)
                net.target.setItem(20, ItemStack(Items.COAL, 8))
                check("$name takes what is new right away", net.runUntil(120) { net.storage.count(Items.COAL) == 9 }) { net.storage.count(Items.COAL) }
                net.storage.setItem(0, ItemStack.EMPTY)
                net.storage.setItem(1, ItemStack.EMPTY)
                check("$name takes what was refused before", net.runUntil(660) { net.target.isEmpty } &&
                    net.storage.count(Items.COBBLESTONE) == 40 && net.storage.count(Items.STONE) == 30) { "${net.storage.count(Items.COBBLESTONE)}, ${net.storage.count(Items.STONE)}" }

                // One item is taken as soon as there is room, however long there was none.
                net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
                for (i in 0 until net.storage.containerSize) net.storage.setItem(i, ItemStack(Items.DIRT, 64))
                net.target.setItem(3, ItemStack(Items.COBBLESTONE, 40))
                net.node.setStack(Direction.UP, 0, make(roundRobin, "minecraft:cobblestone"))
                net.run(800)
                net.storage.setItem(0, ItemStack.EMPTY)
                check("$name of one item doesn't wait", net.runUntil(60) { net.storage.count(Items.COBBLESTONE) == 40 }) { net.storage.count(Items.COBBLESTONE) }
            } finally { ServerPolicy.update(before) }
        }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.target.clearContent()
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 64))
        net.storage.setItem(1, ItemStack(Items.DIRT, 64))
    }

    /** Runs [attempt] with the most move time the config allows, or a slow machine stops a run
     *  before it reaches the amount a run may move. */
    fun <T> inOneRun(attempt: () -> T): T {
        val before = ServerPolicy.current
        ServerPolicy.update(before.copy(maxItemMoveMsPerTickPerNetwork = 50, transferCardSearchMicrosPerTick = 50_000))
        return try { attempt() } finally { ServerPolicy.update(before) }
    }

    /** A barrel full of items moves in one run, with both cards and in both directions. */
    private fun wholeChests(net: LiveNetwork) {
        fun plain(mode: TransferCard.Companion.Mode) = ItemStack(ModItems.TRANSFER_CARD).also {
            TransferCard.setMode(it, mode)
            TransferCard.setFilterRules(it, listOf("minecraft:cobblestone"))
            TransferCard.setTickInterval(it, 1)
        }
        fun advanced(mode: TransferMode, roundRobin: Boolean = false) =
            card(TransferSettings(mode, interval = 1, roundRobin = roundRobin, entries = listOf(entry(Items.COBBLESTONE, 1))))
        for ((name, card, out) in listOf(
            Triple("insert", advanced(TransferMode.INSERT), true),
            Triple("extract", advanced(TransferMode.EXTRACT), false),
            Triple("round-robin", advanced(TransferMode.EXTRACT, roundRobin = true), false),
            Triple("a plain card's export", plain(TransferCard.Companion.Mode.EXPORT), true),
            Triple("a plain card's import", plain(TransferCard.Companion.Mode.IMPORT), false),
        )) {
            val (from, to) = if (out) net.storage to net.target else net.target to net.storage
            val all = from.containerSize * 64
            val whole = inOneRun {
                net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
                to.clearContent()
                for (i in 0 until from.containerSize) from.setItem(i, ItemStack(Items.COBBLESTONE, 64))
                net.node.setStack(Direction.UP, 0, card)
                net.runUntil(40) { to.count(Items.COBBLESTONE) > 0 }
                to.count(Items.COBBLESTONE) == all && from.isEmpty
            }
            check("$name moves a whole barrel in one run", whole) { to.count(Items.COBBLESTONE) }
        }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.storage.clearContent()
        net.target.clearContent()
    }

    /** A block that uses little of what it holds is filled less often, but never runs low. */
    private fun slowMachines(net: LiveNetwork) {
        /** Has the block use [amount] of the coal every 5 ticks. Returns the refills in 400 ticks and the least it held. */
        fun use(settings: TransferSettings, amount: Int): Pair<Int, Int> = inOneRun {
            net.storage.clearContent()
            net.target.clearContent()
            for (i in 0 until 27) net.storage.setItem(i, ItemStack(Items.COAL, 64))
            for (i in 1 until 27) net.target.setItem(i, ItemStack(Items.STICK, 64))
            net.recount()
            net.node.setStack(Direction.UP, 0, card(settings))
            net.runUntil(60) { net.target.count(Items.COAL) == 64 }
            var refills = 0
            var least = Int.MAX_VALUE
            repeat(400) { tick ->
                if (tick % 5 == 0) net.target.removeItem(0, amount)
                val before = net.target.count(Items.COAL)
                least = minOf(least, before)
                net.run(1)
                if (net.target.count(Items.COAL) > before) refills++
            }
            refills to least
        }
        val insert = TransferSettings(TransferMode.INSERT, interval = 5, entries = listOf(entry(Items.COAL, 1)))
        val slow = use(insert, 1)
        check("insert runs less often for a slow machine", slow.first in 18..24 && slow.second >= 58) { slow }
        val stock = use(insert.copy(mode = TransferMode.STOCK, entries = listOf(entry(Items.COAL, 64))), 1)
        check("stock does too", stock.first in 18..24 && stock.second >= 58) { stock }
        val tag = use(insert.copy(entries = listOf(TransferSettings.Entry("#minecraft:coals", 1))), 1)
        check("and so does a tag", tag.first in 18..24 && tag.second >= 58) { tag }
        val fast = use(insert, 20)
        check("a fast machine is filled every time", fast.first >= 78 && fast.second == 44) { fast }

        // One that was slow and gets fast is filled at the full rate again.
        use(insert, 1)
        net.target.removeItem(0, 40)
        net.runUntil(25) { net.target.count(Items.COAL) == 64 }
        net.target.removeItem(0, 40)
        check("the card speeds up when a machine uses more", net.runUntil(6) { net.target.count(Items.COAL) == 64 }) { net.target.count(Items.COAL) }

        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.target.clearContent()
        net.storage.clearContent()
        net.storage.setItem(1, ItemStack(Items.DIRT, 64))
    }

    /** Tags and patterns in place of an item. */
    private fun rules(net: LiveNetwork) {
        fun rule(rule: String, amount: Int) = TransferSettings.Entry(rule, amount)
        fun set(mode: TransferMode, vararg entries: TransferSettings.Entry) =
            net.node.setStack(Direction.UP, 0, card(TransferSettings(mode, interval = 1, entries = entries.toList())))
        val slow = TransferSettings.Entry("/(([a-z_:]+)+)+Z/", 1).matcher(net.level.registryAccess())
        val since = System.nanoTime()
        val matched = listOf(Items.OAK_LOG, Items.POLISHED_BLACKSTONE_PRESSURE_PLATE).count { slow(ItemStack(it)) }
        check("a pattern without end is given up on", matched == 0 && System.nanoTime() - since < 5_000_000_000L) { "$matched in ${(System.nanoTime() - since) / 1_000_000} ms" }
        val plain = TransferSettings.Entry("/minecraft:(oak|birch)_log/", 1).matcher(net.level.registryAccess())
        check("a usual pattern still works", plain(ItemStack(Items.OAK_LOG)) && plain(ItemStack(Items.BIRCH_LOG)) && !plain(ItemStack(Items.SPRUCE_LOG)))
        fun logs(c: Container) = c.count(Items.OAK_LOG) + c.count(Items.BIRCH_LOG)
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.OAK_LOG, 6))
        net.storage.setItem(1, ItemStack(Items.BIRCH_LOG, 20))
        net.storage.setItem(2, ItemStack(Items.DIRT, 64))
        set(TransferMode.STOCK, rule("#minecraft:logs", 10))
        net.run(40)
        check("a tag stocks its items together", logs(net.target) == 10 && logs(net.storage) == 16 && net.target.count(Items.DIRT) == 0) { "${logs(net.target)} logs" }
        set(TransferMode.INSERT, rule("#minecraft:logs", 1))
        check("insert brings everything in a tag", net.runUntil(40) { logs(net.target) == 26 } && net.target.count(Items.DIRT) == 0)
        net.target.setItem(20, ItemStack(Items.DIAMOND, 3))
        set(TransferMode.EXTRACT, rule("#minecraft:logs", 1), rule("#not a tag", 1))
        check("extract takes everything in a tag", net.runUntil(40) { logs(net.storage) == 26 })
        net.run(20)
        check("extract leaves what isn't in the tag", net.target.count(Items.DIAMOND) == 3)
        set(TransferMode.EXTRACT, rule("minecraft:*", 1))
        check("a pattern works too", net.runUntil(40) { net.target.isEmpty })

        // The options of the chests. The signal comes from a block on the node's free side.
        val signal = net.nodePos.south()
        val coal = ItemStack(Items.COAL, 4)
        fun powered(on: Boolean) = SmokeScenarios.place(net.level, signal, (if (on) Blocks.REDSTONE_BLOCK else Blocks.AIR).defaultBlockState())
        net.storage.clearContent()
        net.target.setItem(0, coal.copy())
        net.node.setStack(Direction.UP, 0, card(TransferSettings(TransferMode.EXTRACT, interval = 1, redstone = 2)))
        net.run(20)
        check("Active High waits for a signal", net.target.count(Items.COAL) == 4)
        powered(true)
        check("Active High runs with one", net.runUntil(40) { net.storage.count(Items.COAL) == 4 })
        net.target.setItem(0, coal.copy())
        net.node.setStack(Direction.UP, 0, card(TransferSettings(TransferMode.EXTRACT, interval = 1, redstone = 1)))
        net.run(20)
        check("Active Low waits while there is a signal", net.target.count(Items.COAL) == 4)
        powered(false)
        check("Active Low runs without one", net.runUntil(40) { net.storage.count(Items.COAL) == 8 })

        val second = net.origin.east().below()
        SmokeScenarios.place(net.level, second, Blocks.BARREL.defaultBlockState())
        val firstNode = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        firstNode.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        val other = net.level.getBlockEntity(second) as Container
        net.storage.clearContent()
        net.target.setItem(0, ItemStack(Items.COAL, 32))
        net.run(25)
        net.storage.clearContent()
        other.clearContent()
        net.target.setItem(0, ItemStack(Items.COAL, 32))
        net.node.setStack(Direction.UP, 0, card(TransferSettings(TransferMode.EXTRACT, interval = 1, roundRobin = true)))
        net.runUntil(40) { net.target.isEmpty }
        check("round-robin spreads a stack over the Storage Cards", net.storage.count(Items.COAL) == 16 && other.count(Items.COAL) == 16) {
            "${net.storage.count(Items.COAL)} and ${other.count(Items.COAL)}"
        }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        firstNode.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        other.clearContent()
        net.level.removeBlock(second, false)

        val ops = net.level.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        val old = TagParser.parseCompoundFully("{mode:STOCK,craft:1b,entries:[{slot:4,item:{id:\"minecraft:oak_log\"},amount:7}]}")
        check("a card saved with item slots keeps its items", TransferSettings.CODEC.parse(ops, old).getOrThrow() ==
            TransferSettings(TransferMode.STOCK, CraftMode.MISSING, entries = listOf(entry(Items.OAK_LOG, 7))))
        val mixed = TransferSettings(redstone = 1, roundRobin = true, entries = listOf(entry(LOG, 5), rule("#minecraft:logs", 7)))
        val saved = TransferSettings.CODEC.parse(ops, TransferSettings.CODEC.encodeStart(ops, mixed).getOrThrow()).getOrThrow()
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), net.level.registryAccess())
        TransferSettings.STREAM_CODEC.encode(buf, mixed)
        check("a tag survives saving and sending", saved == mixed && TransferSettings.STREAM_CODEC.decode(buf) == mixed) { saved }
        check("an empty or endless rule is dropped", TransferSettings(entries = listOf(rule("  ", 1), rule("x".repeat(TransferSettings.MAX_RULE_LENGTH + 1), 1))).sane().entries.isEmpty())
        net.storage.clearContent()
        net.storage.setItem(1, ItemStack(Items.DIRT, 64))
    }

    fun stockChanges(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build()
        val stock = TransferSettings(TransferMode.STOCK, CraftMode.ALWAYS, interval = 20, entries = listOf(entry(PLANKS, 8)))
        val diamonds = stock.copy(entries = listOf(entry(Items.DIAMOND, 8)))
        fun start(settings: TransferSettings, channel: DyeColor? = null) {
            val stack = card(settings)
            if (channel != null) TransferCard.setChannelFilter(stack, ChannelFilter.Color(channel))
            net.node.setStack(Direction.UP, 0, stack)
        }
        fun reset() {
            net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
            net.run(100)
            net.storage.clearContent()
            net.target.clearContent()
        }

        val set = ItemStack(ModItems.INSTRUCTION_SET)
        InstructionSet.setRecipe(set, listOf("minecraft:oak_log") + List(8) { "" }, "minecraft:oak_planks",
            outputCount = 4, outputStack = ItemStack(PLANKS, 4))
        (level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity).setItem(0, set)
        net.storage.setItem(0, ItemStack(LOG, 16))
        net.storage.setItem(1, ItemStack(PLANKS, 20).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("keep")) })
        net.run(100)
        start(stock)
        fun named(c: Container) = (0 until c.containerSize).map(c::getItem)
            .filter { it.`is`(PLANKS) && it.has(DataComponents.CUSTOM_NAME) }.sumOf { it.count }
        check("eight plain planks arrive in storage", net.runUntil(4000) { net.storage.count(PLANKS) == 28 })
        // A competing machine collects the plain output before the card's next pickup.
        for (i in 0 until net.storage.containerSize) {
            val stack = net.storage.getItem(i)
            if (stack.`is`(PLANKS) && !stack.has(DataComponents.CUSTOM_NAME)) net.storage.setItem(i, ItemStack.EMPTY)
        }
        net.recount()
        check("always craft replaces the missing output and leaves the named planks alone",
            net.runUntil(4000) { net.target.count(PLANKS) == 8 } && net.storage.count(LOG) == 12 && named(net.storage) == 20 && named(net.target) == 0) {
            "${named(net.target)} named at target, ${named(net.storage)} named in storage"
        }

        reset()
        net.storage.setItem(0, ItemStack(Items.DIAMOND, 12))
        net.recount()
        start(diamonds)
        net.run(1000)
        val problem = net.node.runtime(Direction.UP, 0)?.problem()?.title?.contents as? TranslatableContents
        check("always craft reports a missing recipe and leaves the stock alone",
            net.storage.count(Items.DIAMOND) == 12 && net.target.isEmpty && problem != null && CraftProblems.NO_RECIPE.title in problem.args) {
            "${net.target.count(Items.DIAMOND)} diamonds at target, ${net.storage.count(Items.DIAMOND)} in storage"
        }

        reset()
        val second = net.origin.east().below()
        SmokeScenarios.place(level, second, Blocks.BARREL.defaultBlockState())
        val blue = level.getBlockEntity(second) as Container
        val node = level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        node.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD).also { CardChannel.set(it, DyeColor.RED) })
        node.setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD).also { CardChannel.set(it, DyeColor.BLUE) })
        for (reload in listOf(false, true)) {
            net.storage.setItem(0, ItemStack(LOG, 16))
            blue.setItem(0, ItemStack(PLANKS, 20))
            net.run(100)
            start(stock, DyeColor.RED)
            check("the order on red consumed two logs", net.runUntil(4000) { net.storage.count(LOG) == 14 })
            start(stock, DyeColor.BLUE)
            if (reload) net.reload(net.nodePos)
            check("switching channels keeps the result on red and crafts again on blue (reload=$reload)",
                net.runUntil(4000) { net.target.count(PLANKS) == 8 } && net.storage.count(PLANKS) == 8 && blue.count(PLANKS) == 20) {
                "${net.target.count(PLANKS)} at target, ${net.storage.count(PLANKS)} on red, ${blue.count(PLANKS)} on blue"
            }
            reset()
            blue.clearContent()
        }

        net.storage.setItem(0, ItemStack(Items.DIAMOND, 12))
        net.run(100)
        net.recount()
        start(diamonds.copy(craft = CraftMode.MISSING), DyeColor.BLUE)
        net.run(1000)
        check("craft missing on blue leaves diamonds with no recipe on red",
            net.storage.count(Items.DIAMOND) == 12 && net.target.isEmpty && blue.isEmpty) {
            "${net.target.count(Items.DIAMOND)} diamonds at target, ${net.storage.count(Items.DIAMOND)} on red, ${blue.count(Items.DIAMOND)} on blue"
        }

        reset()
        blue.clearContent()
        node.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        savedVariant(net)
        reset()
        val recipe = ItemStack(ModItems.INSTRUCTION_SET)
        InstructionSet.setRecipe(recipe, listOf("minecraft:paper", "minecraft:gunpowder", "minecraft:firework_star") + List(6) { "" },
            "minecraft:firework_rocket", outputCount = 3, metadataAny = true)
        (level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity).setItem(0, recipe)
        net.storage.setItem(0, ItemStack(Items.PAPER, 2))
        net.storage.setItem(1, ItemStack(Items.GUNPOWDER, 2))
        net.storage.setItem(2, ItemStack(Items.FIREWORK_STAR))
        net.storage.setItem(3, ItemStack(Items.FIREWORK_STAR).also { it.set(DataComponents.FIREWORK_EXPLOSION, FireworkExplosion.DEFAULT) })
        net.run(100)
        start(stock.copy(entries = listOf(entry(Items.FIREWORK_ROCKET, 6))))
        check("metadata any brings both kinds of rockets from one order",
            net.runUntil(4000) { net.target.count(Items.FIREWORK_ROCKET) == 6 } &&
                !ItemStack.isSameItemSameComponents(net.target.getItem(0), net.target.getItem(1)) && net.target.getItem(1).count == 3) {
            "${net.storage.count(Items.FIREWORK_ROCKET)} stored, ${net.target.count(Items.FIREWORK_ROCKET)} delivered"
        }
        net.clear()
    }

    private fun savedVariant(net: LiveNetwork) {
        val (plain, longer) = net.rocketRecipes(slot = 0)
        val recipes = net.level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity
        recipes.setItem(0, ItemStack.EMPTY)
        net.storage.setItem(0, plain.copy())
        net.storage.setItem(1, ItemStack(Items.PAPER))
        net.storage.setItem(2, ItemStack(Items.GUNPOWDER, 2))
        net.run(100)
        net.node.setStack(Direction.UP, 0, card(TransferSettings(TransferMode.STOCK, CraftMode.ALWAYS,
            interval = 20, entries = listOf(entry(Items.FIREWORK_ROCKET, 3)))))
        check("a plain rule orders the only rocket recipe", net.runUntil(4000) { net.storage.count(Items.GUNPOWDER) == 0 })
        for (i in 0 until net.target.containerSize) net.target.setItem(i, ItemStack(Items.DIRT, 64))
        check("the longer rockets wait in storage", net.runUntil(4000) { net.storage.count(Items.FIREWORK_ROCKET) == 6 }) {
            "${net.storage.count(Items.FIREWORK_ROCKET)} stored, ${net.node.runtime(Direction.UP, 0)?.problem()}"
        }
        net.run(100)
        recipes.setItem(1, ItemStack.EMPTY)
        net.reload(net.nodePos)
        net.target.clearContent()
        check("the card remembers which rockets it ordered after reload without the recipe",
            net.runUntil(400) { net.target.count(Items.FIREWORK_ROCKET) == 3 } &&
                ItemStack.matches(net.target.getItem(0), longer) && ItemStack.matches(net.storage.getItem(0), plain))
    }

    private fun crafts(net: LiveNetwork) {
        net.storage.setItem(0, ItemStack(LOG, 16))
        val stock = TransferSettings(TransferMode.STOCK, interval = 1, entries = listOf(entry(PLANKS, 10)))
        net.node.setStack(Direction.UP, 0, card(stock))
        net.run(30)
        check("without crafting nothing is ordered", net.storage.count(LOG) == 16 && net.node.runtime(Direction.UP, 0)?.problem() == null)
        net.node.setStack(Direction.UP, 0, card(stock.copy(craft = CraftMode.MISSING)))
        net.run(10)
        check("a missing CPU is reported", net.node.runtime(Direction.UP, 0)?.problem() != null)
        net.placeCpu()
        check("the missing items are crafted and brought", net.runUntil(4000) { net.target.count(PLANKS) == 10 }) {
            "${net.target.count(PLANKS)} planks, ${net.storage.count(LOG)} logs, ${net.node.runtime(Direction.UP, 0)?.problem()?.title?.string}"
        }
        net.run(100)
        check("only what is missing is crafted", net.storage.count(LOG) == 13 && net.storage.count(PLANKS) == 2 && net.target.count(PLANKS) == 10) {
            "${net.storage.count(LOG)} logs, ${net.storage.count(PLANKS)} planks left"
        }
        check("no problem is left", net.node.runtime(Direction.UP, 0)?.problem() == null)

        fun state() = "${net.storage.count(LOG)} logs, ${net.storage.count(PLANKS)} planks, ${net.target.count(PLANKS)} brought"
        fun reset(logs: Int) {
            net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
            net.storage.clearContent()
            net.target.clearContent()
            net.storage.setItem(0, ItemStack(LOG, logs))
            net.storage.setItem(1, ItemStack(PLANKS, 20))
        }
        // The network only counts once a second, so this is before it noticed the planks.
        for (moment in 0..4) {
            reset(16)
            net.storage.setItem(1, ItemStack.EMPTY)
            net.run(41 + 4 * moment)
            net.storage.setItem(1, ItemStack(PLANKS, 20))
            net.node.setStack(Direction.UP, 0, card(stock.copy(craft = CraftMode.MISSING)))
            check("planks that just came in are brought", net.runUntil(60) { net.target.count(PLANKS) == 10 }, ::state)
            net.run(40)
            check("and none are crafted", net.storage.count(LOG) == 16, ::state)
        }
        // Right after the last order, whose CPU isn't done yet.
        reset(16)
        net.node.setStack(Direction.UP, 0, card(stock.copy(craft = CraftMode.ALWAYS)))
        check("always craft makes what storage has", net.runUntil(4000) { net.target.count(PLANKS) == 10 }, ::state)
        net.run(100)
        check("and leaves that in storage", net.storage.count(LOG) == 13 && net.storage.count(PLANKS) == 22, ::state)
        // Planks with a name are planks too, but not the ones that were made.
        reset(16)
        val named = ItemStack(PLANKS, 20).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("keep")) }
        net.storage.setItem(1, ItemStack(Items.DIRT))
        net.storage.setItem(2, named.copy())
        net.run(100)
        net.node.setStack(Direction.UP, 0, card(stock.copy(craft = CraftMode.ALWAYS)))
        fun kept(c: Container) = (0 until c.containerSize).map(c::getItem).filter { it.`is`(PLANKS) && it.has(DataComponents.CUSTOM_NAME) }.sumOf { it.count }
        check("always craft brings what was made", net.runUntil(4000) { net.target.count(PLANKS) == 10 } && kept(net.target) == 0 && kept(net.storage) == 20) { "${state()}, ${kept(net.target)} of them named" }
        // Three of the four planks a log makes are left each time, they are used up before the next craft.
        reset(3)
        net.run(1)
        val one = TransferSettings(TransferMode.INSERT, CraftMode.ALWAYS, interval = 1, entries = listOf(entry(PLANKS, 1)))
        net.node.setStack(Direction.UP, 0, card(one))
        check("always craft brings all a recipe makes", net.runUntil(6000) { net.target.count(PLANKS) == 12 } && net.storage.count(PLANKS) == 20, ::state)

        for (mode in listOf(CraftMode.MISSING, CraftMode.ALWAYS)) {
            reset(16)
            net.storage.setItem(1, ItemStack.EMPTY)
            net.run(100)
            net.node.setStack(Direction.UP, 0, card(stock.copy(craft = mode)))
            // The CPU may still be busy with the last one.
            check("$mode has an order running", net.runUntil(4000) { net.storage.count(LOG) == 13 }, ::state)
            net.reloadCpu()
            check("$mode gets what a reloaded CPU makes", net.runUntil(4000) { net.target.count(PLANKS) == 10 } && net.storage.count(LOG) == 13, ::state)
            net.target.clearContent()
            check("$mode orders again after that", net.runUntil(4000) { net.target.count(PLANKS) == 10 } && net.storage.count(LOG) in 10..11, ::state)
        }

        // Until its ingredients come, however slow a card with nothing to move gets otherwise.
        reset(16)
        net.storage.clearContent()
        net.run(100)
        net.node.setStack(Direction.UP, 0, card(stock.copy(craft = CraftMode.MISSING, interval = 20)))
        net.run(200)
        check("a card waits for ingredients", net.node.runtime(Direction.UP, 0)?.problem() != null)
        net.storage.setItem(0, ItemStack(LOG, 16))
        check("and orders soon after they came", net.runUntil(45) { NetworkDiscovery.discoverNetwork(net.level, net.nodePos).cpus.any { it.isBusy } }, ::state)
        check("and brings the craft", net.runUntil(4000) { net.target.count(PLANKS) == 10 }, ::state)
        net.runUntil(1000) { NetworkDiscovery.discoverNetwork(net.level, net.nodePos).cpus.none { it.isBusy } }

        // A second CPU, so that nothing but the card itself keeps it from ordering twice.
        val cpu = net.origin.below()
        SmokeScenarios.place(net.level, cpu.west(), ModBlocks.CRAFTING_STORAGE.defaultBlockState())
        SmokeScenarios.place(net.level, cpu, ModBlocks.CRAFTING_CORE.defaultBlockState())
        net.run(40)
        check("there are two CPUs", NetworkDiscovery.discoverNetwork(net.level, net.nodePos).cpus.size == 2)
        val both = NetworkDiscovery.discoverNetwork(net.level, net.nodePos)
        val original = both.copy(cpus = both.cpus.filterNot { it.pos == cpu })
        val wait = CpuWait()
        val now = net.level.gameTime
        wait.start(net.level, original, now)
        check("an unchanged rejected CPU does not trigger a new plan", wait.mustWait(net.level, original, now + 1))
        check("a newly connected CPU gets a chance immediately", !wait.mustWait(net.level, both, now + 1))
        check("a changed recipe gets another chance within two seconds", !wait.mustWait(net.level, original, now + 40))
        for (mode in listOf(CraftMode.MISSING, CraftMode.ALWAYS)) {
            reset(16)
            net.storage.setItem(1, ItemStack.EMPTY)
            net.run(100)
            net.node.setStack(Direction.UP, 0, card(stock.copy(craft = mode)))
            check("$mode has an order running before the node reloads", net.runUntil(4000) { net.storage.count(LOG) == 13 }, ::state)
            net.reload(net.nodePos)
            check("$mode gets what was ordered before", net.runUntil(4000) { net.target.count(PLANKS) == 10 }, ::state)
            net.run(300)
            check("$mode doesn't order it again", net.storage.count(LOG) == 13 && net.storage.count(PLANKS) == 2, ::state)
        }
        // An order from before that is cancelled gives nothing, and storage isn't used in its place.
        reset(16)
        net.run(100)
        net.node.setStack(Direction.UP, 0, card(stock.copy(craft = CraftMode.ALWAYS)))
        check("an order runs before the node reloads", net.runUntil(4000) { net.storage.count(LOG) == 13 }, ::state)
        net.reload(net.nodePos)
        net.run(45)
        val busy = NetworkDiscovery.discoverNetwork(net.level, net.nodePos).cpus.map { net.level.getBlockEntity(it.pos) as CraftingCoreBlockEntity }.filter { !it.scheduler.isIdle }
        busy.forEach { it.cancelJob() }
        check("a cancelled order is made again", busy.size == 1 && net.runUntil(4000) { net.target.count(PLANKS) == 10 }, ::state)
        net.run(100)
        check("and what storage had stays there", net.storage.count(PLANKS) == 22 && net.storage.count(LOG) == 13, ::state)

        // Two cards want the same, one of them has ordered.
        reset(16)
        val second = net.nodePos.below()
        SmokeScenarios.place(net.level, second, Blocks.BARREL.defaultBlockState())
        net.run(100)
        val always = card(stock.copy(craft = CraftMode.ALWAYS))
        net.node.setStack(Direction.UP, 0, always.copy())
        net.runUntil(4000) { net.storage.count(LOG) == 13 }
        net.node.setStack(Direction.DOWN, 0, always.copy())
        net.reload(net.nodePos)
        val other = net.level.getBlockEntity(second) as Container
        check("two cards both get theirs after a reload", net.runUntil(6000) { net.target.count(PLANKS) == 10 && other.count(PLANKS) == 10 }) { "${state()}, ${other.count(PLANKS)} for the other" }
        net.run(100)
        check("one craft counts for one card", net.storage.count(PLANKS) == 24 && net.storage.count(LOG) == 10, ::state)

        // Only the CPU loads anew, the second card comes while it still works.
        net.node.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        other.clearContent()
        reset(16)
        net.run(100)
        net.node.setStack(Direction.UP, 0, always.copy())
        net.runUntil(4000) { net.storage.count(LOG) == 13 }
        for (info in NetworkDiscovery.discoverNetwork(net.level, net.nodePos).cpus) net.reload(info.pos)
        net.node.setStack(Direction.DOWN, 0, always.copy())
        check("two cards both get theirs after the CPU reloads", net.runUntil(6000) { net.target.count(PLANKS) == 10 && other.count(PLANKS) == 10 }) { "${state()}, ${other.count(PLANKS)} for the other" }
        net.run(100)
        check("each from its own craft", net.storage.count(PLANKS) == 24 && net.storage.count(LOG) == 10, ::state)
        net.node.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        other.clearContent()
        net.level.removeBlock(cpu, false)
        net.level.removeBlock(cpu.west(), false)

        // One CPU for two cards.
        reset(16)
        net.run(100)
        net.node.setStack(Direction.UP, 0, always.copy())
        net.runUntil(4000) { net.storage.count(LOG) == 13 }
        net.node.setStack(Direction.DOWN, 0, always.copy())
        net.run(20)
        val said = net.node.runtime(Direction.DOWN, 0)?.problem()?.title?.contents as? TranslatableContents
        check("a card waits for a busy CPU and says so", net.storage.count(LOG) == 13 && said != null && CraftProblems.CPUS_BUSY.title in said.args, ::state)
        val cores = NetworkDiscovery.discoverNetwork(net.level, net.nodePos).cpus.map { net.level.getBlockEntity(it.pos) as CraftingCoreBlockEntity }
        val freed = cores.size == 1 && net.runUntil(4000) { cores.single().scheduler.isIdle }
        check("and orders soon after it is free", freed && net.runUntil(60) { net.storage.count(LOG) == 10 }, ::state)
        check("which gives it its items", net.runUntil(4000) { other.count(PLANKS) == 10 } && net.target.count(PLANKS) == 10, ::state)
        net.node.setStack(Direction.DOWN, 0, ItemStack.EMPTY)
        other.clearContent()
        net.level.removeBlock(second, false)

        for (always in listOf(CraftMode.MISSING, CraftMode.ALWAYS)) {
            reset(16)
            net.storage.setItem(1, ItemStack.EMPTY)
            for (i in 0 until net.target.containerSize) net.target.setItem(i, if (i == 0) ItemStack(PLANKS, 57) else ItemStack(Items.DIRT, 64))
            net.node.setStack(Direction.UP, 0, card(one.copy(craft = always, entries = listOf(entry(PLANKS, 8)))))
            net.run(300)
            check("$always waits for room for a full batch", net.storage.count(LOG) == 16, ::state)
            net.target.setItem(0, ItemStack(PLANKS, 56))
            check("$always orders once it fits", net.runUntil(4000) { net.target.count(PLANKS) == 64 } && net.storage.count(LOG) == 14, ::state)
        }

        // Crafted, and then the block is too full to bring it over.
        reset(16)
        net.storage.setItem(1, ItemStack.EMPTY)
        net.run(100)
        fun fill() { for (i in 0 until net.target.containerSize) net.target.setItem(i, ItemStack(Items.DIRT, 64)) }
        fun idle() = NetworkDiscovery.discoverNetwork(net.level, net.nodePos).cpus.all { (net.level.getBlockEntity(it.pos) as CraftingCoreBlockEntity).scheduler.isIdle }
        val waiting = card(one.copy(craft = CraftMode.ALWAYS, entries = listOf(entry(PLANKS, 8))))
        net.node.setStack(Direction.UP, 0, waiting)
        check("an order runs before the block fills up", net.runUntil(4000) { net.storage.count(LOG) == 14 }, ::state)
        fill()
        check("what is made waits in storage", net.runUntil(4000) { net.storage.count(PLANKS) == 8 } && net.target.count(PLANKS) == 0, ::state)
        val made = net.level.gameTime
        check("and its CPU is done", net.runUntil(4000, ::idle))
        val finishing = (net.level.gameTime - made).toInt()
        net.run(20)
        net.reload(net.nodePos)
        // Saved again before the card did anything.
        net.reload(net.nodePos)
        check("what waits isn't sent to clients", net.node.saveWithoutMetadata(net.level.registryAccess()).contains("advanced_nodes_cards") &&
            !net.node.getUpdateTag(net.level.registryAccess()).contains("advanced_nodes_cards"))
        net.run(100)
        net.target.setItem(0, ItemStack.EMPTY)
        check("it is brought over after a reload", net.runUntil(200) { net.target.count(PLANKS) == 8 } && net.storage.count(LOG) == 14, ::state)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)

        // The CPU finishes right after the node loaded, when it doesn't order yet.
        reset(16)
        net.storage.setItem(1, ItemStack.EMPTY)
        net.run(100)
        net.node.setStack(Direction.UP, 0, waiting.copy())
        net.runUntil(4000) { net.storage.count(PLANKS) == 8 }
        net.run(finishing - 20)
        val running = !idle()
        net.reload(net.nodePos)
        check("an order ends right after a reload", running && net.runUntil(30, ::idle)) { "$finishing ticks" }
        check("and counts", net.runUntil(100) { net.target.count(PLANKS) == 8 } && net.storage.count(LOG) == 14, ::state)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)

        // Someone else took it while the node was unloaded, so it is made again.
        reset(16)
        net.storage.setItem(1, ItemStack.EMPTY)
        net.run(100)
        net.node.setStack(Direction.UP, 0, waiting.copy())
        net.runUntil(4000) { net.storage.count(LOG) == 14 }
        fill()
        net.runUntil(4000) { net.storage.count(PLANKS) == 8 && idle() }
        net.run(20)
        net.reload(net.nodePos)
        net.storage.setItem(0, ItemStack(LOG, 14))
        for (i in 1 until net.storage.containerSize) net.storage.setItem(i, ItemStack.EMPTY)
        net.target.setItem(0, ItemStack.EMPTY)
        check("what is gone after a reload is made again", net.runUntil(4000) { net.target.count(PLANKS) == 8 } && net.storage.count(LOG) == 12, ::state)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)

        variants(net)
    }

    /** A card that wants two variants of one item orders both. */
    private fun variants(net: LiveNetwork) {
        val items = net.rocketRecipes(slot = 0).map { ItemStackTemplate.fromNonEmptyStack(it.copyWithCount(1)) }
        val cpu = net.origin.below()
        SmokeScenarios.place(net.level, cpu.west(), ModBlocks.CRAFTING_STORAGE.defaultBlockState())
        SmokeScenarios.place(net.level, cpu, ModBlocks.CRAFTING_CORE.defaultBlockState())
        net.storage.clearContent()
        net.target.clearContent()
        net.run(100)
        net.storage.setItem(0, ItemStack(Items.PAPER, 16))
        net.storage.setItem(1, ItemStack(Items.GUNPOWDER, 16))
        // The plain one last, as any rocket counts for it.
        net.node.setStack(Direction.UP, 0, card(TransferSettings(TransferMode.STOCK, CraftMode.ALWAYS, interval = 1, entries = items.reversed().map { TransferSettings.Entry(it, 3) })))
        fun ordered() = CraftOrder.plansOf(net.level, NetworkDiscovery.discoverNetwork(net.level, net.nodePos), net.nodePos)
            .map { plan -> items.indexOfFirst { CraftOrder.isFor(plan, alsderda.advancednodes.craft.CraftTarget(it)) } }.sorted()
        check("a card orders two variants of an item at once", net.runUntil(400) { ordered() == listOf(0, 1) }, ::ordered)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.runUntil(4000) { ordered().isEmpty() }
    }
}
