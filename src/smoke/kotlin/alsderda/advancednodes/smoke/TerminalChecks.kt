package alsderda.advancednodes.smoke

import alsderda.advancednodes.client.GhostSlots
import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.network.AnnounceRecipePayload
import alsderda.advancednodes.network.EncodeProcessingPayload
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.smoke.SmokeScenarios.place
import alsderda.advancednodes.terminal.AdvancedTerminal
import alsderda.advancednodes.terminal.EncodeRules
import alsderda.advancednodes.terminal.GridGhosts
import alsderda.advancednodes.terminal.RecipeSettings
import damien.nodeworks.block.entity.InstructionStorageBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.network.InventorySyncPayload
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.platform.StorageService
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.resource.FluidResourceType
import damien.nodeworks.resource.Resource
import damien.nodeworks.screen.InventoryRepo
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.screen.NodeBackedSource
import damien.nodeworks.script.CraftTreeBuilder
import damien.nodeworks.script.RecipeIngredient
import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.alchemy.PotionContents
import net.minecraft.world.item.alchemy.Potions
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.network.connection.ConnectionType

/** The Advanced Terminal saving recipes into Advanced storage, in a small network:
 *  controller, terminal, Advanced Instruction Storage, Advanced Processing Storage. */
internal object TerminalChecks {
    private val registries get() = level.registryAccess()
    private lateinit var level: ServerLevel

    private fun newBuffer() = RegistryFriendlyByteBuf(Unpooled.buffer(), registries, ConnectionType.NEOFORGE)

    fun ghostSlots() {
        val dirt = ItemStack(Items.DIRT, 5)
        check("ghost: click sets item and count", GhostSlots.click(GhostSlots.EMPTY, dirt, false).count == 5)
        check("ghost: right-click places one", GhostSlots.click(GhostSlots.EMPTY, dirt, true).count == 1)
        check("ghost: right-click with the same item adds one", GhostSlots.click(GhostSlots.of(dirt), dirt, true).count == 6)
        check("ghost: empty right-click takes one", GhostSlots.click(GhostSlots.of(dirt), ItemStack.EMPTY, true).count == 4)
        check("ghost: empty click clears", GhostSlots.click(GhostSlots.of(dirt), ItemStack.EMPTY, false).isEmpty)
        check("ghost: scrolling below one clears", GhostSlots.scroll(GhostSlots.of(ItemStack(Items.DIRT)), up = false).isEmpty)
        val twelve = List(12) { GhostSlots.of(ItemStack(if (it % 2 == 0) Items.DIRT else Items.SAND)) }
        val fitted = GhostSlots.fit(twelve, 9)
        check("ghost: a wide recipe is merged", fitted.size == 2 && fitted.all { it.count == 6 }) { fitted }
        check("ghost: a recipe that fits keeps its shape", GhostSlots.fit(twelve.take(9), 9).size == 9)

        val bucket = ItemStack(Items.LAVA_BUCKET)
        val one = GhostSlots.click(GhostSlots.EMPTY, bucket, true)
        check("ghost: right-click with a bucket enters its fluid", one.itemId == "\$fluid:minecraft:lava" && one.count == 1000) { one }
        check("ghost: again adds a bucket, another fluid replaces it", GhostSlots.click(one, bucket, true).count == 2000 &&
            GhostSlots.click(one, ItemStack(Items.WATER_BUCKET), true).let { it.itemId == "\$fluid:minecraft:water" && it.count == 1000 })
        check("ghost: click with a bucket sets the bucket", GhostSlots.click(one, bucket, false).let { it.resource == null && it.stack.`is`(Items.LAVA_BUCKET) })
        check("ghost: empty right-click takes a bucket", GhostSlots.click(one, ItemStack.EMPTY, true).isEmpty)
        check("ghost: scrolling goes to whole steps", GhostSlots.scroll(one.copy(count = 950), up = true, step = 100).count == 1000 &&
            GhostSlots.scroll(one.copy(count = 950), up = false, step = 100).count == 900 && GhostSlots.scroll(one.copy(count = 100), up = false, step = 100).isEmpty)
    }

    fun run(level: ServerLevel, origin: BlockPos) {
        this.level = level
        val terminalPos = origin.east()
        val instructionPos = origin.east(2)
        val processingPos = origin.east(3)
        place(level, origin, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
        place(level, terminalPos, AnBlocks.ADVANCED_TERMINAL.defaultBlockState())
        place(level, instructionPos, AnBlocks.ADVANCED_INSTRUCTION_STORAGE.defaultBlockState())
        place(level, processingPos, AnBlocks.ADVANCED_PROCESSING_STORAGE.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, origin)
        val instructions = level.getBlockEntity(instructionPos) as InstructionStorageBlockEntity
        val sets = level.getBlockEntity(processingPos) as ProcessingStorageBlockEntity
        check("instruction storage is Advanced", instructions.type === AnBlockEntities.ADVANCED_INSTRUCTION_STORAGE)
        check("terminal is Advanced", level.getBlockEntity(terminalPos)?.type === AnBlockEntities.ADVANCED_TERMINAL)

        val player = FakePlayerFactory.getMinecraft(level)
        player.inventory.clearContent()
        val menu = open(player, 71, terminalPos)

        // An ordinary terminal's menu gets nothing.
        val ordinaryPos = origin.above()
        place(level, ordinaryPos, ModBlocks.INVENTORY_TERMINAL.defaultBlockState())
        val ordinary = InventoryTerminalMenu.createServer(70, player.inventory, level, NodeBackedSource(level.dimension(), ordinaryPos), ordinaryPos)
        check("an ordinary terminal is not Advanced", !AdvancedTerminal.isAdvanced(player, ordinary))

        val log = ItemStack(Items.OAK_LOG).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("other")) }
        menu.craftingContainer.setItem(4, log.copy())
        AdvancedTerminal.encodeCrafting(player, 71)
        check("saving without a blank Instruction Set stores nothing", instructions.isEmpty)
        player.inventory.add(ItemStack(ModItems.INSTRUCTION_SET, 2))
        AdvancedTerminal.encodeCrafting(player, 999)
        check("a request for another menu is ignored", instructions.isEmpty)
        AdvancedTerminal.encodeCrafting(player, 71)
        val saved = instructions.getItem(0)
        check("crafting recipe saved", saved.item === ModItems.INSTRUCTION_SET && InstructionSet.getOutput(saved) == "minecraft:oak_planks") { InstructionSet.getOutput(saved) }
        check("a name the recipe doesn't need isn't saved", InstructionSet.getRecipeStacks(saved)[4].let { it.item === Items.OAK_LOG && it.componentsPatch.isEmpty }) { InstructionSet.getRecipeStacks(saved) }
        check("one blank used", countOf(player, ModItems.INSTRUCTION_SET) == 1) { countOf(player, ModItems.INSTRUCTION_SET) }
        check("the grid keeps its items", ItemStack.matches(menu.craftingContainer.getItem(4), log))
        AdvancedTerminal.encodeCrafting(player, 71)
        check("a stored recipe is not saved twice", instructions.getItem(1).isEmpty && countOf(player, ModItems.INSTRUCTION_SET) == 1)

        val ins = List(EncodeRules.INPUTS) { if (it == 2) RecipeIngredient(ItemStack(Items.RAW_IRON), 200) else GhostSlots.EMPTY }
        val outs = listOf(RecipeIngredient(ItemStack(Items.IRON_INGOT), 200), RecipeIngredient(ItemStack(Items.IRON_NUGGET), 1)) + List(EncodeRules.OUTPUTS - 2) { GhostSlots.EMPTY }
        val chance = BooleanArray(EncodeRules.OUTPUTS) { it == 1 }
        AdvancedTerminal.encodeProcessing(player, 71, ins, outs, chance, "Smelting")
        check("saving without a blank Advanced Processing Set stores nothing", sets.isEmpty)
        player.inventory.add(ItemStack(AnItems.ADVANCED_PROCESSING_SET, 2))
        AdvancedTerminal.encodeProcessing(player, 71, ins, List(EncodeRules.OUTPUTS) { GhostSlots.EMPTY }, chance, "")
        check("a recipe without outputs is refused", sets.isEmpty)
        AdvancedTerminal.encodeProcessing(player, 71, ins, outs, chance, "Smelting")
        val set = sets.getItem(0)
        check("processing recipe saved with its tag", AdvancedProcessingSet.isAdvanced(set) && AdvancedProcessingSet.getRecipeTag(set) == "smelting") { set }
        check("its tag is suggested, to this terminal only", AdvancedTerminal.knownTags(player, 71) == listOf("smelting") && AdvancedTerminal.knownTags(player, 999) == null) {
            AdvancedTerminal.knownTags(player, 71)
        }
        val made = ProcessingSet.getOutputs(set, registries)
        check("counts and chance outputs kept", ProcessingSet.getInputs(set, registries).single().count == 200 &&
            made.map { it.count to it.optional } == listOf(200 to false, 1 to true)) { made }
        AdvancedTerminal.encodeProcessing(player, 71, ins, outs, chance, "other")
        check("the same processing recipe is not saved twice", sets.getItem(1).isEmpty && countOf(player, AnItems.ADVANCED_PROCESSING_SET) == 1)
        // Every slot in use, through the packet that carries it.
        val many = listOf(Items.DIRT, Items.SAND, Items.GRAVEL, Items.CLAY, Items.STONE, Items.GRANITE, Items.DIORITE, Items.ANDESITE, Items.TUFF)
        val buf = newBuffer()
        EncodeProcessingPayload.CODEC.encode(buf, EncodeProcessingPayload(71, List(EncodeRules.INPUTS) { RecipeIngredient(ItemStack(many[it % 9]), it + 1) },
            many.map { RecipeIngredient(ItemStack(it), 2) }, BooleanArray(EncodeRules.OUTPUTS) { it == 8 }, "sifting", RecipeSettings.PROCESSING))
        val sent = EncodeProcessingPayload.CODEC.decode(buf)
        AdvancedTerminal.encodeProcessing(player, 71, sent.inputs, sent.outputs, sent.optional, sent.recipeTag)
        val full = sets.getItem(1)
        val fullOut = ProcessingSet.getOutputs(full, registries)
        check("a recipe can fill all 27 inputs and nine outputs", ProcessingSet.getInputs(full, registries).map { it.count } == (1..27).toList() &&
            fullOut.map { it.stack.item } == many && fullOut.map { it.optional } == List(9) { it == 8 }) { fullOut }
        sets.setItem(1, ItemStack.EMPTY)
        player.inventory.add(ItemStack(AnItems.ADVANCED_PROCESSING_SET, 2))
        buf.clear()
        fun fluid(id: String, amount: Int) = RecipeIngredient.of(Resource(FluidResourceType, id), amount)
        fun slots(size: Int, first: RecipeIngredient) = listOf(first) + List(size - 1) { GhostSlots.EMPTY }
        EncodeProcessingPayload.CODEC.encode(buf, EncodeProcessingPayload(71, slots(EncodeRules.INPUTS, fluid("minecraft:lava", 1500)), slots(EncodeRules.OUTPUTS, fluid("minecraft:water", 250)), BooleanArray(EncodeRules.OUTPUTS), "", RecipeSettings.PROCESSING))
        val fluids = EncodeProcessingPayload.CODEC.decode(buf)
        AdvancedTerminal.encodeProcessing(player, 71, fluids.inputs, fluids.outputs, fluids.optional, "")
        val ofFluids = sets.getItem(1)
        check("a recipe of fluids is saved", ProcessingSet.getInputs(ofFluids, registries).map { it.itemId to it.count } == listOf("\$fluid:minecraft:lava" to 1500) &&
            ProcessingSet.getOutputs(ofFluids, registries).map { it.itemId to it.count } == listOf("\$fluid:minecraft:water" to 250)) { ProcessingSet.getInputs(ofFluids, registries) }
        sets.setItem(1, ItemStack.EMPTY)
        AdvancedTerminal.encodeProcessing(player, 71, slots(EncodeRules.INPUTS, fluid("minecraft:nothing", 1)), fluids.outputs, fluids.optional, "")
        check("a fluid that doesn't exist is refused", sets.getItem(1).isEmpty)
        val apis = damien.nodeworks.network.NetworkDiscovery.discoverNetwork(level, terminalPos)
        check("the network offers both recipes", apis.crafters.sumOf { it.instructionSets.size } == 1 && apis.processingApis.sumOf { it.apis.size } == 1)

        // Nine slots of each thing for the next: millions of steps, if nothing stops it.
        val chain = listOf(Items.DIRT) + many + Items.CALCITE
        for (i in 0 until 7) sets.setItem(1 + i, ItemStack(AnItems.ADVANCED_PROCESSING_SET).also { made ->
            ProcessingSet.setRecipe(made, "step $i", List(9) { RecipeIngredient(ItemStack(chain[i + 1]), 1) }, listOf(RecipeIngredient(ItemStack(chain[i + 2]), 1)), 0,
                inputPositions = IntArray(9) { it }, outputPositions = intArrayOf(0), registryAccess = registries)
        })
        val start = System.nanoTime()
        val tree = CraftTreeBuilder.buildCraftTree(BuiltInRegistries.ITEM.getKey(chain[8]).toString(), 1, level, damien.nodeworks.network.NetworkDiscovery.discoverNetwork(level, terminalPos))
        var steps = 0
        var ended = false
        val open = ArrayDeque(listOf(tree))
        while (open.isNotEmpty()) open.removeLast().let { steps++; ended = ended || it.source == "missing"; open += it.children }
        check("a recipe tree without end is cut short", ended && steps in CraftTreeBuilder.MAX_TREE_STEPS..CraftTreeBuilder.MAX_TREE_STEPS * 10) { "$steps steps, ${(System.nanoTime() - start) / 1_000_000} ms" }
        for (i in 0 until 7) sets.setItem(1 + i, ItemStack.EMPTY)

        // The Advanced Wireless Terminal is recognised by the item that opened the menu.
        val held = ItemStack(AnItems.ADVANCED_WIRELESS_TERMINAL)
        val wireless = InventoryTerminalMenu.createServer(72, player.inventory, level, null, null, true) { held }
        check("wireless terminal is Advanced", AdvancedTerminal.isAdvanced(player, wireless))
        val plain = InventoryTerminalMenu.createServer(73, player.inventory, level, null, null, true) { ItemStack(ModItems.PORTABLE_INVENTORY_TERMINAL) }
        check("an ordinary handheld is not", !AdvancedTerminal.isAdvanced(player, plain))
        player.containerMenu = player.inventoryMenu
        player.inventory.clearContent()
    }

    /** A recipe saved while the terminal is open can be ordered from it right away. */
    fun orderNewRecipe(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        this.level = level
        val net = LiveNetwork(server, level, origin)
        net.build()
        place(level, net.freePos, AnBlocks.ADVANCED_TERMINAL.defaultBlockState())
        place(level, net.freePos.below(), AnBlocks.ADVANCED_INSTRUCTION_STORAGE.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, origin)
        net.run(40)
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.OAK_PLANKS, 8))
        val player = FakePlayerFactory.getMinecraft(level)
        player.inventory.clearContent()
        player.inventory.add(ItemStack(ModItems.INSTRUCTION_SET))
        val menu = open(player, 74, net.freePos)
        for (slot in listOf(0, 3)) menu.craftingContainer.setItem(slot, ItemStack(Items.OAK_PLANKS))
        player.setPos(net.freePos.x + 40.5, net.freePos.y.toDouble(), net.freePos.z + 0.5)
        AdvancedTerminal.encodeCrafting(player, 74)
        check("nothing is saved from far away", countOf(player, ModItems.INSTRUCTION_SET) == 1)
        player.setPos(net.freePos.x + 0.5, net.freePos.y + 1.0, net.freePos.z + 0.5)
        AdvancedTerminal.encodeCrafting(player, 74)
        check("the recipe is saved while the terminal is open", countOf(player, ModItems.INSTRUCTION_SET) == 0)
        menu.handleCraftRequest(player, "minecraft:stick", 4)
        check("the same terminal can order it", net.runUntil(4000) { net.storage.countItem(Items.STICK) == 4 } && net.storage.countItem(Items.OAK_PLANKS) == 6) {
            "${net.storage.countItem(Items.STICK)} sticks"
        }
        // The same items make both, only their data differs.
        val sets = level.getBlockEntity(net.freePos.below()) as InstructionStorageBlockEntity
        fun saved() = (0 until sets.containerSize).count { !sets.getItem(it).isEmpty }
        val before = saved()
        player.inventory.add(ItemStack(ModItems.INSTRUCTION_SET, 3))
        for (potion in listOf(Potions.SWIFTNESS, Potions.STRENGTH, Potions.STRENGTH)) {
            for (slot in 0 until 9) menu.craftingContainer.setItem(slot, if (slot == 4) PotionContents.createItemStack(Items.LINGERING_POTION, potion) else ItemStack(Items.ARROW))
            AdvancedTerminal.encodeCrafting(player, 74)
        }
        check("recipes that differ in their data are both saved, once", saved() == before + 2) { "${saved() - before} saved" }
        menu.craftingContainer.clearContent()
        player.containerMenu = player.inventoryMenu
        player.inventory.clearContent()
        net.clear()
    }

    /** A recipe from JEI shows what is missing, can be saved like that, and is completed from storage. */
    fun gridGhosts(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        this.level = level
        val net = LiveNetwork(server, level, origin)
        net.build()
        place(level, net.freePos, AnBlocks.ADVANCED_TERMINAL.defaultBlockState())
        place(level, net.freePos.below(), AnBlocks.ADVANCED_INSTRUCTION_STORAGE.defaultBlockState())
        place(level, net.freePos.above(), AnBlocks.ADVANCED_PROCESSING_STORAGE.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, origin)
        net.run(40)
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.OAK_PLANKS, 1))
        net.storage.setItem(1, ItemStack(Items.OAK_LOG, 1))
        net.recount()
        val player = FakePlayerFactory.getMinecraft(level)
        player.inventory.clearContent()
        player.inventory.add(ItemStack(ModItems.INSTRUCTION_SET, 4))
        val menu = open(player, 75, net.freePos)
        val grid = menu.craftingContainer
        val sets = level.getBlockEntity(net.freePos.below()) as InstructionStorageBlockEntity
        fun fill(recipe: String, stacks: List<ItemStack>, announce: Boolean = true, preferred: Int = 0) {
            val id = Identifier.parse(recipe)
            val nine = stacks + List(9 - stacks.size) { ItemStack.EMPTY }
            if (announce) {
                val buf = newBuffer()
                AnnounceRecipePayload.CODEC.encode(buf, AnnounceRecipePayload(75, id, nine, preferred))
                val sent = AnnounceRecipePayload.CODEC.decode(buf)
                AdvancedTerminal.announceRecipe(player, sent.containerId, sent.recipe, sent.stacks, sent.preferred)
            }
            menu.handleCraftGridFill(player, id, nine.map { if (it.isEmpty) "" else BuiltInRegistries.ITEM.getKey(it.item).toString() })
        }
        fun ghosts() = GridGhosts.laidOut(menu).indices.filter { !GridGhosts.laidOut(menu)[it].isEmpty && grid.getItem(it).isEmpty }
        fun result() = menu.resultContainer.getItem(0)

        // As the server does for a real player's open menu.
        fun until(ticks: Int, done: () -> Boolean) = net.runUntil(ticks) { menu.broadcastChanges(); done() }

        val birch = ItemStack(Items.BIRCH_PLANKS)
        val table = listOf(birch, birch, ItemStack.EMPTY, birch, birch)
        fill("minecraft:crafting_table", table, preferred = 0b11011)
        check("preferred birch stays in the pattern even with oak in stock", ghosts() == listOf(0, 1, 3, 4) &&
            ghosts().all { GridGhosts.laidOut(menu)[it].`is`(Items.BIRCH_PLANKS) } && net.storage.countItem(Items.OAK_PLANKS) == 1)
        menu.handleCraftGridAction(player, 1)
        fill("minecraft:crafting_table", table, announce = false)
        check("a grid filled without JEI's stacks has no ghosts", ghosts().isEmpty())
        menu.handleCraftGridAction(player, 1)
        fill("minecraft:crafting_table", table)
        check("what a recipe from JEI misses is a ghost", grid.getItem(0).`is`(Items.OAK_PLANKS) && ghosts() == listOf(1, 3, 4)) { ghosts() }
        check("ghosts are of the planks that are there", GridGhosts.laidOut(menu).count { it.`is`(Items.OAK_PLANKS) } == 4) { GridGhosts.laidOut(menu) }
        check("a grid with ghosts doesn't make a smaller recipe", result().isEmpty) { result() }
        AdvancedTerminal.encodeCrafting(player, 75, RecipeSettings(substitutions = false, metadataAny = true))
        val saved = sets.getItem(0)
        check("a recipe with ghosts is saved whole", InstructionSet.getOutput(saved) == "minecraft:crafting_table" && InstructionSet.getRecipe(saved).count { it == "minecraft:oak_planks" } == 4) { InstructionSet.getRecipe(saved) }
        check("the settings are saved along", !InstructionSet.getSubstitutions(saved) && InstructionSet.getMetadataAny(saved))
        AdvancedTerminal.encodeCrafting(player, 75)
        check("saving it again changes the settings of the stored set", sets.getItem(1).isEmpty && countOf(player, ModItems.INSTRUCTION_SET) == 3 && sets.getItem(0).let {
            InstructionSet.getSubstitutions(it) && !InstructionSet.getMetadataAny(it) && InstructionSet.getRecipe(it) == InstructionSet.getRecipe(saved) && InstructionSet.getOutput(it) == "minecraft:crafting_table"
        }) { sets.getItem(0) }
        until(20) { false }
        check("ghosts wait for their items", ghosts().size == 3 && result().isEmpty)
        menu.handleCraftRequest(player, "minecraft:oak_planks", 4)
        fun take(type: ContainerInput = ContainerInput.PICKUP) = menu.clicked(InventoryTerminalMenu.CRAFT_OUTPUT_SLOT, 0, type, player)
        fun planks() = net.storage.countItem(Items.OAK_PLANKS)
        take()
        check("nothing can be crafted before the items are there", menu.carried.isEmpty && ghosts().size == 3 && planks() == 0) { menu.carried }
        check("the missing items are ordered", until(4000) { planks() == 4 })
        until(20) { false }
        check("they stay in storage, and the result slot itself empty", ghosts() == listOf(1, 3, 4) && result().isEmpty && planks() == 4) { "${ghosts()} ${result()}" }
        menu.carried = ItemStack(Items.DIRT)
        take()
        check("nothing leaves storage when the result has no place", menu.carried.`is`(Items.DIRT) && planks() == 4)
        menu.carried = ItemStack.EMPTY
        take()
        check("a click on the result crafts with items from storage", menu.carried.`is`(Items.CRAFTING_TABLE) && menu.carried.count == 1 && planks() == 1) { "${menu.carried} ${planks()}" }
        check("the recipe stays as ghosts", ghosts() == listOf(0, 1, 3, 4) && grid.isEmpty && result().isEmpty) { ghosts() }
        take()
        check("but isn't crafted again without items", menu.carried.count == 1 && planks() == 1) { menu.carried }
        menu.carried = ItemStack.EMPTY
        net.storage.setItem(0, ItemStack(Items.OAK_PLANKS, 9))
        net.recount()
        take(ContainerInput.QUICK_MOVE)
        check("a shift-click crafts once without auto-pull", countOf(player, Items.CRAFTING_TABLE) == 1 && planks() == 5 && ghosts().size == 4) { "${countOf(player, Items.CRAFTING_TABLE)} ${planks()}" }
        menu.autoPull = true
        take(ContainerInput.QUICK_MOVE)
        until(20) { false }
        check("and until storage is empty with it", countOf(player, Items.CRAFTING_TABLE) == 2 && planks() + (0 until 9).sumOf { grid.getItem(it).count } == 1) { "${countOf(player, Items.CRAFTING_TABLE)} ${planks()} ${GridGhosts.laidOut(menu)}" }
        check("the recipe stays when auto-pull ran dry", GridGhosts.laidOut(menu).count { !it.isEmpty } == 4 && result().isEmpty) { GridGhosts.laidOut(menu) }
        menu.handleCraftGridAction(player, 1)
        net.storage.clearContent()
        net.recount()
        fill("minecraft:crafting_table", table)
        net.storage.setItem(0, ItemStack(Items.BIRCH_PLANKS, 8))
        net.recount()
        take()
        check("auto-pull refills the grid", menu.carried.count == 1 && ghosts().isEmpty() && result().`is`(Items.CRAFTING_TABLE)) { "${ghosts()} ${result()}" }
        take()
        check("the ghosts are back after its last craft", menu.carried.count == 2 && ghosts().size == 4) { "${menu.carried} ${ghosts()}" }
        net.storage.setItem(0, ItemStack(Items.BIRCH_PLANKS, 64))
        net.storage.setItem(1, ItemStack(Items.BIRCH_PLANKS, 64))
        net.recount()
        menu.carried = ItemStack.EMPTY
        player.inventory.clearContent()
        player.inventory.add(ItemStack(ModItems.INSTRUCTION_SET, 2))
        menu.clicked(InventoryTerminalMenu.CRAFT_OUTPUT_SLOT, InventoryTerminalMenu.CRAFT_ALL_BUTTON, ContainerInput.QUICK_MOVE, player)
        check("a whole storage is crafted, and leaves the recipe", until(400) { ghosts().size == 4 } && countOf(player, Items.CRAFTING_TABLE) == 32 && net.storage.countItem(Items.BIRCH_PLANKS) == 0) {
            "${countOf(player, Items.CRAFTING_TABLE)} ${ghosts()}"
        }
        menu.autoPull = false
        menu.handleCraftGridAction(player, 1)

        net.storage.clearContent()
        net.recount()
        fill("minecraft:stick", listOf(birch, ItemStack.EMPTY, ItemStack.EMPTY, birch))
        menu.clicked(InventoryTerminalMenu.CRAFT_INPUT_START, 0, ContainerInput.PICKUP, player)
        check("a click with an empty hand removes a ghost", ghosts() == listOf(3)) { ghosts() }
        menu.carried = ItemStack(Items.ACACIA_PLANKS)
        menu.clicked(InventoryTerminalMenu.CRAFT_INPUT_START + 3, 0, ContainerInput.PICKUP, player)
        check("an item put on a ghost takes its place", ghosts().isEmpty() && menu.carried.isEmpty && grid.getItem(3).`is`(Items.ACACIA_PLANKS) && result().`is`(Items.ACACIA_BUTTON)) { result() }
        fill("minecraft:stick", listOf(birch, ItemStack.EMPTY, ItemStack.EMPTY, birch))
        menu.handleCraftGridAction(player, 1)
        check("clearing the grid clears the ghosts", GridGhosts.laidOut(menu).all { it.isEmpty })

        // Two ghosts left of a table's four, which take any planks, but the plate they make needs two alike.
        net.storage.clearContent()
        net.recount()
        fill("minecraft:crafting_table", table.map { if (it.isEmpty) it else ItemStack(Items.OAK_PLANKS) })
        for (slot in listOf(3, 4)) menu.clicked(InventoryTerminalMenu.CRAFT_INPUT_START + slot, 0, ContainerInput.PICKUP, player)
        net.storage.setItem(0, ItemStack(Items.OAK_PLANKS))
        net.storage.setItem(1, ItemStack(Items.BIRCH_PLANKS))
        net.recount()
        take()
        check("planks that don't go together stay in storage", menu.carried.isEmpty && ghosts() == listOf(0, 1) && planks() == 1) { ghosts() }
        net.storage.setItem(1, ItemStack(Items.BIRCH_PLANKS, 2))
        net.recount()
        AdvancedTerminal.encodeCrafting(player, 75, RecipeSettings(substitutions = false))
        check("a recipe is saved with the planks on screen, not those that just came in", (0 until sets.containerSize).any { InstructionSet.getOutput(sets.getItem(it)) == "minecraft:oak_pressure_plate" })
        take()
        check("a result that just changed isn't crafted unseen", menu.carried.isEmpty && ghosts().size == 2) { menu.carried }
        check("the grid shows the planks it will take", GridGhosts.laidOut(menu)[0].`is`(Items.BIRCH_PLANKS)) { GridGhosts.laidOut(menu) }
        take()
        check("and makes what it shows", menu.carried.`is`(Items.BIRCH_PRESSURE_PLATE) && planks() == 1) { menu.carried }
        menu.carried = ItemStack.EMPTY

        menu.handleCraftGridAction(player, 1)
        menu.autoPull = true
        net.storage.clearContent()
        net.recount()
        fill("minecraft:crafting_table", table)
        net.storage.setItem(0, ItemStack(Items.BIRCH_PLANKS, 4))
        net.recount()
        player.inventory.clearContent()
        val room = player.inventory.nonEquipmentItems.indices.filter { player.inventory.getItem(it).isEmpty }
        for (slot in room) player.inventory.setItem(slot, ItemStack(Items.DIRT, 64))
        take(ContainerInput.QUICK_MOVE)
        check("a shift-click without room takes nothing from storage", ghosts().size == 4 && net.storage.countItem(Items.BIRCH_PLANKS) == 4) { ghosts() }
        for (slot in room) player.inventory.setItem(slot, ItemStack.EMPTY)

        // The second item fails on its way out of storage.
        val services = damien.nodeworks.platform.PlatformServices
        val real = services.storage
        var calls = 0
        services.storage = java.lang.reflect.Proxy.newProxyInstance(StorageService::class.java.classLoader, arrayOf(StorageService::class.java)) { _, method, args ->
            if (method.name == "extractStacksByPredicate" && ++calls == 2) throw IllegalStateException("broken storage")
            try {
                method.invoke(real, *(args ?: emptyArray()))
            } catch (e: java.lang.reflect.InvocationTargetException) {
                throw e.targetException
            }
        } as StorageService
        val failed = try { runCatching { take() }.isFailure } finally { services.storage = real }
        check("a storage that fails halfway loses nothing", failed && (0 until 9).sumOf { grid.getItem(it).count } == 1 && ghosts().size == 3 && net.storage.countItem(Items.BIRCH_PLANKS) == 3) {
            "$failed ${ghosts()} ${net.storage.countItem(Items.BIRCH_PLANKS)}"
        }
        net.recount()
        take()
        check("and can be crafted afterwards", menu.carried.`is`(Items.CRAFTING_TABLE)) { menu.carried }
        menu.carried = ItemStack.EMPTY

        // One star, and paper and gunpowder for many: rockets without a star are the same item.
        net.storage.clearContent()
        net.recount()
        player.inventory.clearContent()
        player.inventory.add(ItemStack(ModItems.INSTRUCTION_SET, 4))
        fill("minecraft:firework_rocket", listOf(ItemStack(Items.PAPER), ItemStack(Items.GUNPOWDER)))
        menu.carried = ItemStack(Items.FIREWORK_STAR)
        menu.clicked(InventoryTerminalMenu.CRAFT_INPUT_START + 2, 0, ContainerInput.PICKUP, player)
        net.storage.setItem(0, ItemStack(Items.PAPER, 20))
        net.storage.setItem(1, ItemStack(Items.GUNPOWDER, 20))
        net.recount()
        until(10) { false }
        take(ContainerInput.QUICK_MOVE)
        check("a batch ends when an ingredient runs out", countOf(player, Items.FIREWORK_ROCKET) == 3 && ghosts() == listOf(2)) { "${countOf(player, Items.FIREWORK_ROCKET)} ${ghosts()}" }
        menu.autoPull = false
        menu.handleCraftGridAction(player, 1)
        net.storage.clearContent()
        net.recount()

        fill("minecraft:cake", listOf(Items.MILK_BUCKET, Items.MILK_BUCKET, Items.MILK_BUCKET, Items.SUGAR, Items.EGG, Items.SUGAR, Items.WHEAT, Items.WHEAT, Items.WHEAT).map(::ItemStack))
        for (i in 0 until 3) net.storage.setItem(i, ItemStack(Items.MILK_BUCKET))
        listOf(ItemStack(Items.SUGAR, 2), ItemStack(Items.EGG), ItemStack(Items.WHEAT, 3)).forEachIndexed { i, stack -> net.storage.setItem(3 + i, stack) }
        net.recount()
        take()
        check("a cake's buckets go to storage, and its recipe stays", menu.carried.`is`(Items.CAKE) && net.storage.countItem(Items.BUCKET) == 3 && ghosts().size == 9 && grid.isEmpty) {
            "${menu.carried} ${net.storage.countItem(Items.BUCKET)} ${ghosts()}"
        }
        menu.carried = ItemStack.EMPTY
        net.storage.clearContent()
        net.recount()
        menu.handleCraftGridAction(player, 1)

        fill("minecraft:dispenser", List(9) { ItemStack(if (it == 4) Items.BOW else if (it == 7) Items.REDSTONE else Items.COBBLESTONE) })
        val named = ItemStack(Items.BOW).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("mine")) }
        listOf(ItemStack(Items.COBBLESTONE, 7), ItemStack(Items.REDSTONE), named).forEachIndexed(net.storage::setItem)
        net.recount()
        take()
        check("a changed bow isn't used", menu.carried.isEmpty && net.storage.countItem(Items.BOW) == 1) { menu.carried }
        net.storage.setItem(3, ItemStack(Items.BOW).also { it.damageValue = 5 })
        net.recount()
        take()
        check("a worn one is", menu.carried.`is`(Items.DISPENSER) && ItemStack.matches(net.storage.getItem(2), named)) { menu.carried }
        menu.carried = ItemStack.EMPTY
        menu.handleCraftGridAction(player, 1)

        // The arrows' recipe takes any lingering potion, but each makes other arrows.
        net.storage.clearContent()
        net.storage.setItem(0, PotionContents.createItemStack(Items.LINGERING_POTION, Potions.SWIFTNESS))
        net.recount()
        val strength = PotionContents.createItemStack(Items.LINGERING_POTION, Potions.STRENGTH)
        fill("minecraft:tipped_arrow", List(9) { if (it == 4) strength else ItemStack(Items.ARROW) })
        check("a ghost keeps its data", ghosts().size == 9 && ItemStack.isSameItemSameComponents(GridGhosts.laidOut(menu)[4], strength)) { GridGhosts.laidOut(menu) }
        net.storage.setItem(1, ItemStack(Items.ARROW, 8))
        net.recount()
        take()
        check("another potion isn't used for it", menu.carried.isEmpty && ghosts().size == 9 && net.storage.countItem(Items.ARROW) == 8) { menu.carried }
        net.storage.setItem(2, strength.copy())
        net.recount()
        take()
        check("the right one is", menu.carried.`is`(Items.TIPPED_ARROW) && menu.carried.count == 8 && menu.carried.get(DataComponents.POTION_CONTENTS) == strength.get(DataComponents.POTION_CONTENTS) &&
            net.storage.countItem(Items.ARROW) == 0 && net.storage.countItem(Items.LINGERING_POTION) == 1) { menu.carried }
        menu.carried = ItemStack.EMPTY

        player.inventory.add(ItemStack(AnItems.ADVANCED_PROCESSING_SET))
        fun slots(size: Int, first: RecipeIngredient) = listOf(first) + List(size - 1) { GhostSlots.EMPTY }
        val buf = newBuffer()
        EncodeProcessingPayload.CODEC.encode(buf, EncodeProcessingPayload(75, listOf(RecipeIngredient(birch, 1, "minecraft:planks"), RecipeIngredient(ItemStack(Items.DIRT), 1, "minecraft:planks")) +
            List(EncodeRules.INPUTS - 2) { GhostSlots.EMPTY }, slots(EncodeRules.OUTPUTS, RecipeIngredient(ItemStack(Items.CHARCOAL), 1)), BooleanArray(EncodeRules.OUTPUTS), "", RecipeSettings(substitutions = true, metadataAny = true)))
        val sent = EncodeProcessingPayload.CODEC.decode(buf)
        AdvancedTerminal.encodeProcessing(player, 75, sent.inputs, sent.outputs, sent.optional, "", sent.settings)
        val set = (level.getBlockEntity(net.freePos.above()) as ProcessingStorageBlockEntity).getItem(0)
        check("a processing recipe keeps its settings and tags, but no tag its item isn't in", ProcessingSet.isFuzzy(set) && ProcessingSet.isMetadataAny(set) &&
            ProcessingSet.getInputs(set, registries).map { it.tag } == listOf("minecraft:planks", null)) { ProcessingSet.getInputs(set, registries) }

        AdvancedTerminal.encodeProcessing(player, 75, sent.inputs, sent.outputs, sent.optional, "", RecipeSettings(substitutions = true))
        check("saving a processing recipe again changes its Metadata", (level.getBlockEntity(net.freePos.above()) as ProcessingStorageBlockEntity).let { storage ->
            storage.getItem(1).isEmpty && storage.getItem(0).let { !ProcessingSet.isMetadataAny(it) && ProcessingSet.computeRecipeId(it, registries) == ProcessingSet.computeRecipeId(set, registries) }
        })

        grid.clearContent()
        player.containerMenu = player.inventoryMenu
        player.inventory.clearContent()
        net.clear()
    }

    fun reloaded(level: ServerLevel, origin: BlockPos) {
        this.level = level
        val instructions = level.getBlockEntity(origin.east(2)) as? InstructionStorageBlockEntity
        check("reload: instruction storage stays Advanced with its recipe", instructions?.type === AnBlockEntities.ADVANCED_INSTRUCTION_STORAGE &&
            InstructionSet.getOutput(instructions!!.getItem(0)) == "minecraft:oak_planks")
        check("reload: terminal stays Advanced", level.getBlockEntity(origin.east())?.type === AnBlockEntities.ADVANCED_TERMINAL)
    }

    private fun open(player: ServerPlayer, id: Int, pos: BlockPos): InventoryTerminalMenu {
        player.setPos(pos.x + 0.5, pos.y + 1.0, pos.z + 0.5)
        val menu = InventoryTerminalMenu.createServer(id, player.inventory, level, NodeBackedSource(level.dimension(), pos), pos)
        player.containerMenu = menu
        AdvancedTerminal.menuOpened(player, menu)
        return menu
    }

    private fun countOf(player: ServerPlayer, item: net.minecraft.world.item.Item): Int =
        (0 until player.inventory.containerSize).map { player.inventory.getItem(it) }.filter { it.item === item }.sumOf { it.count }

    /** The list a terminal's screen shows, which needs no client. */
    fun itemList() {
        val repo = InventoryRepo()
        fun entry(serial: Long, item: Item, count: Long) =
            InventorySyncPayload.SyncEntry(serial, BuiltInRegistries.ITEM.getKey(item).toString(), "from the server", count, 64, false, false)
        fun news(vararg entries: InventorySyncPayload.SyncEntry, removed: List<Long> = emptyList(), full: Boolean = false) {
            repo.handleUpdate(InventorySyncPayload(full, entries.toList(), removed, 0, 1))
            repo.ensureUpdated()
        }
        fun shown() = repo.view.map { it.serial to it.info.count }
        news(entry(1, Items.APPLE, 5), entry(2, Items.BREAD, 6), entry(3, Items.CLAY, 7), full = true)
        check("a terminal names items itself", repo.view.first().info.name == ItemStack(Items.APPLE).hoverName.string) { repo.view }

        repo.keepPlaces = true
        news(entry(4, Items.ANDESITE, 1), entry(3, Items.CLAY, 2), removed = listOf(1))
        check("nothing moves while places are kept", shown() == listOf(1L to 0L, 2L to 6L, 3L to 2L, 4L to 1L), ::shown)
        repo.searchText = "clay"
        repo.ensureUpdated()
        check("a search still applies", shown() == listOf(3L to 2L), ::shown)
        repo.searchText = ""
        repo.keepPlaces = false
        repo.ensureUpdated()
        check("then all is sorted again", shown() == listOf(4L to 1L, 2L to 6L, 3L to 2L), ::shown)
    }
}
