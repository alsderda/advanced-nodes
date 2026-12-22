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
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket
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
 * screen. Advanced Nodes adds two things on top, both run here on the server:
 *
 * - **Save crafting recipe**: the recipe in the crafting grid goes onto a blank Instruction
 *   Set (from the player, else from network storage), which is put in the first free slot
 *   of an Advanced Instruction Storage on the terminal's network.
 * - **Processing tab**: inputs, outputs and a recipe tag the player laid out go onto a
 *   blank Advanced Processing Set, which is put in an Advanced Processing Storage.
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
        val holder = (menu as InventoryTerminalMenuAccessor).advancedNodesHolder() ?: return false
        return AnItems.isAdvancedWirelessTerminal(holder.invoke().item)
    }

    /** A menu opened. Tells the client whether it is an advanced one. */
    fun menuOpened(player: ServerPlayer, menu: AbstractContainerMenu) {
        if (menu !is InventoryTerminalMenu) return
        val advanced = isAdvanced(player, menu)
        if (advanced) advancedMenus[menu] = true
        player.connection.send(ClientboundCustomPayloadPacket(AdvancedTerminalStatePayload(menu.containerId, advanced)))
    }

    private fun openMenu(player: ServerPlayer, containerId: Int): InventoryTerminalMenu? {
        val menu = player.containerMenu as? InventoryTerminalMenu ?: return null
        if (menu.containerId != containerId || advancedMenus[menu] != true) return null
        return menu
    }

    /** Nodeworks keeps a placed terminal's menu open however far its player goes. */
    private fun inReach(player: ServerPlayer, menu: InventoryTerminalMenu): Boolean {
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

    private fun tell(player: ServerPlayer, text: String, ok: Boolean) {
        player.sendSystemMessage(Component.literal(text).withStyle(if (ok) ChatFormatting.GREEN else ChatFormatting.RED), true)
    }

    // ---- Crafting -----------------------------------------------------------

    private val craftingCheck = RecipeManager.createCheck<CraftingInput, CraftingRecipe>(RecipeType.CRAFTING)

    fun encodeCrafting(player: ServerPlayer, containerId: Int) {
        val menu = openMenu(player, containerId) ?: return
        val laid = List(9) { menu.craftingContainer.getItem(it).copyWithCount(1).takeIf { s -> !s.isEmpty } ?: ItemStack.EMPTY }
        (EncodeRules.checkCrafting(laid.map { it.isEmpty }) as? EncodeRules.Check.Refused)?.let { return tell(player, it.reason, false) }
        if (!inReach(player, menu)) return tell(player, "The terminal is too far away", false)
        val (level, snapshot) = network(player, menu) ?: return tell(player, "The terminal is not connected to a network", false)
        val input = menu.craftingContainer.asCraftInput()
        val recipe = craftingCheck.getRecipeFor(input, level).orElse(null)
            ?: return tell(player, "No crafting recipe matches the grid", false)
        val output = recipe.value().assemble(input)
        if (output.isEmpty) return tell(player, "No crafting recipe matches the grid", false)
        val grid = NeededData.of(laid, output) { trial ->
            val changed = CraftingInput.of(3, 3, trial)
            craftingCheck.getRecipeFor(changed, level).map { it.value().assemble(changed) }.orElse(ItemStack.EMPTY)
        }
        val ids = InstructionSet.idsOf(grid)
        val outputId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(output.item).toString()
        val duplicate = snapshot.crafters.any { crafter ->
            crafter.instructionSets.any { it.recipe == ids && it.outputItemId == outputId && it.outputComponents == output.componentsPatch &&
                it.ingredients.zip(grid).all { (a, b) -> ItemStack.isSameItemSameComponents(a, b) } }
        }
        if (duplicate) return tell(player, "${output.hoverName.string} is already stored on this network", false)

        val storages = NetworkWalk.members(level, menu.entryPoint(player) ?: return)
            .filterIsInstance<InstructionStorageBlockEntity>()
            .filter { AnBlockEntities.isAdvancedInstructionStorage(it.type) }
        val free = EncodeRules.firstFree(storages.map { s -> List(InstructionStorageBlockEntity.TOTAL_SLOTS) { s.getItem(it).isEmpty } })
            ?: return tell(player, "No Advanced Instruction Storage with a free slot on this network", false)

        val blank = BlankItems.take(player, level, snapshot, ModItems.INSTRUCTION_SET)
            ?: return tell(player, "Needs a blank Instruction Set in your inventory or the network", false)
        InstructionSet.setRecipe(
            blank, ids, outputId, output.count, allowSubstitutions = true,
            outputStack = output, ingredientStacks = grid,
        )
        val (storageIndex, slot) = free
        storages[storageIndex].setItem(slot, blank)
        snapshot.networkId?.let(NetworkDiscovery::invalidate)
        tell(player, "Saved ${output.hoverName.string} to Advanced Instruction Storage", true)
    }

    // ---- Processing ---------------------------------------------------------

    /** The recipe tags to suggest in the open terminal, null when it isn't an advanced one. */
    fun knownTags(player: ServerPlayer, containerId: Int): List<String>? {
        val menu = openMenu(player, containerId) ?: return null
        val (level, snapshot) = network(player, menu) ?: return null
        return RecipeTagSuggestions.onNetwork(player, level, snapshot)
    }

    fun encodeProcessing(player: ServerPlayer, containerId: Int, inputs: List<ItemStack>, outputs: List<ItemStack>, optional: BooleanArray, rawTag: String) {
        val menu = openMenu(player, containerId) ?: return
        val inCounts = inputs.map { if (it.isEmpty) 0 else it.count }
        val outCounts = outputs.map { if (it.isEmpty) 0 else it.count }
        (EncodeRules.checkProcessing(inCounts, outCounts, optional.toList()) as? EncodeRules.Check.Refused)?.let { return tell(player, it.reason, false) }
        if (!inReach(player, menu)) return tell(player, "The terminal is too far away", false)
        val (level, snapshot) = network(player, menu) ?: return tell(player, "The terminal is not connected to a network", false)
        val registries = level.registryAccess()

        val inIngredients = ArrayList<RecipeIngredient>()
        val inPositions = ArrayList<Int>()
        inputs.forEachIndexed { i, s -> if (!s.isEmpty) { inIngredients += RecipeIngredient(s.copyWithCount(1), s.count); inPositions += i } }
        val outIngredients = ArrayList<RecipeIngredient>()
        val outPositions = ArrayList<Int>()
        outputs.forEachIndexed { i, s -> if (!s.isEmpty) { outIngredients += RecipeIngredient(s.copyWithCount(1), s.count, optional = optional[i]); outPositions += i } }
        val name = outIngredients.first { !it.optional }.stack.hoverName.string

        // Built on a scratch copy first, so its recipe id can be checked before anything moves.
        val draft = ItemStack(AnItems.ADVANCED_PROCESSING_SET)
        ProcessingSet.setRecipe(
            draft, name, inIngredients, outIngredients, 0,
            inputPositions = inPositions.toIntArray(), outputPositions = outPositions.toIntArray(),
            registryAccess = registries,
        )
        AdvancedProcessingSet.setRecipeTag(draft, rawTag)
        val recipeId = ProcessingSet.computeRecipeId(draft, registries)
        if (snapshot.processingApis.any { storage -> storage.apis.any { it.name == recipeId } }) {
            return tell(player, "$name is already on this network", false)
        }

        val storages = NetworkWalk.members(level, menu.entryPoint(player) ?: return)
            .filterIsInstance<ProcessingStorageBlockEntity>()
            .filter { AdvancedStorage.of(it) != null }
        val free = EncodeRules.firstFree(storages.map { s -> List(ProcessingStorageBlockEntity.TOTAL_SLOTS) { s.getItem(it).isEmpty } })
            ?: return tell(player, "No Advanced Processing Storage with a free slot on this network", false)

        val blank = BlankItems.take(player, level, snapshot, AnItems.ADVANCED_PROCESSING_SET)
            ?: return tell(player, "Needs a blank Advanced Processing Set in your inventory or the network", false)
        blank.applyComponents(draft.componentsPatch)
        val (storageIndex, slot) = free
        storages[storageIndex].setItem(slot, blank)
        snapshot.networkId?.let(NetworkDiscovery::invalidate)
        val tag = AdvancedProcessingSet.getRecipeTag(blank)
        tell(player, "Saved $name to Advanced Processing Storage" + if (tag.isEmpty()) "" else " with tag $tag", true)
    }

    private fun InventoryTerminalMenu.entryPoint(player: ServerPlayer): net.minecraft.core.BlockPos? =
        (this as InventoryTerminalMenuAccessor).advancedNodesSource()?.entryPoint
}
