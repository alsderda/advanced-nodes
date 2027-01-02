package alsderda.advancednodes.client

import alsderda.advancednodes.card.CraftingCardMenu
import alsderda.advancednodes.card.CraftingCardSettings
import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.handler.RefillMode
import alsderda.advancednodes.network.SetCraftingCardPayload
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.text
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
import damien.nodeworks.compat.buttonNum
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.compat.renderItem
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.widget.RelDir
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.ItemStack

/**
 * Settings of a Crafting Card, see [RecipePicker]. The Advanced card can also handle a label, and has
 * buttons beside the window for the sides of the block to use, Parallel, Shared Timeout and Refill.
 */
class CraftingCardScreen(menu: CraftingCardMenu, inventory: Inventory, title: Component) :
    CardScreen<CraftingCardMenu>(menu, inventory, title, RecipePicker.WIDTH, RecipePicker.height(menu.data.advanced), menu.data.name), RecipePicker.Target {

    private val advanced = menu.data.advanced
    private var settings = menu.data.settings
    private var timeoutToggle: SideToggle? = null
    private var refillButton: SideToggle? = null
    private val cardIcon = ItemStack(AnItems.ADVANCED_CRAFTING_CARD)

    override val picks get() = RecipePicker.Picks(settings.tagMode, settings.recipes, settings.tag)
    override val maxRecipes get() = CraftingCardSettings.maxRecipes(advanced)
    override val maxByLabel get() = AnServerConfig.advancedCraftingCard.maxByLabel
    override val hasNetwork get() = menu.data.network
    override val mayBeElsewhere get() = menu.data.inHand

    private val picker = RecipePicker(this, this, modes = advanced).also { picker ->
        picker.offer(menu.data.recipes.map { RecipePicker.Recipe(it.set, it.claimedBy, it.tag) }, menu.data.tags)
    }
    override val panes get() = picker.panes

    private fun change(next: CraftingCardSettings) {
        if (next == settings) return
        settings = next
        refresh()
        PlatformServices.clientNetworking.sendToServer(SetCraftingCardPayload(menu.containerId, settings))
    }

    override fun pickRecipe(name: String, on: Boolean) = change(settings.copy(recipes = if (on) settings.recipes + name else settings.recipes - name))

    override fun pickTag(tag: String, on: Boolean) = change(settings.copy(tag = if (on) tag else ""))

    override fun setTagMode(on: Boolean) = change(settings.copy(tagMode = on))

    override fun build() {
        picker.build()
        if (!advanced) return
        face("crafting_card.insert", SideMark.IN, { settings.insertFace }) { change(settings.copy(insertFace = it)) }
        face("crafting_card.extract", SideMark.OUT, { settings.extractFace }) { change(settings.copy(extractFace = it)) }
        addBeside({ x, y -> SideToggle(x, y, SideIcon.PARALLEL::draw, text("parallel"), { if (settings.parallel) SideMark.ON else SideMark.OFF }) { change(settings.copy(parallel = !settings.parallel)) } }) {
            trLines(if (settings.parallel) "crafting_card.parallel.on.tip" else "crafting_card.parallel.off.tip")
        }
        timeoutToggle = addBeside({ x, y -> SideToggle(x, y, SideIcon.SHARED_TIMEOUT::draw, text("shared_timeout"), { if (settings.sharedTimeout) SideMark.ON else SideMark.OFF }) { change(settings.copy(sharedTimeout = !settings.sharedTimeout)) } }) {
            trLines(sharedTimeoutTip(settings.parallel, settings.sharedTimeout))
        }
        refillButton = addBeside({ x, y -> refillToggle(x, y, { settings.refill }) { change(settings.copy(refill = settings.refill.next())) } }) { refillTip(settings.refill) }
        refresh()
    }

    private fun refresh() {
        timeoutToggle?.active = settings.parallel
    }

    private fun face(key: String, mark: SideMark, chosen: () -> RelDir?, pick: (RelDir?) -> Unit) {
        addBeside({ x, y -> SidePicker.face(x, y, text(key), mark, chosen, { graphics, ix, iy -> graphics.renderItem(cardIcon, ix, iy) }, pick) }) {
            trLines("$key.tip", chosen()?.displayName ?: text("crafting_card.touched_side"))
        }
    }

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val problem = menu.data.problem
        picker.draw(graphics, mouseX, mouseY, problem?.title?.string)
        if (problem != null && picker.overStatus(mouseX, mouseY)) tooltip(problem.lines())
    }

    override fun panelClicked(event: MouseButtonEvent): Boolean {
        if (event.buttonNum == 1 && refillButton?.isMouseOver(event.mouseX, event.mouseY) == true) {
            click()
            change(settings.copy(refill = settings.refill.next(back = true)))
            return true
        }
        return picker.clicked(event.mouseX.toInt(), event.mouseY.toInt())
    }
}

/** The tooltip of a Shared Timeout button. One recipe at a time has nothing to share it with. */
internal fun sharedTimeoutTip(parallel: Boolean, on: Boolean): String = when {
    !parallel -> "shared_timeout.not_parallel.tip"
    on -> "shared_timeout.on.tip"
    else -> "shared_timeout.off.tip"
}

/** The Refill button, for a handler and for a card. */
internal fun refillToggle(x: Int, y: Int, mode: () -> RefillMode, onPress: () -> Unit) = SideToggle(x, y, SideIcon.REFILL::draw, text("refill"), {
    when (mode()) {
        RefillMode.EMPTY -> SideMark.OFF
        RefillMode.HALF -> SideMark.HALF
        RefillMode.CONTINUOUS -> SideMark.ON
    }
}, onPress)

internal fun refillTip(mode: RefillMode) = listOf(
    tr("refill.current", text("refill.${mode.key}")),
    tr("refill.${mode.key}.tip"),
    tr("parallel.click", text("refill.${mode.next().key}")),
)
