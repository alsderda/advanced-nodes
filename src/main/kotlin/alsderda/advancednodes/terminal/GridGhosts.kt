package alsderda.advancednodes.terminal

import alsderda.advancednodes.mixin.InventoryTerminalMenuAccessor
import alsderda.advancednodes.network.GridGhostsPayload
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.script.NetworkStorageHelper
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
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
    /** Each costs a search through all recipes. */
    private const val MAX_KINDS = 8

    /** [items] are the ids the recipe takes in this slot, [ingredient] is null when JEI shows something the recipe itself doesn't list. */
    private class Ghost(val shown: ItemStack, val items: List<String>, val ingredient: Ingredient?)

    /** A recipe the client is about to fill the grid with, as JEI shows it. */
    private class Next(val recipe: Identifier, val stacks: List<ItemStack>, val preferred: Int)

    /** One item to take from the network, the variant with exactly this data. */
    private data class Pick(val item: String, val data: DataComponentPatch)

    private class Grid {
        val ghosts = arrayOfNulls<Ghost>(SLOTS)
        /** The recipe as it was filled in, with the slots that got their item. */
        val recipe = arrayOfNulls<Ghost>(SLOTS)
        /** The whole recipe, once ghosts were used for a craft. What a craft leaves empty is a ghost again, also when
         *  auto-pull refilled the grid in between. Ends when the player changes the grid by hand. */
        var kept: List<Ghost?>? = null
        /** A click on the result is being handled, the grid changes several times until it is done. */
        var crafting = false
        /** What the last [Plan] was made from: nothing changes until one of these does. */
        var seen: List<Any?>? = null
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
    fun announce(menu: InventoryTerminalMenu, recipe: Identifier, stacks: List<ItemStack>, preferred: Int) {
        gridOf(menu)?.next = Next(recipe, stacks, preferred)
    }

    /** What Nodeworks may fill in of [shown]. An ingredient with data stays a ghost, it would take the item with any other data. */
    @JvmStatic
    fun beforeFill(menu: InventoryTerminalMenu, recipe: Identifier?, shown: List<String>): List<String> {
        val grid = gridOf(menu) ?: return shown
        val next = grid.next?.takeIf { it.recipe == recipe }
        grid.next = null
        grid.ghosts.fill(null)
        grid.recipe.fill(null)
        grid.kept = null
        grid.filling = true
        if (next == null) return shown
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
            val accepted = if (next.preferred and (1 shl slot) != 0 && id in items) listOf(id) else items
            grid.ghosts[slot] = Ghost(stack.copyWithCount(1), accepted, claimed.indices.firstOrNull { claimed[it] != before[it] }?.let(ingredients::get))
        }
        return shown.mapIndexed { slot, id -> if (grid.ghosts.getOrNull(slot)?.shown?.componentsPatch?.isEmpty == false) "" else id }
    }

    /** Keep the initial pull and later ghost refills on the same ingredient. */
    @JvmStatic
    fun fillCandidates(menu: InventoryTerminalMenu, slot: Int, candidates: List<String>): List<String> {
        val only = gridOf(menu)?.ghosts?.getOrNull(slot)?.items?.singleOrNull() ?: return candidates
        return if (only in candidates) listOf(only) else candidates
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
        // An ingredient auto-pull couldn't refill counts too, a batch would go on without a rocket's star.
        return grid.ghosts.indices.any { (grid.ghosts[it] ?: grid.kept?.get(it)) != null && menu.craftingContainer.getItem(it).isEmpty }
    }

    /** Whatever got into a ghost's slot takes its place. */
    @JvmStatic
    fun gridChanged(menu: InventoryTerminalMenu) {
        val grid = gridOf(menu) ?: return
        if (grid.filling || grid.crafting) return
        for (slot in 0 until SLOTS) if (!menu.craftingContainer.getItem(slot).isEmpty) grid.ghosts[slot] = null
        send(menu, grid)
    }

    @JvmStatic
    fun clear(menu: InventoryTerminalMenu) {
        val grid = gridOf(menu) ?: return
        grid.kept = null
        if (grid.ghosts.all { it == null }) return
        grid.ghosts.fill(null)
        menu.slotsChanged(menu.craftingContainer)
    }

    /** A click with an empty hand takes a ghost away, one on the result gets what is missing. */
    @JvmStatic
    fun beforeClick(menu: InventoryTerminalMenu, menuSlot: Int, type: ContainerInput) {
        val grid = gridOf(menu) ?: return
        grid.crafting = false
        if (menuSlot == InventoryTerminalMenu.CRAFT_OUTPUT_SLOT) {
            if (waiting(menu)) fetch(menu, grid, type)
            else if (!holdsKept(menu, grid)) grid.kept = null
            grid.crafting = grid.kept != null
            return
        }
        val slot = menuSlot - InventoryTerminalMenu.CRAFT_INPUT_START
        if (slot !in 0 until SLOTS) return
        grid.kept = null
        if (type != ContainerInput.PICKUP && type != ContainerInput.QUICK_MOVE) return
        if (grid.ghosts[slot] == null || !menu.carried.isEmpty) return
        grid.ghosts[slot] = null
        menu.slotsChanged(menu.craftingContainer)
    }

    /** Items were moved into or out of the grid by hand, other than by a click on one of its slots. */
    @JvmStatic
    fun rearranged(menu: InventoryTerminalMenu) {
        gridOf(menu)?.kept = null
    }

    /** The recipe in the grid, whether its items are there or not, exactly as the player was last shown it. */
    fun laidOut(menu: InventoryTerminalMenu): List<ItemStack> {
        val ghosts = gridOf(menu)?.sent?.ghosts
        return laid(menu) { ghosts?.get(it) }
    }

    private fun laid(menu: InventoryTerminalMenu, ghost: (Int) -> ItemStack?): List<ItemStack> = List(SLOTS) { slot ->
        val stack = menu.craftingContainer.getItem(slot).takeIf { !it.isEmpty } ?: ghost(slot)
        stack?.copyWithCount(1) ?: ItemStack.EMPTY
    }

    fun tick(tick: Long) {
        if (tick % CHECK_TICKS != 0L) return
        // Not over a copy: closed menus can go between counting and copying them, which toList doesn't survive.
        for ((menu, grid) in grids) if (menu.playerInventory.player.containerMenu === menu && grid.ghosts.any { it != null } && grid.seen != stock(menu)) send(menu, grid)
    }

    /** Changes whenever what the network has for the ghosts may have changed. */
    private fun stock(menu: InventoryTerminalMenu): List<Any?> {
        val access = menu as InventoryTerminalMenuAccessor
        val cache = access.advancedNodesCache()
        return listOf(cache, cache?.version, menu.channel, access.advancedNodesSnapshot() == null)
    }

    /** Puts what is missing into the grid when the network has all of it, for the craft the player just clicked. */
    private fun fetch(menu: InventoryTerminalMenu, grid: Grid, type: ContainerInput) {
        grid.kept = null
        if (type != ContainerInput.PICKUP && type != ContainerInput.QUICK_MOVE && type != ContainerInput.THROW) return
        val player = menu.playerInventory.player as? ServerPlayer ?: return
        if (!AdvancedTerminal.inReach(player, menu)) return
        val plan = plan(menu, grid)
        val result = plan.result
        // Something else than the player saw when they clicked. They see it now, and can click again.
        if (!ItemStack.matches(result, grid.sent.result)) return send(menu, grid)
        if (plan.missing != 0 || result.isEmpty) return
        val carried = menu.carried
        val fits = carried.isEmpty || ItemStack.isSameItemSameComponents(carried, result) && carried.count + result.count <= carried.maxStackSize
        if (type == ContainerInput.PICKUP && !fits) return

        val access = menu as InventoryTerminalMenuAccessor
        if (type == ContainerInput.QUICK_MOVE && !access.advancedNodesFits(result)) return
        val level = access.advancedNodesLevel() ?: return
        val snapshot = access.advancedNodesSnapshot() ?: return
        val recipe = List(SLOTS) { slot ->
            grid.ghosts[slot] ?: plan.stacks[slot].takeIf { !it.isEmpty }?.let { real ->
                val filled = grid.recipe[slot]?.takeIf { idOf(real) in it.items && it.shown.componentsPatch.isEmpty }
                if (filled != null) Ghost(ItemStack(real.item), filled.items, filled.ingredient) else Ghost(real, listOf(idOf(real)), null)
            }
        }
        access.advancedNodesSyncNow(true)
        // Every change of the grid would sync the menu, which can switch its channel halfway.
        access.advancedNodesSuppress(true)
        try {
            if (!take(menu, plan, grid, level, snapshot)) return
            grid.kept = recipe
        } finally {
            access.advancedNodesSuppress(false)
            menu.slotsChanged(menu.craftingContainer)
        }
    }

    /** False when something was gone. */
    private fun take(menu: InventoryTerminalMenu, plan: Plan, grid: Grid, level: ServerLevel, snapshot: NetworkSnapshot): Boolean {
        val access = menu as InventoryTerminalMenuAccessor
        for (slot in 0 until SLOTS) {
            if (grid.ghosts[slot] == null) continue
            val stack = plan.stacks[slot]
            // Straight into the grid one by one: when the storage changed since the network last looked, or a
            // storage fails, what was taken so far is safe there and the rest is still a ghost.
            val taken = access.advancedNodesExtract(level, snapshot, access.advancedNodesCache(), idOf(stack), 1L, stack.componentsPatch, true).firstOrNull() ?: return false
            menu.craftingContainer.setItem(slot, taken)
        }
        return true
    }

    /** Whether the grid still holds the kept recipe, refilled by auto-pull. */
    private fun holdsKept(menu: InventoryTerminalMenu, grid: Grid): Boolean {
        val kept = grid.kept ?: return false
        return kept.indices.all { slot ->
            val real = menu.craftingContainer.getItem(slot)
            if (real.isEmpty) kept[slot] == null else kept[slot]?.items?.contains(idOf(real)) == true
        }
    }

    @JvmStatic
    fun afterClick(menu: InventoryTerminalMenu) {
        val grid = gridOf(menu) ?: return
        if (!grid.crafting) return
        grid.crafting = false
        restore(menu, grid)
    }

    /** A shift-click's crafts are done, which can be many ticks after the click. */
    @JvmStatic
    fun batchDone(menu: InventoryTerminalMenu) {
        val grid = gridOf(menu) ?: return
        if (!grid.crafting) restore(menu, grid)
    }

    private fun restore(menu: InventoryTerminalMenu, grid: Grid) {
        val kept = grid.kept ?: return
        putLeftoversAway(menu, kept)
        for (slot in 0 until SLOTS) grid.ghosts[slot] = if (menu.craftingContainer.getItem(slot).isEmpty) kept[slot] else null
        menu.slotsChanged(menu.craftingContainer)
    }

    /** What a craft left in place of an ingredient, such as a cake's buckets, would keep the recipe from coming back. */
    private fun putLeftoversAway(menu: InventoryTerminalMenu, kept: List<Ghost?>) {
        val access = menu as InventoryTerminalMenuAccessor
        val level = access.advancedNodesLevel() ?: return
        val snapshot = access.advancedNodesSnapshot() ?: return
        access.advancedNodesSuppress(true)
        try {
            for (slot in 0 until SLOTS) {
                val stack = menu.craftingContainer.getItem(slot)
                if (stack.isEmpty || kept[slot]?.items?.contains(idOf(stack)) != false) continue
                stack.shrink(NetworkStorageHelper.insertItemStack(level, snapshot, stack, access.advancedNodesCache(), channel = menu.channel))
                menu.craftingContainer.setItem(slot, ItemStack.EMPTY)
                if (!stack.isEmpty) menu.playerInventory.placeItemBackInInventory(stack)
                access.advancedNodesSyncNow(true)
            }
        } finally {
            access.advancedNodesSuppress(false)
        }
    }

    /** [stacks] is what the grid shows: the items a craft would take now, or the recipe as it was filled in
     *  while there is none. [missing] has a bit for each slot that keeps it from being crafted. */
    private class Plan(val stacks: List<ItemStack>, val missing: Int, val result: ItemStack)

    private fun plan(menu: InventoryTerminalMenu, grid: Grid): Plan {
        val laid = laid(menu) { grid.ghosts[it]?.shown }
        if (!waiting(menu)) return Plan(laid, 0, ItemStack.EMPTY)
        val level = (menu.playerInventory.player as ServerPlayer).level()
        val picks = picks(menu, grid)
        fun mask(of: (Int) -> Boolean) = (0 until SLOTS).filter { grid.ghosts[it] != null && of(it) }.fold(0) { mask, slot -> mask or (1 shl slot) }
        val missing = mask { picks[it] == null }
        if (missing != 0) return Plan(laid, missing, AdvancedTerminal.craft(laid, level))
        val used = laid.mapIndexed { slot, stack -> picks[slot] ?: stack }
        val result = AdvancedTerminal.craft(used, level)
        if (!result.isEmpty) return Plan(used, 0, result)
        // Such as a pressure plate of two kinds of planks: each is in stock, but they don't go together.
        val kinds = grid.ghosts.filterNotNull().flatMap { it.items }.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        val cache = (menu as InventoryTerminalMenuAccessor).advancedNodesCache()
        for (kind in kinds.filter { cache != null && menu.advancedNodesCount(cache, it) > 1 }.take(MAX_KINDS)) {
            val alike = picks(menu, grid, kind)
            if (alike.indices.any { grid.ghosts[it] != null && alike[it] == null }) continue
            val stacks = laid.mapIndexed { slot, stack -> alike[slot] ?: stack }
            val made = AdvancedTerminal.craft(stacks, level)
            if (!made.isEmpty) return Plan(stacks, 0, made)
        }
        return Plan(laid, mask { !ItemStack.isSameItemSameComponents(picks[it]!!, laid[it]) }, AdvancedTerminal.craft(laid, level))
    }

    /** What the network has for each ghost, null for one it has nothing for. As with Metadata: Exact only plain or worn
     *  copies, nobody wants their enchanted bow in a dispenser. [first] goes before other items a slot takes. */
    private fun picks(menu: InventoryTerminalMenu, grid: Grid, first: String? = null): List<ItemStack?> {
        val access = menu as InventoryTerminalMenuAccessor
        val level = access.advancedNodesLevel()
        val snapshot = access.advancedNodesSnapshot()
        val cache = access.advancedNodesCache()
        if (level == null || snapshot == null || cache == null) return List(SLOTS) { null }
        val used = HashMap<Pick, Long>()
        val counts = HashMap<String, Long>()
        fun use(pick: Pick): ItemStack? {
            val before = used[pick] ?: 0L
            if (access.advancedNodesCount(cache, level, snapshot, pick.item, pick.data) <= before) return null
            used[pick] = before + 1
            return stackOf(pick)
        }
        return grid.ghosts.map { ghost ->
            if (ghost == null) return@map null
            val shown = idOf(ghost.shown)
            // A recipe that shows data, such as a potion's, makes something else from the same item without it.
            if (!ghost.shown.componentsPatch.isEmpty) return@map use(Pick(shown, ghost.shown.componentsPatch))
            val stocked = ghost.items.filter { counts.getOrPut(it) { access.advancedNodesCount(cache, it) } > 0 }
            stocked.sortedWith(compareByDescending<String> { it == first }.thenByDescending { it == shown }.thenByDescending { counts[it] }).firstNotNullOfOrNull { id ->
                use(Pick(id, DataComponentPatch.EMPTY)) ?: cache.variantsOf(id).asSequence().map { Pick(id, it.componentsPatch) }
                    .filter { pick -> pick.data.forget { it == DataComponents.DAMAGE }.isEmpty && ghost.ingredient?.test(stackOf(pick)) != false }
                    .firstNotNullOfOrNull(::use)
            }
        }
    }

    private fun stackOf(pick: Pick) = ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(pick.item))).also { it.applyComponents(pick.data) }

    private fun send(menu: InventoryTerminalMenu, grid: Grid) {
        val player = menu.playerInventory.player as? ServerPlayer ?: return
        grid.seen = stock(menu)
        val plan = plan(menu, grid)
        val ghosts = List(SLOTS) { if (grid.ghosts[it] == null) ItemStack.EMPTY else plan.stacks[it] }
        val before = grid.sent
        if (ghosts.indices.all { ItemStack.matches(ghosts[it], before.ghosts[it]) } && plan.missing == before.missing && ItemStack.matches(plan.result, before.result)) return
        grid.sent = GridGhostsPayload(menu.containerId, ghosts, plan.missing, plan.result)
        player.connection.send(ClientboundCustomPayloadPacket(grid.sent))
    }
}
