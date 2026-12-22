package alsderda.advancednodes.item

import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.screen.RecipeTagSuggestions
import alsderda.advancednodes.bridge.RecipeMenuTag
import alsderda.advancednodes.network.RecipeTagsPayload
import alsderda.advancednodes.tag.RecipeTags
import damien.nodeworks.screen.ProcessingSetScreenHandler
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket
import net.minecraft.ChatFormatting
import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.CustomData
import java.util.function.Consumer

/**
 * The Advanced Processing Set: a Nodeworks Processing Set item registered as
 * `advanced_nodes:advanced_processing_set`, which can carry one recipe tag, such as
 * `smelting`. It is a Processing Set in every other way: right-click opens Nodeworks'
 * recipe editor, it fits any Processing Storage, and its recipe id leaves the tag out, so
 * retagging keeps every binding. Only an Advanced Processing Storage indexes the tag for
 * Tags mode.
 *
 * The tag lives in the set's custom data under `recipeTag`, the key earlier fork builds
 * used on ordinary sets, so an upgraded set keeps its tag.
 */
object AdvancedProcessingSet {
    /** Custom data key of the tag, shared with earlier fork builds' ordinary sets. */
    const val RECIPE_TAG_KEY = "recipeTag"

    /** Is [stack] an Advanced Processing Set? */
    @JvmStatic
    fun isAdvanced(stack: ItemStack): Boolean = AnItems.isAdvancedSet(stack.item)

    @JvmStatic
    fun menuOpened(player: Player, hand: InteractionHand) {
        if (player !is ServerPlayer) return
        val menu = player.containerMenu as? ProcessingSetScreenHandler ?: return
        val stack = player.getItemInHand(hand)
        if (!isAdvanced(stack)) return
        player.connection.send(ClientboundCustomPayloadPacket(
            RecipeTagsPayload(menu.containerId, getRecipeTag(stack), RecipeTagSuggestions.forPlayer(player))
        ))
    }

    fun applyTag(player: Player, id: Int, raw: String) {
        val menu = player.containerMenu as? ProcessingSetScreenHandler ?: return
        if (menu.containerId != id) return
        RecipeMenuTag::class.java.cast(menu).advancedNodesEditTag(player, RecipeTags.normalize(raw))
    }

    /** The tag line under Nodeworks' own tooltip: the tag of an Advanced set, or the
     *  kept-but-unused tag an earlier fork build put on an ordinary set. */
    @JvmStatic
    fun appendTooltip(stack: ItemStack, tooltip: Consumer<Component>) {
        val tag = getRecipeTag(stack)
        if (isAdvanced(stack)) {
            tooltip.accept(
                if (tag.isEmpty()) Component.translatable("tooltip.advanced_nodes.no_tag").withStyle(ChatFormatting.DARK_GRAY)
                else Component.translatable("tooltip.advanced_nodes.tag", tag).withStyle(ChatFormatting.GRAY)
            )
            tooltip.accept(Component.translatable("tooltip.advanced_nodes.reset_hint").withStyle(ChatFormatting.DARK_GRAY))
        } else if (tag.isNotEmpty()) {
            tooltip.accept(Component.translatable("tooltip.advanced_nodes.legacy_tag", tag).withStyle(ChatFormatting.GOLD))
        }
    }

    /** The set's tag, or empty for none. Reads any Processing Set, so an ordinary set
     *  carrying a tag from an earlier fork build answers too. */
    @JvmStatic
    fun getRecipeTag(stack: ItemStack): String {
        val data = stack.get(DataComponents.CUSTOM_DATA) ?: return ""
        return RecipeTags.normalize(data.copyTag().getStringOr(RECIPE_TAG_KEY, ""))
    }

    /** Write [tag] (normalized, empty clears it), keeping the recipe and anything else. */
    @JvmStatic
    fun setRecipeTag(stack: ItemStack, tag: String) {
        val normalized = RecipeTags.normalize(tag)
        val data = stack.get(DataComponents.CUSTOM_DATA)?.copyTag() ?: CompoundTag()
        if (normalized.isEmpty()) data.remove(RECIPE_TAG_KEY) else data.putString(RECIPE_TAG_KEY, normalized)
        if (data.isEmpty) stack.remove(DataComponents.CUSTOM_DATA) else stack.set(DataComponents.CUSTOM_DATA, CustomData.of(data))
    }
}
