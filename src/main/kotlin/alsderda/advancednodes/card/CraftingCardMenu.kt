package alsderda.advancednodes.card

import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.screen.AdvancedHandlerOpenData
import alsderda.advancednodes.tag.RecipeTags
import damien.nodeworks.screen.MultiProcessingHandlerOpenData
import damien.nodeworks.screen.ProcessingHandlerOpenData
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.ItemStack

/** What a Crafting Card's screen starts from. Menu data always travels in
 *  a registry-aware buffer, the Nodeworks menu service just doesn't say so. */
data class CraftingCardOpenData(
    val settings: CraftingCardSettings,
    val advanced: Boolean,
    val recipes: List<Recipe>,
    val tags: List<AdvancedHandlerOpenData.TagEntry>,
    val problem: Problem?,
) {
    /** A Processing Set on the network, who else handles it, and its tag. */
    data class Recipe(val set: ProcessingHandlerOpenData.AvailableSet, val claimedBy: String, val tag: String)

    companion object {
        const val MAX_RECIPES = MultiProcessingHandlerOpenData.MAX_SETS_ON_WIRE
        private const val MAX_CLAIM = MultiProcessingHandlerOpenData.MAX_CLAIM

        val STREAM_CODEC: StreamCodec<FriendlyByteBuf, CraftingCardOpenData> = StreamCodec.of(
            { buf, d ->
                CraftingCardSettings.STREAM_CODEC.encode(buf, d.settings)
                buf.writeBoolean(d.advanced)
                buf.writeVarInt(d.recipes.size)
                for (r in d.recipes) {
                    ProcessingHandlerOpenData.encodeSet(buf, r.set)
                    buf.writeUtf(r.claimedBy.take(MAX_CLAIM), MAX_CLAIM)
                    buf.writeUtf(r.tag, RecipeTags.MAX_LENGTH)
                }
                AdvancedHandlerOpenData.encodeTags(buf, d.tags)
                Problem.writeOptional(buf as RegistryFriendlyByteBuf, d.problem)
            },
            { buf ->
                CraftingCardOpenData(
                    CraftingCardSettings.STREAM_CODEC.decode(buf), buf.readBoolean(),
                    List(buf.readVarInt().coerceIn(0, MAX_RECIPES)) {
                        Recipe(ProcessingHandlerOpenData.decodeSet(buf), buf.readUtf(MAX_CLAIM), buf.readUtf(RecipeTags.MAX_LENGTH))
                    },
                    AdvancedHandlerOpenData.decodeTags(buf), Problem.readOptional(buf as RegistryFriendlyByteBuf),
                )
            },
        )
    }
}

class CraftingCardMenu(type: MenuType<*>, id: Int, inventory: Inventory, hand: InteractionHand, val data: CraftingCardOpenData) :
    AddonCardMenu(type, id, inventory, hand, null) {

    override fun isCard(stack: ItemStack): Boolean = (stack.item as? CraftingCard)?.advanced == data.advanced

    /** The client changed something, it sends all settings each time. What another handler
     *  has is left out when the card goes to work, see [CraftingCardHandler.refreshDerived]. */
    fun apply(player: Player, settings: CraftingCardSettings) {
        val stack = card(player)
        if (isCard(stack)) CraftingCardSettings.set(stack, settings.sane(data.advanced))
    }
}
