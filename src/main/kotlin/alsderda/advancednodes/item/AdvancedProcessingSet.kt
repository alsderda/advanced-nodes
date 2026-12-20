package alsderda.advancednodes.item

import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.screen.RecipeTagSuggestions
import alsderda.advancednodes.screen.TagEditorMenu
import alsderda.advancednodes.screen.TagEditorOpenData
import alsderda.advancednodes.tag.RecipeTags
import damien.nodeworks.platform.PlatformServices
import net.minecraft.ChatFormatting
import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.level.Level
import java.util.function.Consumer

/**
 * The Advanced Processing Set: a Nodeworks Processing Set item registered as
 * `advanced_nodes:advanced_processing_set`, which can carry one recipe tag, such as
 * `smelting`. It is a Processing Set in every other way: right-click opens Nodeworks'
 * recipe editor, it fits any Processing Storage, and its recipe id leaves the tag out, so
 * retagging keeps every binding. Only an Advanced Processing Storage indexes the tag for
 * Tags mode.
 *
 * Sneak + right-click opens the tag editor, which also offers the reset that sneak +
 * right-click does on an ordinary set. Advanced Nodes' Mixin on the Processing Set item
 * routes both through here.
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

    /** Sneak + use on an Advanced set opens the tag editor. Null leaves the use to Nodeworks. */
    @JvmStatic
    fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult? {
        val stack = player.getItemInHand(hand)
        if (!isAdvanced(stack) || !player.isShiftKeyDown) return null
        if (level.isClientSide) return InteractionResult.SUCCESS
        val serverPlayer = player as ServerPlayer
        PlatformServices.menu.openExtendedMenu(
            serverPlayer,
            Component.translatable("container.advanced_nodes.recipe_tag"),
            TagEditorOpenData(hand, getRecipeTag(stack), RecipeTagSuggestions.forPlayer(serverPlayer)),
            TagEditorOpenData.STREAM_CODEC,
            { syncId, _, _ -> TagEditorMenu(syncId, hand) },
        )
        return InteractionResult.CONSUME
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
