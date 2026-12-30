package alsderda.advancednodes.star

import net.minecraft.core.BlockPos

/** Where the network has a Micro Star Storage on its list, equal to any other position there. Nodeworks looks up storage
 *  by position alone, also what an Export Chest or a card in a Node is next to. Those don't have one of these.
 *  Nodeworks can reuse an equal network snapshot after a rebuild at the same corner. Look up the current
 *  storage for its filters, just as we do for the inventory itself. */
class StarPos(corner: BlockPos, private val stars: MicroStars? = null) : BlockPos(corner) {
    val star: MicroStar? get() = stars?.at(this)?.takeIf { it.corner == this }
}
