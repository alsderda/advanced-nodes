package alsderda.advancednodes.card

import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.screen.AdvancedHandlerOpenData
import alsderda.advancednodes.screen.PlayerNetwork
import alsderda.advancednodes.tag.RecipeTags
import damien.nodeworks.network.SetCardNamePayload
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
    val name: String = "",
    /** The card is in the hand, so [recipes] are only what [PlayerNetwork] found. */
    val inHand: Boolean = false,
    /** Whether there is a network to list recipes of. Always for a card in a node. */
    val network: Boolean = true,
) {
    /** A Processing Set on the network, who else handles it, and its tag. */
    data class Recipe(val set: ProcessingHandlerOpenData.AvailableSet, val claimedBy: String, val tag: String)

    /** What the list shows: as on Nodeworks' Handlers, not what something else handles, unless it is [chosen] here. */
    fun offered(chosen: Collection<String>): List<Recipe> = recipes.filter { it.claimedBy.isEmpty() || it.set.name in chosen }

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
                buf.writeUtf(d.name.take(SetCardNamePayload.MAX_NAME_LENGTH), SetCardNamePayload.MAX_NAME_LENGTH)
                buf.writeBoolean(d.inHand)
                buf.writeBoolean(d.network)
            },
            { buf ->
                CraftingCardOpenData(
                    CraftingCardSettings.STREAM_CODEC.decode(buf), buf.readBoolean(),
                    List(buf.readVarInt().coerceIn(0, MAX_RECIPES)) {
                        Recipe(ProcessingHandlerOpenData.decodeSet(buf), buf.readUtf(MAX_CLAIM), buf.readUtf(RecipeTags.MAX_LENGTH))
                    },
                    AdvancedHandlerOpenData.decodeTags(buf), Problem.readOptional(buf as RegistryFriendlyByteBuf),
                    buf.readUtf(SetCardNamePayload.MAX_NAME_LENGTH), buf.readBoolean(), buf.readBoolean(),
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
        if (!isCard(stack)) return
        val next = settings.sane(data.advanced)
        // One from before the limit was lowered keeps what it has.
        val most = maxOf(CraftingCardSettings.maxRecipes(data.advanced), CraftingCardSettings.of(stack).recipes.size)
        CraftingCardSettings.set(stack, next.copy(recipes = next.recipes.take(most)))
    }
}
