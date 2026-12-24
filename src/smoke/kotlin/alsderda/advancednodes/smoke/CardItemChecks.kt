package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.CraftingCard
import alsderda.advancednodes.card.CraftingCardMenu
import alsderda.advancednodes.card.CraftingCardSettings
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.registry.AnMenus
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.TransferCard
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.CardProgrammerMenu
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.RecipeType
import net.neoforged.neoforge.common.util.FakePlayerFactory

/** The add-on's cards as items: they are cleared, named and copied like Nodeworks' own. */
internal object CardItemChecks {
    private val crafting = CraftingCardSettings(listOf("some_recipe"))
    private val transfer = TransferSettings(interval = 7)

    fun run(level: ServerLevel) {
        val player = FakePlayerFactory.getMinecraft(level)
        player.inventory.clearContent()
        inGrid(level)
        sneaking(level, player)
        naming(player)
        programmer(player)
        player.setShiftKeyDown(false)
        player.containerMenu = player.inventoryMenu
        player.inventory.clearContent()
    }

    private fun card(item: Item, count: Int = 1) = ItemStack(item, count).also {
        if (item is CraftingCard) CraftingCardSettings.set(it, crafting) else TransferSettings.set(it, transfer)
    }

    private val cards get() = listOf(AnItems.CRAFTING_CARD, AnItems.ADVANCED_CRAFTING_CARD, AnItems.ADVANCED_TRANSFER_CARD)

    private fun inGrid(level: ServerLevel) {
        fun crafted(vararg stacks: ItemStack): ItemStack {
            val input = CraftingInput.of(stacks.size, 1, stacks.toList())
            return level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, level).map { it.value().assemble(input) }.orElse(ItemStack.EMPTY)
        }
        for (item in cards) {
            check("a grid clears a set up $item", ItemStack.matches(crafted(card(item)), ItemStack(item))) { crafted(card(item)) }
            check("it does nothing to a blank $item", crafted(ItemStack(item)).isEmpty)
            check("nor to two at once", crafted(card(item), card(item)).isEmpty)
        }
        val channel = ItemStack(AnItems.ADVANCED_TRANSFER_CARD).also { TransferCard.setChannelFilter(it, ChannelFilter.Color(DyeColor.RED)) }
        check("a grid clears a card with only a channel", ItemStack.matches(crafted(channel), ItemStack(AnItems.ADVANCED_TRANSFER_CARD)))
        val own = ItemStack(ModItems.IO_CARD).also { CardChannel.set(it, DyeColor.RED) }
        check("Nodeworks' cards are cleared as before", ItemStack.matches(crafted(own), ItemStack(ModItems.IO_CARD)) && crafted(ItemStack(ModItems.IO_CARD)).isEmpty)
    }

    private fun sneaking(level: ServerLevel, player: ServerPlayer) {
        fun use(item: Item, sneak: Boolean): ItemStack {
            val stack = card(item, 3)
            player.setShiftKeyDown(sneak)
            player.setItemInHand(InteractionHand.MAIN_HAND, stack)
            stack.use(level, player, InteractionHand.MAIN_HAND)
            return stack
        }
        for (item in cards) {
            check("sneaking clears a set up $item", ItemStack.matches(use(item, sneak = true), ItemStack(item, 3)))
            check("using $item without sneaking keeps its settings", ItemStack.matches(use(item, sneak = false), card(item, 3)))
        }
    }

    private fun naming(player: ServerPlayer) {
        val stack = card(AnItems.CRAFTING_CARD)
        player.setItemInHand(InteractionHand.MAIN_HAND, stack)
        val data = (AnItems.CRAFTING_CARD as CraftingCard).openData(player, stack)
        val menu = CraftingCardMenu(AnMenus.CRAFTING_CARD, 97, player.inventory, InteractionHand.MAIN_HAND, data)
        menu.rename(player, "  furnace ")
        check("a card is named in its screen", stack.hoverName.string == "furnace") { stack.hoverName.string }
        menu.rename(player, " ")
        check("a blank name takes it off", !stack.has(DataComponents.CUSTOM_NAME) && CraftingCardSettings.of(stack) == crafting)
    }

    private fun programmer(player: ServerPlayer) {
        val firstSlot = 2
        fun program(template: ItemStack, target: ItemStack): ItemStack {
            player.inventory.clearContent()
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack(ModItems.CARD_PROGRAMMER))
            val menu = CardProgrammerMenu(98, player.inventory, InteractionHand.MAIN_HAND)
            menu.slots[0].set(template)
            player.inventory.setItem(9, target)
            menu.clicked(firstSlot, 0, ContainerInput.QUICK_MOVE, player)
            return player.inventory.getItem(9)
        }
        for (item in cards) {
            val template = card(item).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("copy me")) }
            val done = program(template, ItemStack(item, 5))
            check("the Card Programmer copies $item", ItemStack.matches(done, template.copyWithCount(5))) { "$done ${done.components}" }
        }
        val other = program(card(AnItems.ADVANCED_CRAFTING_CARD), ItemStack(AnItems.CRAFTING_CARD))
        check("it doesn't copy one kind of Crafting Card to the other", CraftingCardSettings.of(other) == CraftingCardSettings())
        val white = ItemStack(AnItems.ADVANCED_TRANSFER_CARD).also { TransferCard.setChannelFilter(it, ChannelFilter.Color(DyeColor.WHITE)) }
        check("it copies the white channel", TransferCard.getChannelFilter(program(white, ItemStack(AnItems.ADVANCED_TRANSFER_CARD))) == ChannelFilter.Color(DyeColor.WHITE))
        val red = ItemStack(AnItems.ADVANCED_TRANSFER_CARD).also { TransferCard.setChannelFilter(it, ChannelFilter.Color(DyeColor.RED)) }
        check("it copies having no channel", TransferCard.getChannelFilter(program(card(AnItems.ADVANCED_TRANSFER_CARD), red)) == ChannelFilter.All)

        player.inventory.clearContent()
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack(ModItems.CARD_PROGRAMMER))
        val menu = CardProgrammerMenu(99, player.inventory, InteractionHand.MAIN_HAND)
        player.inventory.setItem(9, card(AnItems.CRAFTING_CARD, 8))
        menu.clicked(firstSlot, 0, ContainerInput.QUICK_MOVE, player)
        check("shift-clicking a stack makes one card the template", menu.slots[0].item.count == 1 && player.inventory.getItem(9).count == 7) {
            "${menu.slots[0].item}, ${player.inventory.getItem(9)}"
        }
    }
}
