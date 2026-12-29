package alsderda.advancednodes.star

import net.minecraft.core.BlockPos

/** Where the network has a Micro Star Storage on its list, equal to any other position there. Nodeworks looks up storage
 *  by position alone, also what an Export Chest or a card in a Node is next to. Those don't have one of these.
 *  On the network's list it also has the [star] itself, which says what goes in. */
class StarPos(corner: BlockPos, val star: MicroStar? = null) : BlockPos(corner)
