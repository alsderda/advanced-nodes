package alsderda.advancednodes.client

import alsderda.advancednodes.card.AddonCardMenu
import alsderda.advancednodes.network.NameCardPayload
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.widget.CardRenameRow
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory

/** Settings of an add-on card, with the card's name for a title as on Nodeworks' own cards. */
abstract class CardScreen<M : AddonCardMenu>(menu: M, inventory: Inventory, title: Component, width: Int, height: Int, private var name: String) :
    AnScreen<M>(menu, inventory, title, width, height) {

    private lateinit var nameRow: CardRenameRow
    private var nameBox: EditBox? = null

    override fun init() {
        // A new layout starts from the name, so nothing typed gets lost.
        nameBox?.let { rename(it.value) }
        super.init()
        nameRow = CardRenameRow(font, leftPos, topPos, imageWidth, name, ::rename) { setFocused(null) }
        nameRow.addToScreen {
            nameBox = it as EditBox
            addRenderableWidget(it)
        }
    }

    private fun rename(to: String) {
        if (to == name) return
        name = to
        PlatformServices.clientNetworking.sendToServer(NameCardPayload(menu.containerId, to))
    }

    override fun drawTitle(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) = nameRow.render(graphics, mouseX, mouseY)

    override fun setFocused(focused: GuiEventListener?) {
        nameBox?.let { if (this.focused === it && focused !== it) rename(it.value) }
        super.setFocused(focused)
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean =
        (!pickerOpen() && nameRow.mouseClicked(event)) || super.mouseClicked(event, doubleClick)

    override fun keyPressed(event: KeyEvent): Boolean {
        if (!nameRow.keyPressed(event)) return super.keyPressed(event)
        // Enter leaves the field without telling the screen.
        if (focused === nameBox && nameBox?.isFocused == false) setFocused(null)
        return true
    }
}
