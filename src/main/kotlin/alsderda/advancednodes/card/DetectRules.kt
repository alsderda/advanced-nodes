package alsderda.advancednodes.card

import alsderda.advancednodes.node.NodeCardEdit
import damien.nodeworks.platform.PlatformServices
import net.minecraft.core.registries.BuiltInRegistries

/** Finds what the block a card faces holds and the card has no rule for yet. */
internal object DetectRules {
    /** A rule for each such item and fluid, in the order the block has them, none for types that are off. */
    fun of(session: NodeCardEdit.Session, settings: TransferSettings): List<String> {
        val pos = session.pos.relative(session.side)
        if (!session.level.isLoaded(pos)) return emptyList()
        val face = settings.face?.resolve(session.side) ?: session.side.opposite
        val registries = session.level.registryAccess()
        val storage = PlatformServices.storage
        val found = LinkedHashSet<String>()
        if (TransferType.ITEM in settings.types) storage.getItemStorage(session.level, pos, face)?.let { block ->
            val known = settings.entries.filter { it.type == TransferType.ITEM }.map { it.matcher(registries) }
            // Counts nothing, it is the one call that shows every stack of any kind of storage.
            storage.countStacksByPredicate(block) { stack ->
                // By id alone: a rule with the data of each damaged tool or potion would fill the list.
                if (found.size < TransferSettings.MAX_RULES && known.none { it(stack) }) found += BuiltInRegistries.ITEM.getKey(stack.item).toString()
                false
            }
        }
        if (TransferType.FLUID in settings.types) storage.getFluidStorage(session.level, pos, face)?.let { tank ->
            val known = settings.entries.filter { it.isFluid }.map { it.fluidMatcher(registries) }
            storage.findAllFluidInfo(tank) { id -> known.none { it(id) } }.mapTo(found) { FluidRules.rule(it.fluidId) }
        }
        return found.take(TransferSettings.MAX_RULES)
    }
}
