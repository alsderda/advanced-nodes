package alsderda.advancednodes.handler

import net.minecraft.core.BlockPos
import java.util.UUID
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level

/** Something that handles recipes by their tag: an [AdvancedHandler], or an Advanced
 *  Crafting Card in an Advanced Node. [AdvancedHandlerTracker] keeps its resolution current. */
interface TagHandler {
    /** Where Nodeworks' registry and [AnTagRegistry] know it. */
    val registeredAt: BlockPos
    val dimension: ResourceKey<Level>?
    val ownNetwork: UUID?
    /** No longer at work: removed, or on no network. */
    val gone: Boolean

    /** The tag it handles, empty for none and while it handles recipes by name. */
    val activeTag: String

    /** The recipe ids [activeTag] resolved to. */
    fun derivedSetNames(): Collection<String>

    /** Re-resolve against the network, walked now when [fresh]. */
    fun refreshDerived(fresh: Boolean)

    /** What a player reads when this one already has a recipe or tag, such as "a handler at 1, 2, 3". */
    fun ownerLabel(): String
}
