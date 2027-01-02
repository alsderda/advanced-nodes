package alsderda.advancednodes.terminal

import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.mixin.InventoryTerminalMenuAccessor
import alsderda.advancednodes.network.AdvancedTerminalStatePayload
import alsderda.advancednodes.network.NetworkWalk
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.screen.RecipeTagSuggestions
import alsderda.advancednodes.storage.AdvancedStorage
import alsderda.advancednodes.text
import damien.nodeworks.block.entity.InstructionStorageBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.NodeBackedSource
import damien.nodeworks.script.RecipeIngredient
import damien.nodeworks.screen.InventoryTerminalMenu
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.CraftingRecipe
import net.minecraft.world.item.crafting.RecipeManager
import net.minecraft.world.item.crafting.RecipeType
import java.util.WeakHashMap

/**
 * The Advanced Terminal and Advanced Wireless Terminal: Nodeworks' Inventory Terminal and
 * Handheld Inventory Terminal under Advanced Nodes' ids. They open Nodeworks' own menu and
 * screen. Advanced Nodes adds these on top, run here on the server:
 *
 * - **Save crafting recipe**: the recipe in the crafting grid goes onto a blank Instruction
 *   Set (from the player, else from network storage), which is put in the first free slot
 *   of an Advanced Instruction Storage on the terminal's network.
 * - **Processing tab**: inputs, outputs and a recipe tag the player laid out go onto a
 *   blank Advanced Processing Set, which is put in an Advanced Processing Storage.
 *
 * - **Ghosts**: what a recipe from JEI misses in the crafting grid, see [GridGhosts].
 *
 * - **Failed crafts**: the wireless one can report them in the chat, see [FailedCraftReports].
 *
 * Nothing is consumed when the recipe can't be stored, and a recipe already on the network
 * is not written twice.
 */
object AdvancedTerminal {

    /** Server menus opened from an Advanced Terminal. Weak, so a closed menu goes. */
    private val advancedMenus = WeakHashMap<AbstractContainerMenu, Boolean>()

    /** Whether [menu] was opened from an Advanced Terminal or Advanced Wireless Terminal. */
    fun isAdvanced(player: ServerPlayer, menu: InventoryTerminalMenu): Boolean {
        val pos = menu.terminalPos
        if (!menu.hasCrystalSlot && pos != null) {
            return AnBlocks.isAdvancedTerminal(player.level().getBlockState(pos).block)
        }
        return held(menu)?.let { AnItems.isAdvancedWirelessTerminal(it.item) } == true
    }

    /** A menu opened. Tells the client whether it is an advanced one. */
    fun menuOpened(player: ServerPlayer, menu: AbstractContainerMenu) {
        if (menu !is InventoryTerminalMenu) return
        val advanced = isAdvanced(player, menu)
        if (advanced) {
            advancedMenus[menu] = true
            GridGhosts.menuOpened(menu)
        }
        player.connection.send(ClientboundCustomPayloadPacket(AdvancedTerminalStatePayload(menu.containerId, advanced, held(menu)?.let(FailedCraftReports::isOn) == true)))
    }

    /** The handheld terminal that opened [menu], null for a placed one. */
    private fun held(menu: InventoryTerminalMenu): ItemStack? = (menu as InventoryTerminalMenuAccessor).advancedNodesHolder()?.invoke()

    fun reportFailedCrafts(player: ServerPlayer, containerId: Int, on: Boolean) {
        FailedCraftReports.set(held(openMenu(player, containerId) ?: return) ?: return, on)
    }

    private fun openMenu(player: ServerPlayer, containerId: Int): InventoryTerminalMenu? {
        val menu = player.containerMenu as? InventoryTerminalMenu ?: return null
        if (menu.containerId != containerId || advancedMenus[menu] != true) return null
        return menu
    }

    /** Nodeworks keeps a placed terminal's menu open however far its player goes. */
    internal fun inReach(player: ServerPlayer, menu: InventoryTerminalMenu): Boolean {
        val source = (menu as InventoryTerminalMenuAccessor).advancedNodesSource() as? NodeBackedSource ?: return true
        return player.level().dimension() == source.dimension && player.isWithinBlockInteractionRange(source.entryPoint, 4.0) &&
            AnBlocks.isAdvancedTerminal(player.level().getBlockState(source.entryPoint).block)
    }

    private fun network(player: ServerPlayer, menu: InventoryTerminalMenu): Pair<ServerLevel, NetworkSnapshot>? {
        val source = (menu as InventoryTerminalMenuAccessor).advancedNodesSource() ?: return null
        val level = player.level().server.getLevel(source.dimension) ?: return null
        if (!source.isValid(player)) return null
        return level to NetworkDiscovery.discoverNetwork(level, source.entryPoint)
    }

    /** Shows `terminal.message.[key]` above the player's hotbar. */
    private fun tell(player: ServerPlayer, key: String, vararg args: Any, ok: Boolean = false) {
        player.sendSystemMessage(text("terminal.message.$key", *args).withStyle(if (ok) ChatFormatting.GREEN else ChatFormatting.RED), true)
    }

    // ---- Crafting -----------------------------------------------------------

    private val craftingCheck = RecipeManager.createCheck<CraftingInput, CraftingRecipe>(RecipeType.CRAFTING)

    /** What the nine stacks of [grid] make, empty when no recipe matches. */
    internal fun craft(grid: List<ItemStack>, level: ServerLevel): ItemStack {
        val input = CraftingInput.of(3, 3, grid)
        return craftingCheck.getRecipeFor(input, level).map { it.value().assemble(input) }.orElse(ItemStack.EMPTY)
    }

    /** The recipe in JEI the player is about to fill the crafting grid with, as it is shown there. */
    fun announceRecipe(player: ServerPlayer, containerId: Int, recipe: Identifier, stacks: List<ItemStack>, preferred: Int) {
        GridGhosts.announce(openMenu(player, containerId) ?: return, recipe, stacks, preferred)
    }

    fun encodeCrafting(player: ServerPlayer, containerId: Int, settings: RecipeSettings = RecipeSettings.CRAFTING) {
        val menu = openMenu(player, containerId) ?: return
        val laid = GridGhosts.laidOut(menu)
        (EncodeRules.checkCrafting(laid.map { it.isEmpty }) as? EncodeRules.Check.Refused)?.let { return tell(player, it.reason) }
        if (!inReach(player, menu)) return tell(player, "too_far")
        val (level, snapshot) = network(player, menu) ?: return tell(player, "no_network")
        val output = craft(laid, level)
        if (output.isEmpty) return tell(player, "no_recipe")
        val grid = NeededData.of(laid, output) { craft(it, level) }
        val ids = InstructionSet.idsOf(grid)
        val outputId = BuiltInRegistries.ITEM.getKey(output.item).toString()
        val duplicate = snapshot.crafters.any { crafter ->
            crafter.instructionSets.any { it.recipe == ids && it.outputItemId == outputId && it.outputComponents == output.componentsPatch &&
                it.ingredients.zip(grid).all { (a, b) -> ItemStack.isSameItemSameComponents(a, b) } }
        }
        val all = NetworkWalk.members(level, menu.entryPoint(player) ?: return).filterIsInstance<InstructionStorageBlockEntity>()
        if (duplicate) {
            val changed = all.flatMap { storage -> List(InstructionStorageBlockEntity.TOTAL_SLOTS) { storage to it } }.filter { (storage, slot) ->
                val set = storage.getItem(slot)
                InstructionSet.getRecipe(set) == ids && ItemStack.isSameItemSameComponents(InstructionSet.getOutputStack(set), output) &&
                    InstructionSet.getRecipeStacks(set).zip(grid).all { (a, b) -> ItemStack.isSameItemSameComponents(a, b) } &&
                    RecipeSettings(InstructionSet.getSubstitutions(set), InstructionSet.getMetadataAny(set)) != settings
            }
            for ((storage, slot) in changed) storage.setItem(slot, storage.getItem(slot).copy().also {
                InstructionSet.setRecipe(it, ids, outputId, output.count, settings.substitutions, output, grid, settings.metadataAny)
            })
            return if (changed.isEmpty()) tell(player, "duplicate", output.hoverName) else tell(player, "changed_settings", output.hoverName, ok = true)
        }

        val storages = all.filter { AnBlockEntities.isAdvancedInstructionStorage(it.type) }
        val free = EncodeRules.firstFree(storages.map { s -> List(InstructionStorageBlockEntity.TOTAL_SLOTS) { s.getItem(it).isEmpty } })
            ?: return tell(player, "no_instruction_storage")

        val blank = BlankItems.take(player, level, snapshot, ModItems.INSTRUCTION_SET)
            ?: return tell(player, "no_instruction_set")
        InstructionSet.setRecipe(
            blank, ids, outputId, output.count, allowSubstitutions = settings.substitutions,
            outputStack = output, ingredientStacks = grid, metadataAny = settings.metadataAny,
        )
        val (storageIndex, slot) = free
        storages[storageIndex].setItem(slot, blank)
        tell(player, "saved_crafting", output.hoverName, ok = true)
    }

    // ---- Processing ---------------------------------------------------------

    /** The recipe tags to suggest in the open terminal, null when it isn't an advanced one. */
    fun knownTags(player: ServerPlayer, containerId: Int): List<String>? {
        val menu = openMenu(player, containerId) ?: return null
        val (level, snapshot) = network(player, menu) ?: return null
        return RecipeTagSuggestions.onNetwork(player, level, snapshot)
    }

    fun encodeProcessing(player: ServerPlayer, containerId: Int, inputs: List<RecipeIngredient>, outputs: List<RecipeIngredient>, optional: BooleanArray, rawTag: String, settings: RecipeSettings = RecipeSettings.PROCESSING) {
        val menu = openMenu(player, containerId) ?: return
        val inCounts = inputs.map { if (it.isEmpty) 0 else it.count }
        val outCounts = outputs.map { if (it.isEmpty) 0 else it.count }
        (EncodeRules.checkProcessing(inCounts, outCounts, optional.toList()) as? EncodeRules.Check.Refused)?.let { return tell(player, it.reason) }
        if ((inputs + outputs).any { slot -> slot.resource?.let { !it.type.exists(it.id) } == true }) return tell(player, "malformed")
        if (!inReach(player, menu)) return tell(player, "too_far")
        val (level, snapshot) = network(player, menu) ?: return tell(player, "no_network")
        val registries = level.registryAccess()

        val inIngredients = ArrayList<RecipeIngredient>()
        val inPositions = ArrayList<Int>()
        inputs.forEachIndexed { i, s -> if (!s.isEmpty) { inIngredients += s.copy(tag = s.tag?.takeIf(s::isIn)); inPositions += i } }
        val outIngredients = ArrayList<RecipeIngredient>()
        val outPositions = ArrayList<Int>()
        outputs.forEachIndexed { i, s -> if (!s.isEmpty) { outIngredients += s.copy(tag = null, optional = optional[i]); outPositions += i } }
        val made = outIngredients.first { !it.optional }.let { it.resource?.name ?: it.stack.hoverName }

        // Built on a scratch copy first, so its recipe id can be checked before anything moves.
        val draft = ItemStack(AnItems.ADVANCED_PROCESSING_SET)
        ProcessingSet.setRecipe(
            draft, made.string, inIngredients, outIngredients, 0, fuzzy = settings.substitutions,
            inputPositions = inPositions.toIntArray(), outputPositions = outPositions.toIntArray(),
            registryAccess = registries, metadataAny = settings.metadataAny,
        )
        AdvancedProcessingSet.setRecipeTag(draft, rawTag)
        val recipeId = ProcessingSet.computeRecipeId(draft, registries)
        val all = NetworkWalk.members(level, menu.entryPoint(player) ?: return).filterIsInstance<ProcessingStorageBlockEntity>()
        if (snapshot.processingApis.any { storage -> storage.apis.any { it.name == recipeId } }) {
            // Substitutions make another recipe of it, Metadata doesn't.
            val changed = all.flatMap { storage -> List(ProcessingStorageBlockEntity.TOTAL_SLOTS) { storage to it } }.filter { (storage, slot) ->
                val set = storage.getItem(slot)
                ProcessingSet.hasOutputs(set) && ProcessingSet.isMetadataAny(set) != settings.metadataAny && ProcessingSet.computeRecipeId(set, registries) == recipeId
            }
            for ((storage, slot) in changed) storage.setItem(slot, storage.getItem(slot).copy().also {
                ProcessingSet.setRecipe(
                    it, ProcessingSet.getCardName(it), ProcessingSet.getInputs(it, registries), ProcessingSet.getOutputs(it, registries),
                    ProcessingSet.getTimeout(it), ProcessingSet.isFuzzy(it), ProcessingSet.isSerial(it),
                    ProcessingSet.getInputPositions(it), ProcessingSet.getOutputPositions(it), registries, settings.metadataAny,
                )
            })
            return if (changed.isEmpty()) tell(player, "duplicate", made) else tell(player, "changed_settings", made, ok = true)
        }

        val storages = all.filter { AdvancedStorage.of(it) != null }
        val free = EncodeRules.firstFree(storages.map { s -> List(ProcessingStorageBlockEntity.TOTAL_SLOTS) { s.getItem(it).isEmpty } })
            ?: return tell(player, "no_processing_storage")

        val blank = BlankItems.take(player, level, snapshot, AnItems.ADVANCED_PROCESSING_SET)
            ?: return tell(player, "no_processing_set")
        blank.applyComponents(draft.componentsPatch)
        val (storageIndex, slot) = free
        storages[storageIndex].setItem(slot, blank)
        val tag = AdvancedProcessingSet.getRecipeTag(blank)
        if (tag.isEmpty()) tell(player, "saved_processing", made, ok = true) else tell(player, "saved_processing_tagged", made, tag, ok = true)
    }

    private fun InventoryTerminalMenu.entryPoint(player: ServerPlayer): BlockPos? =
        (this as InventoryTerminalMenuAccessor).advancedNodesSource()?.entryPoint
}
