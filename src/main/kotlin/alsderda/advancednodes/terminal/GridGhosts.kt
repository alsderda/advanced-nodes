package alsderda.advancednodes.terminal

import alsderda.advancednodes.mixin.InventoryTerminalMenuAccessor
import alsderda.advancednodes.network.GridGhostsPayload
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.script.NetworkStorageHelper
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.Ingredient
import java.util.WeakHashMap

/**
 * What a recipe from JEI still misses in the crafting grid of an Advanced Terminal. Such a slot
 * shows its item as a ghost. The recipe can be saved like that, and crafted once the network has
 * what is missing, which leaves storage only for that craft.
 *
 * Nodeworks' result slot stays empty while there are ghosts, or something could be taken out of it that
 * nothing was used for. Only a click on it puts the missing items in the grid, and the craft is an ordinary one.
 *
 * Runs on the server, called from `InventoryTerminalMenuMixin`. The client only shows what
 * [GridGhostsPayload] tells it.
 */
object GridGhosts {
    private const val SLOTS = 9
    private const val CHECK_TICKS = 5

    /** [items] are the ids the recipe takes in this slot, [ingredient] is null when JEI shows something the recipe itself doesn't list. */
    private class Ghost(val shown: ItemStack, val items: List<String>, val ingredient: Ingredient?)

    /** A recipe the client is about to fill the grid with, as JEI shows it. */
    private class Next(val recipe: Identifier, val stacks: List<ItemStack>)

    /** One item to take from the network, the variant with exactly this data. */
    private data class Pick(val item: String, val data: DataComponentPatch)

    private class Grid {
        val ghosts = arrayOfNulls<Ghost>(SLOTS)
        /** The recipe as it was filled in, with the slots that got their item. */
        val recipe = arrayOfNulls<Ghost>(SLOTS)
        /** What the grid held when the craft started that is running now. All of it is ghosts again afterwards, for the next one. */
        var crafting: List<Ghost?>? = null
        var next: Next? = null
        /** The old items are still on their way out of the grid, a slot that holds one can be a ghost afterwards. */
        var filling = false
        var sent = GridGhostsPayload(0, List(SLOTS) { ItemStack.EMPTY }, 0, ItemStack.EMPTY)
    }

    /** Weak, so a closed menu goes. */
    private val grids = WeakHashMap<InventoryTerminalMenu, Grid>()

    fun menuOpened(menu: InventoryTerminalMenu) {
        grids[menu] = Grid()
    }

    /** Null on the client's copy of a menu too, which in singleplayer is on another thread. */
    private fun gridOf(menu: InventoryTerminalMenu): Grid? = if (menu.playerInventory.player is ServerPlayer) grids[menu] else null

    private fun idOf(stack: ItemStack) = BuiltInRegistries.ITEM.getKey(stack.item).toString()

    /** Nodeworks only sends the ids of what JEI shows, not the data that tells one potion from another. */
    fun announce(menu: InventoryTerminalMenu, recipe: Identifier, stacks: List<ItemStack>) {
        gridOf(menu)?.next = Next(recipe, stacks)
    }

    @JvmStatic
    fun beforeFill(menu: InventoryTerminalMenu, recipe: Identifier?, shown: List<String>) {
        val grid = gridOf(menu) ?: return
        val next = grid.next?.takeIf { it.recipe == recipe }
        grid.next = null
        grid.ghosts.fill(null)
        grid.recipe.fill(null)
        grid.filling = true
        if (next == null) return
        // As the fill itself does it, so that both agree on what goes in which slot.
        val access = menu as InventoryTerminalMenuAccessor
        val ingredients = access.advancedNodesIngredients(recipe)
        val claimed = BooleanArray(ingredients.size)
        for (slot in 0 until SLOTS) {
            val id = shown.getOrNull(slot).orEmpty()
            if (id.isEmpty()) continue
            val before = claimed.copyOf()
            val items = access.advancedNodesCandidates(id, ingredients, claimed)
            val stack = next.stacks.getOrNull(slot)?.takeIf { !it.isEmpty && idOf(it) == id } ?: continue
            grid.ghosts[slot] = Ghost(stack.copyWithCount(1), items, claimed.indices.firstOrNull { claimed[it] != before[it] }?.let(ingredients::get))
        }
    }

    @JvmStatic
    fun afterFill(menu: InventoryTerminalMenu) {
        val grid = gridOf(menu) ?: return
        grid.filling = false
        // The rest of a chest is of the planks that are there, not of those JEI happened to show.
        val used = (0 until SLOTS).mapNotNull { slot ->
            val real = menu.craftingContainer.getItem(slot)
            grid.ghosts[slot]?.takeIf { !real.isEmpty }?.let { it.items to real }
        }.reversed().toMap()
        for (slot in 0 until SLOTS) {
            val ghost = grid.ghosts[slot]?.takeIf { it.shown.componentsPatch.isEmpty } ?: continue
            val real = used[ghost.items] ?: continue
            grid.ghosts[slot] = Ghost(ItemStack(real.item), ghost.items, ghost.ingredient)
        }
        grid.ghosts.copyInto(grid.recipe)
        gridChanged(menu)
    }

    /** Whether the grid still misses something. What is there must not be taken for another, smaller recipe. */
    @JvmStatic
    fun waiting(menu: InventoryTerminalMenu): Boolean {
        val grid = gridOf(menu) ?: return false
        return grid.ghosts.indices.any { grid.ghosts[it] != null && menu.craftingContainer.getItem(it).isEmpty }
    }

    /** Whatever got into a ghost's slot takes its place. */
    @JvmStatic
    fun gridChanged(menu: InventoryTerminalMenu) {
        val grid = gridOf(menu) ?: return
        if (grid.filling || grid.crafting != null) return
        for (slot in 0 until SLOTS) if (!menu.craftingContainer.getItem(slot).isEmpty) grid.ghosts[slot] = null
        send(menu, grid)
    }

    @JvmStatic
    fun clear(menu: InventoryTerminalMenu) {
        val grid = gridOf(menu) ?: return
        if (grid.ghosts.all { it == null }) return
        grid.ghosts.fill(null)
        menu.slotsChanged(menu.craftingContainer)
    }

    /** A click with an empty hand takes a ghost away, one on the result gets what is missing. */
    @JvmStatic
    fun beforeClick(menu: InventoryTerminalMenu, menuSlot: Int, type: ContainerInput) {
        gridOf(menu)?.crafting = null
        if (menuSlot == InventoryTerminalMenu.CRAFT_OUTPUT_SLOT) return fetch(menu, type)
        val slot = menuSlot - InventoryTerminalMenu.CRAFT_INPUT_START
        if (slot !in 0 until SLOTS || (type != ContainerInput.PICKUP && type != ContainerInput.QUICK_MOVE)) return
        val grid = gridOf(menu) ?: return
        if (grid.ghosts[slot] == null || !menu.carried.isEmpty) return
        grid.ghosts[slot] = null
        menu.slotsChanged(menu.craftingContainer)
    }

    /** The recipe in the grid, whether its items are there or not. */
    fun laidOut(menu: InventoryTerminalMenu): List<ItemStack> {
        val ghosts = gridOf(menu)?.ghosts
        return List(SLOTS) { slot ->
            val stack = menu.craftingContainer.getItem(slot).takeIf { !it.isEmpty } ?: ghosts?.get(slot)?.shown
            stack?.copyWithCount(1) ?: ItemStack.EMPTY
        }
    }

    fun tick(tick: Long) {
        if (tick % CHECK_TICKS != 0L) return
        for ((menu, grid) in grids.entries.toList()) if (menu.playerInventory.player.containerMenu === menu && grid.ghosts.any { it != null }) send(menu, grid)
    }

    /** Puts what is missing into the grid when the network has all of it, for the craft the player just clicked. */
    private fun fetch(menu: InventoryTerminalMenu, type: ContainerInput) {
        if (type != ContainerInput.PICKUP && type != ContainerInput.QUICK_MOVE && type != ContainerInput.THROW) return
        val grid = gridOf(menu) ?: return
        val player = menu.playerInventory.player as? ServerPlayer ?: return
        if (!waiting(menu) || !AdvancedTerminal.inReach(player, menu)) return
        val laid = laidOut(menu)
        val result = AdvancedTerminal.craft(laid, player.level())
        if (result.isEmpty) return
        val carried = menu.carried
        val fits = carried.isEmpty || ItemStack.isSameItemSameComponents(carried, result) && carried.count + result.count <= carried.maxStackSize
        if (type == ContainerInput.PICKUP && !fits) return

        val access = menu as InventoryTerminalMenuAccessor
        val level = access.advancedNodesLevel() ?: return
        val snapshot = access.advancedNodesSnapshot() ?: return
        val cache = access.advancedNodesCache() ?: return
        val picks = picks(menu, grid)
        val slots = grid.ghosts.indices.filter { grid.ghosts[it] != null }
        if (slots.any { picks[it] == null }) return
        val fetched = slots.map { slot -> picks[slot]!!.let { access.advancedNodesExtract(level, snapshot, cache, it.item, 1L, it.data, true).firstOrNull() } }
        access.advancedNodesSyncNow(true)
        if (fetched.any { it == null }) {
            // The storage changed since the network last looked.
            for (stack in fetched) if (stack != null) {
                stack.shrink(NetworkStorageHelper.insertItemStack(level, snapshot, stack, cache, channel = menu.channel))
                if (!stack.isEmpty) menu.playerInventory.placeItemBackInInventory(stack)
            }
            return
        }
        grid.crafting = List(SLOTS) { slot ->
            grid.ghosts[slot] ?: laid[slot].takeIf { !it.isEmpty }?.let { real ->
                val filled = grid.recipe[slot]?.takeIf { idOf(real) in it.items && it.shown.componentsPatch.isEmpty }
                if (filled != null) Ghost(ItemStack(real.item), filled.items, filled.ingredient) else Ghost(real, listOf(idOf(real)), null)
            }
        }
        for ((i, slot) in slots.withIndex()) menu.craftingContainer.setItem(slot, fetched[i]!!)
    }

    @JvmStatic
    fun afterClick(menu: InventoryTerminalMenu) {
        val grid = gridOf(menu) ?: return
        val recipe = grid.crafting ?: return
        grid.crafting = null
        for (slot in 0 until SLOTS) if (menu.craftingContainer.getItem(slot).isEmpty) grid.ghosts[slot] = recipe[slot]
        menu.slotsChanged(menu.craftingContainer)
    }

    /** What the network has for each ghost, null for one it has nothing for. */
    private fun picks(menu: InventoryTerminalMenu, grid: Grid): List<Pick?> {
        val access = menu as InventoryTerminalMenuAccessor
        val level = access.advancedNodesLevel()
        val snapshot = access.advancedNodesSnapshot()
        val cache = access.advancedNodesCache()
        if (level == null || snapshot == null || cache == null) return List(SLOTS) { null }
        val used = HashMap<Pick, Long>()
        val counts = HashMap<String, Long>()
        fun use(pick: Pick): Boolean {
            val before = used[pick] ?: 0L
            if (access.advancedNodesCount(cache, level, snapshot, pick.item, pick.data) <= before) return false
            used[pick] = before + 1
            return true
        }
        return grid.ghosts.map { ghost ->
            if (ghost == null) return@map null
            val shown = idOf(ghost.shown)
            // A recipe that shows data, such as a potion's, makes something else from the same item without it.
            if (!ghost.shown.componentsPatch.isEmpty) return@map Pick(shown, ghost.shown.componentsPatch).takeIf(::use)
            val stocked = ghost.items.filter { counts.getOrPut(it) { access.advancedNodesCount(cache, it) } > 0 }
            stocked.sortedWith(compareByDescending<String> { it == shown }.thenByDescending { counts[it] }).firstNotNullOfOrNull { id ->
                Pick(id, DataComponentPatch.EMPTY).takeIf(::use) ?: cache.variantsOf(id).asSequence()
                    .filter { ghost.ingredient?.test(ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(id))).also { s -> s.applyComponents(it.componentsPatch) }) != false }
                    .map { Pick(id, it.componentsPatch) }.firstOrNull(::use)
            }
        }
    }

    private fun send(menu: InventoryTerminalMenu, grid: Grid) {
        val player = menu.playerInventory.player as? ServerPlayer ?: return
        val ghosts = grid.ghosts.map { it?.shown ?: ItemStack.EMPTY }
        val picks = if (ghosts.all { it.isEmpty }) null else picks(menu, grid)
        val missing = picks?.indices?.filter { grid.ghosts[it] != null && picks[it] == null }?.fold(0) { mask, slot -> mask or (1 shl slot) } ?: 0
        val before = grid.sent
        val sameGhosts = ghosts.indices.all { ItemStack.matches(ghosts[it], before.ghosts[it]) }
        val result = if (picks == null) ItemStack.EMPTY else AdvancedTerminal.craft(laidOut(menu), player.level())
        if (sameGhosts && missing == before.missing && ItemStack.matches(result, before.result)) return
        grid.sent = GridGhostsPayload(menu.containerId, ghosts, missing, result)
        player.connection.send(ClientboundCustomPayloadPacket(grid.sent))
    }
}
