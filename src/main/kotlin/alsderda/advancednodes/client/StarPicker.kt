package alsderda.advancednodes.client

import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.network.AskStarPayload
import alsderda.advancednodes.star.MicroStarMenu
import alsderda.advancednodes.star.StarEntry
import alsderda.advancednodes.star.StarSuggestion
import damien.nodeworks.compat.renderItem
import damien.nodeworks.platform.FluidStacks
import damien.nodeworks.platform.PlatformServices
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.transfer.fluid.FluidResource
import net.neoforged.neoforge.transfer.item.ItemResource
import net.neoforged.neoforge.transfer.resource.Resource

/** The id of its fluid. */
private val StarEntry.fluidId: String get() = FluidStacks.idOf(fluid.toStack(1))

internal val StarEntry.name: String get() = when {
    missing.isNotEmpty() -> missing
    item.isEmpty -> FluidRules.nameOf(fluidId).string
    else -> item.toStack(1).hoverName.string
}

internal fun StarEntry.drawIcon(graphics: GuiGraphicsExtractor, x: Int, y: Int) {
    if (!item.isEmpty) graphics.renderItem(item.toStack(1), x, y)
    else if (!fluid.isEmpty) PlatformServices.fluidRenderer.render(graphics, fluidId, x, y, 16)
}

/** What a player can add to the list of a Micro Star Storage: what its network has and no such storage has a slot for,
 *  and with a [search] everything else too. */
internal class StarPicker(private val menu: MicroStarMenu, rowH: Int) {
    val list = ScrollPane(rowH)
    var isOpen = false
        private set
    var search = ""
        set(value) {
            if (field == value) return
            field = value
            list.first = 0
            update()
        }
    var rows = emptyList<StarSuggestion>()
        private set

    /** What the server sent, in the order it was first seen, so nothing moves away from under the mouse. */
    private val known = LinkedHashMap<Resource, Named>()
    private var sent: List<StarSuggestion>? = null
    private var entries: List<StarEntry>? = null
    private var askIn = 0

    /** Whether the server has answered. */
    val isReady: Boolean get() = sent != null

    private class Named(val suggestion: StarSuggestion) {
        val resource: Resource get() = suggestion.entry.resource
        val name = suggestion.entry.name.lowercase()
        private val id = suggestion.entry.let { if (it.item.isEmpty) it.fluidId else BuiltInRegistries.ITEM.getKey(it.item.item).toString() }

        fun matches(text: String) = text in name || text in id
    }

    private var everything: List<Named>? = null

    /** Every item or fluid without data. The names of a big pack take a moment, so only once someone searches. */
    private fun everything(): List<Named> = everything ?: run {
        val entries = if (menu.settings.fluids) FluidRules.sources().map { StarEntry(fluid = FluidResource.of(it)) }
            else BuiltInRegistries.ITEM.filter { it.isEnabled(Minecraft.getInstance().level!!.enabledFeatures()) && ItemStack(it).maxStackSize > 1 }.map { StarEntry(item = ItemResource.of(it)) }
        entries.filter { !it.isFree }.map { Named(StarSuggestion(it, false)) }.also { everything = it }
    }

    fun open() {
        isOpen = true
        search = ""
        menu.suggestions = null
        sent = null
        everything = null
        known.clear()
        rows = emptyList()
        list.first = 0
        askIn = 0
        tick()
    }

    fun close() {
        isOpen = false
    }

    fun tick() {
        if (!isOpen) return
        if (askIn-- <= 0) {
            PlatformServices.clientNetworking.sendToServer(AskStarPayload(menu.containerId))
            // The network may only just have begun to count what it has.
            askIn = if (known.isEmpty()) SOON else LATER
        }
        if (menu.suggestions === sent && menu.entries === entries) return
        val next = menu.suggestions
        if (next != null && next !== sent) {
            val named = next.associate { it.entry.resource to Named(it) }
            known.keys.retainAll(named.keys)
            known += named
        }
        sent = next
        entries = menu.entries
        update()
    }

    private fun update() {
        val listed = menu.entries.mapTo(HashSet()) { it.resource }
        val (taken, free) = known.values.filter { it.resource !in listed }.partition { it.suggestion.taken }
        val text = search.trim().lowercase()
        val shown = if (text.isEmpty()) free else free.filter { it.matches(text) } +
            (taken + everything().filter { it.resource !in known && it.resource !in listed }).filter { it.matches(text) }.sortedBy { it.name }
        rows = shown.map { it.suggestion }
        list.rows = rows.size
    }

    private companion object {
        const val SOON = 15
        const val LATER = 60
    }
}
