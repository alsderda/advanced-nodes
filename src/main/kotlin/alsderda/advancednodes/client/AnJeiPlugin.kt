package alsderda.advancednodes.client

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.registry.AnItems
import damien.nodeworks.platform.FluidStacks
import damien.nodeworks.resource.FluidResourceType
import damien.nodeworks.screen.InventoryTerminalScreen
import damien.nodeworks.screen.MultiProcessingHandlerScreen
import damien.nodeworks.screen.NodeSideScreen
import damien.nodeworks.screen.ProcessingHandlerScreen
import mezz.jei.api.IModPlugin
import mezz.jei.api.JeiPlugin
import mezz.jei.api.gui.builder.IClickableIngredientFactory
import mezz.jei.api.gui.handlers.IGhostIngredientHandler
import mezz.jei.api.gui.handlers.IGuiContainerHandler
import mezz.jei.api.ingredients.ITypedIngredient
import mezz.jei.api.ingredients.subtypes.ISubtypeInterpreter
import mezz.jei.api.registration.IGuiHandlerRegistration
import mezz.jei.api.registration.ISubtypeRegistration
import mezz.jei.api.runtime.IClickableIngredient
import net.minecraft.client.renderer.Rect2i
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.fluids.FluidStack
import java.util.Optional

/** Found and loaded by JEI, so only when it is installed. */
@JeiPlugin
class AnJeiPlugin : IModPlugin {
    override fun getPluginUid(): Identifier = Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, "jei")

    /** One item whatever its settings, as Nodeworks' own cards. Without this JEI doesn't know a card
     *  that is set up, and leaves the mod's name off its tooltip. */
    override fun registerItemSubtypes(registration: ISubtypeRegistration) {
        val same = ISubtypeInterpreter<ItemStack> { _, _ -> null }
        for (item in listOf(AnItems.CRAFTING_CARD, AnItems.ADVANCED_CRAFTING_CARD, AnItems.ADVANCED_TRANSFER_CARD, AnItems.ADVANCED_PROCESSING_SET, AnItems.ADVANCED_NETWORK_TOOL, AnItems.ADVANCED_BUILDING_TOOL)) {
            registration.registerSubtypeInterpreter(item, same)
        }
    }

    override fun registerGuiHandlers(registration: IGuiHandlerRegistration) {
        val ingredients = registration.jeiHelpers.ingredientManager
        // JEI only knows the window, not the buttons beside it.
        registration.addGuiContainerHandler(InventoryTerminalScreen::class.java, object : IGuiContainerHandler<InventoryTerminalScreen> {
            override fun getClickableIngredientUnderMouse(
                factory: IClickableIngredientFactory, screen: InventoryTerminalScreen, mouseX: Double, mouseY: Double,
            ): Optional<out IClickableIngredient<*>> {
                val hit = (screen as AdvancedTerminalScreenHost).advancedNodesHoveredGhost(mouseX.toInt(), mouseY.toInt())
                    ?: return Optional.empty()
                val resource = hit.resource ?: return factory.createBuilder(hit.stack).buildWithArea(hit.x, hit.y, 18, 18)
                if (resource.type !== FluidResourceType) return Optional.empty()
                val fluid = FluidStacks.of(resource.id, 1000) ?: return Optional.empty()
                return ingredients.createTypedIngredient(fluid, false).flatMap { factory.createBuilder(it).buildWithArea(hit.x, hit.y, 18, 18) }
            }

            override fun getGuiExtraAreas(screen: InventoryTerminalScreen): List<Rect2i> =
                (screen as StockTerminalHost).advancedNodesStockPanel()?.sideAreas().orEmpty() + listOfNotNull(AdvancedTerminalClient.reportArea())
        })
        registration.addGuiContainerHandler(AdvancedTransferCardScreen::class.java, object : IGuiContainerHandler<AdvancedTransferCardScreen> {
            override fun getGuiExtraAreas(screen: AdvancedTransferCardScreen): List<Rect2i> = listOf(screen.sideArea())
        })
        registration.addGuiContainerHandler(NodeSideScreen::class.java, object : IGuiContainerHandler<NodeSideScreen> {
            override fun getGuiExtraAreas(screen: NodeSideScreen): List<Rect2i> =
                listOfNotNull(CardPanelClient.area(screen.menu, screen.guiLeft, screen.guiTop))
        })
        registration.addGuiContainerHandler(ProcessingHandlerScreen::class.java, object : IGuiContainerHandler<ProcessingHandlerScreen> {
            override fun getGuiExtraAreas(screen: ProcessingHandlerScreen): List<Rect2i> = listOf(BatchesToggle.area(screen.guiLeft, screen.guiTop))
        })
        registration.addGuiContainerHandler(MultiProcessingHandlerScreen::class.java, object : IGuiContainerHandler<MultiProcessingHandlerScreen> {
            override fun getGuiExtraAreas(screen: MultiProcessingHandlerScreen): List<Rect2i> = listOf(BatchesToggle.area(screen.guiLeft, screen.guiTop))
        })
        registration.addGuiContainerHandler(AdvancedHandlerScreen::class.java, object : IGuiContainerHandler<AdvancedHandlerScreen> {
            override fun getGuiExtraAreas(screen: AdvancedHandlerScreen): List<Rect2i> = screen.besideArea()
        })
        registration.addGuiContainerHandler(CraftingCardScreen::class.java, object : IGuiContainerHandler<CraftingCardScreen> {
            override fun getGuiExtraAreas(screen: CraftingCardScreen): List<Rect2i> = screen.besideArea()
        })
        registration.addGuiContainerHandler(MicroStarScreen::class.java, object : IGuiContainerHandler<MicroStarScreen> {
            override fun getGuiExtraAreas(screen: MicroStarScreen): List<Rect2i> = listOf(screen.sideArea())
        })
        registration.addGhostIngredientHandler(InventoryTerminalScreen::class.java, ProcessingTabDrop)
        registration.addGhostIngredientHandler(AdvancedTransferCardScreen::class.java, TransferCardDrop)
        registration.addGhostIngredientHandler(MicroStarScreen::class.java, MicroStarDrop)
        registration.addGhostIngredientHandler(AdvancedMeterScreen::class.java, MeterDrop)
        registration.addGhostIngredientHandler(ToolScreen::class.java, ToolDrop)
    }
}

/** Items and fluids dragged from JEI into the Advanced Terminal's Processing tab. */
private object ProcessingTabDrop : IGhostIngredientHandler<InventoryTerminalScreen> {
    override fun <I : Any> getTargetsTyped(gui: InventoryTerminalScreen, ingredient: ITypedIngredient<I>, doStart: Boolean): List<IGhostIngredientHandler.Target<I>> {
        if (JeiProcessingFill.ghostOf(ingredient.ingredient) == null) return emptyList()
        return (gui as AdvancedTerminalScreenHost).advancedNodesDropSlots().also { if (doStart) AdvancedTerminalClient.jeiDrag = it.isNotEmpty() }.map { slot ->
            object : IGhostIngredientHandler.Target<I> {
                override fun getArea() = Rect2i(slot.x + 1, slot.y + 1, 16, 16)
                override fun accept(ingredient: I) {
                    JeiProcessingFill.ghostOf(ingredient)?.takeIf { !it.isEmpty }?.let {
                        gui.advancedNodesFocusGrid()
                        slot.drop(it.copy(count = if (it.resource == null) 1 else it.count))
                    }
                }
            }
        }
    }

    override fun onComplete() {
        AdvancedTerminalClient.jeiDrag = false
    }
}

/** Items and fluids dragged from JEI into the Advanced Transfer Card's list, as on the Export Chest. */
private object TransferCardDrop : IGhostIngredientHandler<AdvancedTransferCardScreen> {
    override fun <I : Any> getTargetsTyped(gui: AdvancedTransferCardScreen, ingredient: ITypedIngredient<I>, doStart: Boolean): List<IGhostIngredientHandler.Target<I>> {
        val area = gui.dropArea()
        if (area == null || (ingredient.ingredient !is ItemStack && ingredient.ingredient !is FluidStack)) return emptyList()
        return listOf(object : IGhostIngredientHandler.Target<I> {
            override fun getArea() = area
            override fun accept(ingredient: I) {
                if (ingredient is ItemStack && !ingredient.isEmpty) gui.drop(ingredient)
                if (ingredient is FluidStack && !ingredient.isEmpty) gui.dropFluid(FluidStacks.idOf(ingredient), ingredient.amount)
            }
        })
    }

    override fun onComplete() = Unit
}

/** Items and fluids dragged from JEI onto the list of a Micro Star Storage. */
private object MicroStarDrop : IGhostIngredientHandler<MicroStarScreen> {
    override fun <I : Any> getTargetsTyped(gui: MicroStarScreen, ingredient: ITypedIngredient<I>, doStart: Boolean): List<IGhostIngredientHandler.Target<I>> {
        val area = gui.dropArea()
        if (area == null || gui.entryOf(ingredient.ingredient) == null) return emptyList()
        return listOf(object : IGhostIngredientHandler.Target<I> {
            override fun getArea() = area
            override fun accept(ingredient: I) {
                gui.entryOf(ingredient)?.let(gui::drop)
            }
        })
    }

    override fun onComplete() = Unit
}

/** The item or fluid to watch, dragged from JEI into the Advanced Storage Meter's slot. */
private object MeterDrop : IGhostIngredientHandler<AdvancedMeterScreen> {
    override fun <I : Any> getTargetsTyped(gui: AdvancedMeterScreen, ingredient: ITypedIngredient<I>, doStart: Boolean): List<IGhostIngredientHandler.Target<I>> {
        if (ingredient.ingredient !is ItemStack && ingredient.ingredient !is FluidStack) return emptyList()
        return listOf(object : IGhostIngredientHandler.Target<I> {
            override fun getArea() = gui.targetArea()
            override fun accept(ingredient: I) {
                if (ingredient is ItemStack && !ingredient.isEmpty) gui.watch(ingredient)
                if (ingredient is FluidStack && !ingredient.isEmpty) gui.watch(FluidStacks.idOf(ingredient))
            }
        })
    }

    override fun onComplete() = Unit
}

/** Blocks dragged from JEI into the slots of a building tool. */
private object ToolDrop : IGhostIngredientHandler<ToolScreen> {
    override fun <I : Any> getTargetsTyped(gui: ToolScreen, ingredient: ITypedIngredient<I>, doStart: Boolean): List<IGhostIngredientHandler.Target<I>> {
        if ((ingredient.ingredient as? ItemStack)?.let(gui::takes) != true) return emptyList()
        return gui.dropAreas().mapIndexed { cell, area ->
            object : IGhostIngredientHandler.Target<I> {
                override fun getArea() = area
                override fun accept(ingredient: I) = gui.fill(cell, ingredient as ItemStack)
            }
        }
    }

    override fun onComplete() = Unit
}
