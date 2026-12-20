package alsderda.advancednodes.screen

import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.registry.AnMenus
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.item.ItemStack

/**
 * Slot-less menu behind the Advanced Processing Set's tag editor. The server applies the
 * player's tag to the set in [hand] while it is still an Advanced Processing Set there.
 */
class TagEditorMenu(syncId: Int, val hand: InteractionHand) : AbstractContainerMenu(AnMenus.TAG_EDITOR, syncId) {

    /** Client only: what the editor opens with. */
    var initialTag: String = ""
        private set
    var suggestions: RecipeTagSuggestions = RecipeTagSuggestions.NONE
        private set

    /** Set the held set's tag (empty clears it). The whole stack is tagged: its copies
     *  share their data, and the recipe editor keeps the tag on a copy it splits off. */
    fun applyTag(player: Player, tag: String) {
        val stack = player.getItemInHand(hand)
        if (!AdvancedProcessingSet.isAdvanced(stack)) return
        AdvancedProcessingSet.setRecipeTag(stack, tag)
    }

    /** Clear the held set's recipe and tag, the reset sneak + right-click gives an
     *  ordinary set. */
    fun reset(player: Player) {
        val stack = player.getItemInHand(hand)
        if (!AdvancedProcessingSet.isAdvanced(stack)) return
        stack.remove(net.minecraft.core.component.DataComponents.CUSTOM_DATA)
    }

    override fun quickMoveStack(player: Player, index: Int): ItemStack = ItemStack.EMPTY

    override fun stillValid(player: Player): Boolean = AdvancedProcessingSet.isAdvanced(player.getItemInHand(hand))

    companion object {
        fun clientFactory(syncId: Int, inventory: Inventory, data: TagEditorOpenData): TagEditorMenu =
            TagEditorMenu(syncId, data.hand).also {
                it.initialTag = data.recipeTag
                it.suggestions = data.suggestions
            }
    }
}
