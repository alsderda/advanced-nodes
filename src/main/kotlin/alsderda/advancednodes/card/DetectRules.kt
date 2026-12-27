package alsderda.advancednodes.card

import alsderda.advancednodes.node.NodeCardEdit
import damien.nodeworks.platform.PlatformServices
import net.minecraft.core.HolderLookup
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStackTemplate
import java.util.WeakHashMap

/** Finds what the block a card faces holds and the card has no rule for yet. */
internal object DetectRules {
    private const val ITEM_AMOUNT = 64
    /** Every look goes through the whole storage, so a client can't have one each tick. The button waits longer. */
    private const val PAUSE_TICKS = 10L
    const val BUTTON_PAUSE_TICKS = 20

    private val lastLook = WeakHashMap<ServerPlayer, Long>()

    fun mayLook(player: ServerPlayer): Boolean {
        val now = PlatformServices.modState.tickCount
        // The count starts over with each world.
        if (lastLook[player]?.let { now - it in 0 until PAUSE_TICKS } == true) return false
        lastLook[player] = now
        return true
    }

    /** A rule for each such item and fluid, as many as the list has room for, none for types that are off. */
    fun of(session: NodeCardEdit.Session, settings: TransferSettings): List<TransferSettings.Entry> {
        val pos = session.pos.relative(session.side)
        val room = TransferSettings.MAX_RULES - settings.entries.size
        if (room <= 0 || !session.level.isLoaded(pos)) return emptyList()
        val face = settings.face?.resolve(session.side) ?: session.side.opposite
        val registries = session.level.registryAccess()
        val storage = PlatformServices.storage
        val known = Known(settings, registries)
        // In Stock the player sets how much to keep, more could empty the network into the block before that.
        fun amount(usual: Int) = if (settings.mode == TransferMode.STOCK) 1 else usual

        val items = LinkedHashSet<Item>()
        if (TransferType.ITEM in settings.types) storage.getItemStorage(session.level, pos, face)?.let { block ->
            // Counts nothing, it is the one call that shows every stack of any kind of storage.
            storage.countStacksByPredicate(block) { stack ->
                // Without its data: a rule for each damaged tool or potion would fill the list.
                if (items.size < room && stack.item !in items && known.items.none { it(stack) }) items += stack.item
                false
            }
        }
        val fluids = LinkedHashSet<String>()
        if (TransferType.FLUID in settings.types) storage.getFluidStorage(session.level, pos, face)?.let { tank ->
            storage.findAllFluidInfo(tank) { id ->
                if (items.size + fluids.size < room && known.fluids.none { it(id) }) ruleFor(id, registries)?.let(fluids::add)
                false
            }
        }
        return items.map { TransferSettings.Entry(ItemStackTemplate(it), amount(ITEM_AMOUNT)) } +
            fluids.map { TransferSettings.Entry(it, amount(FluidRules.BUCKET)) }
    }

    /** Null when the data is too long for a rule, or a hash no rule can hold. Never a wider rule instead: that would
     *  also move other variants of the fluid, which a storage may destroy. */
    private fun ruleFor(id: String, registries: HolderLookup.Provider): String? =
        FluidRules.rule(id).takeIf { it.length <= TransferSettings.MAX_RULE_LENGTH && FluidRules.matcher(it, registries)(id) }

    /** Those of [found] that no rule of [settings] matches. */
    fun missing(found: List<TransferSettings.Entry>, settings: TransferSettings, registries: HolderLookup.Provider): List<TransferSettings.Entry> {
        val known = Known(settings, registries)
        return found.filter { entry ->
            val item = entry.item?.create()
            if (item != null) known.items.none { it(item) }
            else FluidRules.fluidOf(entry.rule).let { id -> id == null || known.fluids.none { it(id) } }
        }
    }

    /** What the rules of [settings] match. */
    private class Known(settings: TransferSettings, registries: HolderLookup.Provider) {
        val items = settings.entries.filter { !it.isFluid }.map { it.matcher(registries) }
        val fluids = settings.entries.filter { it.isFluid }.map { it.fluidMatcher(registries) }
    }
}
