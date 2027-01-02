package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.CraftingCardSettings
import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.manager.RecipeManagerMenu
import alsderda.advancednodes.manager.SetPlace
import alsderda.advancednodes.manager.StoredSetEdit
import alsderda.advancednodes.network.EditorCraftablesPayload
import alsderda.advancednodes.network.OpenStoredSetPayload
import alsderda.advancednodes.network.RecipeManagerSetsPayload
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.ProcessingHandlerBlock
import damien.nodeworks.block.entity.InstructionStorageBlockEntity
import damien.nodeworks.block.entity.MultiProcessingHandlerBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.InstructionSetScreenHandler
import damien.nodeworks.screen.ProcessingSetScreenHandler
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.Registries
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.network.connection.ConnectionType

/** The Recipe Manager: what it lists, editing and taking sets where they are stored, and renaming labels. */
internal object RecipeManagerChecks {
    private var nextId = 500

    private fun open(player: ServerPlayer, pos: BlockPos): RecipeManagerMenu {
        val menu = RecipeManagerMenu(nextId++, pos, player)
        player.containerMenu = menu
        menu.broadcastChanges()
        return menu
    }

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        check("the recipe recipe_manager loads", server.recipeManager.byKey(ResourceKey.create(Registries.RECIPE, Identifier.fromNamespaceAndPath("advanced_nodes", "recipe_manager"))).isPresent)
        val net = LiveNetwork(server, level, origin)
        net.build(cpu = false)
        val pos = net.freePos
        val processingPos = pos.west()
        SmokeScenarios.place(level, pos, AnBlocks.RECIPE_MANAGER.defaultBlockState())
        SmokeScenarios.place(level, processingPos, AnBlocks.ADVANCED_PROCESSING_STORAGE.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, origin)
        val instructions = level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity
        val sets = level.getBlockEntity(processingPos) as ProcessingStorageBlockEntity
        sets.setItem(0, SmokeScenarios.recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_IRON, Items.IRON_INGOT, "smelting"))
        sets.setItem(1, SmokeScenarios.recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.RAW_GOLD, Items.GOLD_INGOT, "smelting"))
        sets.setItem(2, SmokeScenarios.recipe(level, ModItems.PROCESSING_SET, Items.COBBLESTONE, Items.GRAVEL))
        sets.setItem(3, SmokeScenarios.recipe(level, AnItems.ADVANCED_PROCESSING_SET, Items.GRAVEL, Items.SAND, "crushing"))

        val player = FakePlayerFactory.getMinecraft(level)
        player.inventory.clearContent()
        player.setPos(pos.x + 0.5, pos.y + 1.0, pos.z + 0.5)
        val instructionPlace = SetPlace(net.instructionsPos, 0)
        fun place(slot: Int) = SetPlace(processingPos, slot)

        val menu = open(player, pos)
        check("it lists every set on the network", menu.sets.keys == setOf(instructionPlace) + (0..3).map(::place)) { menu.sets.keys }
        listTravels(level, menu)
        craftablesTravel(level, pos)
        edits(player, pos, instructions, sets, instructionPlace, ::place)
        takes(player, pos, sets, ::place)
        renames(net, player, pos, sets)
        sets.clearContent()
        player.containerMenu = player.inventoryMenu
        player.inventory.clearContent()
        level.removeBlock(processingPos, false)
        net.clear()
    }

    private fun listTravels(level: ServerLevel, menu: RecipeManagerMenu) {
        val buf = RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), level.registryAccess(), ConnectionType.NEOFORGE)
        RecipeManagerSetsPayload.CODEC.encode(buf, RecipeManagerSetsPayload(1, emptyList(), menu.sets, true))
        val client = RecipeManagerMenu(1, menu.pos)
        client.receive(RecipeManagerSetsPayload.CODEC.decode(buf))
        check("the list reaches the client whole", client.complete && client.sets.keys == menu.sets.keys &&
            client.sets.all { (place, set) -> ItemStack.matches(set, menu.sets[place]!!) })
        val first = menu.sets.keys.first()
        val click = OpenStoredSetPayload(menu.containerId, first, client.version, true)
        OpenStoredSetPayload.CODEC.encode(buf, click)
        check("the click carries the displayed grid version", OpenStoredSetPayload.CODEC.decode(buf) == click && click.version == menu.version)
        client.receive(RecipeManagerSetsPayload(1, listOf(first), emptyMap(), false))
        check("a partial refresh cannot be clicked", !client.complete && client.version == click.version)
        client.receive(RecipeManagerSetsPayload(1, emptyList(), emptyMap(), true))
        check("a multipart refresh advances the grid version once", client.complete && client.version == click.version + 1)
        check("a set that is gone leaves the client's list", client.sets.size == menu.sets.size - 1)
    }

    private fun craftablesTravel(level: ServerLevel, pos: BlockPos) {
        val buf = RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), level.registryAccess(), ConnectionType.NEOFORGE)
        val sent = StoredSetEdit.craftables(7, level, NetworkDiscovery.discoverNetwork(level, pos))
        EditorCraftablesPayload.CODEC.encode(buf, sent)
        val received = EditorCraftablesPayload.CODEC.decode(buf)
        check("the editor learns what the network can craft", received.containerId == 7 && CraftTarget.of(ItemStack(Items.OAK_PLANKS)) in received.items.toHashSet()) { received.items }
        check("but not what no machine handles", received.items.none { it.stack().item === Items.GRAVEL }) { received.items }
    }

    /** What opening the editor does, which a fake player can't. */
    private fun editor(player: ServerPlayer, pos: BlockPos, place: SetPlace, set: ItemStack) =
        StoredSetEdit.begin(player, pos, place, set).working.let { working ->
            val id = nextId++
            (if (working.item is InstructionSet) InstructionSetScreenHandler.createHandheld(id, player.inventory, InteractionHand.MAIN_HAND, working)
            else ProcessingSetScreenHandler.createHandheld(id, player.inventory, InteractionHand.MAIN_HAND, working)).also { player.containerMenu = it }
        }

    private fun close(player: ServerPlayer) {
        player.containerMenu.removed(player)
        player.containerMenu = player.inventoryMenu
    }

    private fun edits(player: ServerPlayer, pos: BlockPos, instructions: InstructionStorageBlockEntity, sets: ProcessingStorageBlockEntity, instructionPlace: SetPlace, place: (Int) -> SetPlace) {
        val level = player.level()
        val registries = level.registryAccess()

        val crafting = editor(player, pos, instructionPlace, instructions.getItem(0)) as InstructionSetScreenHandler
        crafting.setRecipeFromStacks(listOf(ItemStack(Items.BIRCH_LOG)) + List(8) { ItemStack.EMPTY })
        close(player)
        check("a crafting recipe is edited in its storage", InstructionSet.getOutput(instructions.getItem(0)) == "minecraft:birch_planks") { InstructionSet.getOutput(instructions.getItem(0)) }
        check("no set ends up with the player", player.inventory.isEmpty)
        check("the network has the edited recipe", instructions.getInstructionSets().single().outputItemId == "minecraft:birch_planks")

        val processing = editor(player, pos, place(0), sets.getItem(0)) as ProcessingSetScreenHandler
        processing.setOutputCount(0, 2)
        AdvancedProcessingSet.applyTag(player, processing.containerId, "Furnace ")
        check("nothing changes before the editor closes", ProcessingSet.getOutputs(sets.getItem(0), registries).single().count == 1)
        close(player)
        check("a processing recipe and its label are edited in its storage", ProcessingSet.getOutputs(sets.getItem(0), registries).single().count == 2 &&
            AdvancedProcessingSet.getRecipeTag(sets.getItem(0)) == "furnace") { sets.getItem(0) }

        val before = sets.getItem(1)
        editor(player, pos, place(1), before)
        close(player)
        check("closing without a change leaves the set alone", sets.getItem(1) === before)

        val late = editor(player, pos, place(1), before) as ProcessingSetScreenHandler
        late.setOutputCount(0, 9)
        sets.setItem(1, ItemStack.EMPTY)
        close(player)
        check("an edit of a set that was taken out is dropped", sets.getItem(1).isEmpty && player.inventory.isEmpty) { sets.getItem(1) }
        sets.setItem(1, before)

        val manager = RecipeManagerMenu.managerFor(player, pos)!!
        val listed = open(player, pos)
        manager.toggleForcedPipeBlock(Direction.WEST)
        listed.take(player, place(1), listed.version)
        check("a disconnected storage keeps its listed set", sets.getItem(1) === before && player.inventory.isEmpty)
        manager.toggleForcedPipeBlock(Direction.WEST)
        val disconnected = editor(player, pos, place(1), before) as ProcessingSetScreenHandler
        disconnected.setOutputCount(0, 9)
        manager.toggleForcedPipeBlock(Direction.WEST)
        close(player)
        check("disconnecting storage during an edit prevents the write", sets.getItem(1) === before)
        manager.toggleForcedPipeBlock(Direction.WEST)

        val far = editor(player, pos, place(1), before) as ProcessingSetScreenHandler
        far.setOutputCount(0, 9)
        player.setPos(pos.x + 30.0, pos.y.toDouble(), pos.z.toDouble())
        close(player)
        check("an edit from too far away is dropped", sets.getItem(1) === before)
        player.setPos(pos.x + 0.5, pos.y + 1.0, pos.z + 0.5)

        sets.setItem(1, before.copyWithCount(3))
        (editor(player, pos, place(1), sets.getItem(1)) as ProcessingSetScreenHandler).setOutputCount(0, 4)
        close(player)
        check("a stack of sets stays one stack", sets.getItem(1).count == 3 && player.inventory.isEmpty && ProcessingSet.getOutputs(sets.getItem(1), registries).single().count == 4) { sets.getItem(1) }
        sets.setItem(1, before)

        // The editor still works on a set in the hand.
        val held = ItemStack(AnItems.ADVANCED_PROCESSING_SET)
        player.setItemInHand(InteractionHand.MAIN_HAND, held)
        val inHand = ProcessingSetScreenHandler.createHandheld(nextId++, player.inventory, InteractionHand.MAIN_HAND, held)
        player.containerMenu = inHand
        inHand.setSlotFromStack(ProcessingSetScreenHandler.INPUT_SLOTS, ItemStack(Items.DIRT))
        AdvancedProcessingSet.applyTag(player, inHand.containerId, "hand")
        close(player)
        check("a set in the hand is still edited there", ProcessingSet.hasOutputs(held) && AdvancedProcessingSet.getRecipeTag(held) == "hand") { held }
        player.inventory.clearContent()
        StoredSetEdit.reset()
    }

    private fun takes(player: ServerPlayer, pos: BlockPos, sets: ProcessingStorageBlockEntity, place: (Int) -> SetPlace) {
        val menu = open(player, pos)
        val set = sets.getItem(2).copy()
        for (slot in 0 until 36) player.inventory.setItem(slot, ItemStack(Items.DIRT, 64))
        menu.take(player, place(2), menu.version)
        check("nothing is taken out into a full inventory", ItemStack.matches(sets.getItem(2), set))
        player.inventory.clearContent()
        sets.setItem(3, sets.getItem(3).copy().also { AdvancedProcessingSet.setRecipeTag(it, "other") })
        menu.take(player, place(3), menu.version)
        check("a set that changed since it was shown isn't taken", !sets.getItem(3).isEmpty && player.inventory.isEmpty)
        val seen = menu.version
        menu.broadcastChanges()
        val replacement = sets.getItem(3)
        menu.take(player, place(3), seen)
        check("a click sent before the refresh cannot take the replacement", menu.version != seen && sets.getItem(3) === replacement && player.inventory.isEmpty)
        menu.take(player, SetPlace(pos, 0), menu.version)
        player.setPos(pos.x + 30.0, pos.y.toDouble(), pos.z.toDouble())
        menu.take(player, place(2), menu.version)
        check("nothing is taken from too far away", ItemStack.matches(sets.getItem(2), set))
        player.setPos(pos.x + 0.5, pos.y + 1.0, pos.z + 0.5)
        menu.take(player, place(2), menu.version)
        check("a set is taken out once", sets.getItem(2).isEmpty && ItemStack.matches(player.inventory.getItem(0), set)) { player.inventory.getItem(0) }
        menu.take(player, place(2), menu.version)
        check("and not again", player.inventory.countItem(ModItems.PROCESSING_SET) == 1)
        menu.broadcastChanges()
        check("it is off the list", place(2) !in menu.sets)
        sets.setItem(3, sets.getItem(3).copy().also { AdvancedProcessingSet.setRecipeTag(it, "crushing") })
        player.inventory.clearContent()
    }

    private fun renames(net: LiveNetwork, player: ServerPlayer, pos: BlockPos, sets: ProcessingStorageBlockEntity) {
        val level = net.level
        for (slot in 0..1) sets.setItem(slot, sets.getItem(slot).copy().also { AdvancedProcessingSet.setRecipeTag(it, "smelting") })
        // Its back at the controller.
        val handlerPos = net.origin.north()
        SmokeScenarios.place(level, handlerPos, AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER.defaultBlockState().setValue(ProcessingHandlerBlock.FACING, Direction.NORTH))
        val card = ItemStack(AnItems.ADVANCED_CRAFTING_CARD).also { CraftingCardSettings.set(it, CraftingCardSettings(tagMode = true, tag = "crushing", parallel = true)) }
        net.node.setStack(Direction.UP, 0, card)
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        net.run(5)
        val handler = AdvancedHandler.of(level.getBlockEntity(handlerPos) as MultiProcessingHandlerBlockEntity)!!
        handler.setTagMode(true)
        handler.setBoundTag("smelting")
        net.run(5)
        check("the handler has both recipes", handler.resolvedSetNames().size == 2) { handler.resolvedSetNames() }
        val recipes = handler.resolvedSetNames()
        fun label(slot: Int) = AdvancedProcessingSet.getRecipeTag(sets.getItem(slot))
        fun cardLabel() = CraftingCardSettings.of(net.node.getStack(Direction.UP, 0)).tag

        val menu = open(player, pos)
        menu.rename(player, "smelting", "  ")
        check("an empty label is refused", label(0) == "smelting")
        menu.rename(player, "smelting", "Hot Stuff")
        check("all recipes of the label are renamed, and no others", listOf(0, 1, 3).map(::label) == listOf("hot_stuff", "hot_stuff", "crushing")) { (0..3).map(::label) }
        check("the handler follows at once and keeps its recipes", handler.boundTag == "hot_stuff" && handler.resolvedSetNames() == recipes) { handler.resolvedSetNames() }
        check("another label's card is left alone", cardLabel() == "crushing")
        net.run(3)
        check("and still has them later", handler.resolvedSetNames() == recipes)

        menu.rename(player, "crushing", "grinding")
        val renamed = CraftingCardSettings.of(net.node.getStack(Direction.UP, 0))
        check("a card follows with its other settings", renamed == CraftingCardSettings(tagMode = true, tag = "grinding", parallel = true)) { renamed }
        net.run(3)

        menu.rename(player, "grinding", "hot_stuff")
        check("joining a label another machine has leaves that machine the only one", label(3) == "hot_stuff" && cardLabel() == "grinding" && handler.boundTag == "hot_stuff") { cardLabel() }
        net.run(3)
        check("the machine has the joined recipes", handler.resolvedSetNames().size == 3) { handler.resolvedSetNames() }

        handler.setTagMode(false)
        menu.rename(player, "hot_stuff", "smelting")
        check("a label a handler only remembers changes too", handler.boundTag == "smelting" && !handler.tagMode)

        player.setPos(pos.x + 30.0, pos.y.toDouble(), pos.z.toDouble())
        menu.rename(player, "smelting", "far")
        check("nothing is renamed from too far away", label(0) == "smelting")
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        level.removeBlock(handlerPos, false)
    }
}
