package alsderda.advancednodes.client

import alsderda.advancednodes.network.SetCpuOrderPayload
import alsderda.advancednodes.policy.smallestCpuFirst
import alsderda.advancednodes.text
import alsderda.advancednodes.tr
import damien.nodeworks.block.entity.NetworkControllerBlockEntity
import damien.nodeworks.compat.drawString
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.NetworkControllerMenu
import damien.nodeworks.screen.NineSlice
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Tooltip

/** The row of the Network Controller's screen that sets which Crafting CPU a craft goes to first. */
class CpuOrderRow(private val menu: NetworkControllerMenu) {
    val button = ChoiceButton(0, 0, BUTTON_WIDTH, 16, "") { set(!smallestFirst) }

    private val smallestFirst: Boolean
        get() = (Minecraft.getInstance().level?.getBlockEntity(menu.controllerPos) as? NetworkControllerBlockEntity)?.smallestCpuFirst == true

    private var shown: Boolean? = null

    private fun set(smallestFirst: Boolean) =
        PlatformServices.clientNetworking.sendToServer(SetCpuOrderPayload(menu.containerId, smallestFirst))

    /** Draws the row as the screen draws its own, [index] rows down, and moves the button there. */
    fun draw(graphics: GuiGraphicsExtractor, font: Font, index: Int, left: Int, right: Int, top: Int, bottom: Int, scrolled: Int) {
        val y = top + index * ROW_HEIGHT - scrolled
        button.visible = y + ROW_HEIGHT > top && y < bottom
        if (!button.visible) return
        (if (index % 2 == 0) NineSlice.ROW_HIGHLIGHT else NineSlice.ROW).draw(graphics, left, y, right - left, ROW_HEIGHT)
        NineSlice.SEPARATOR.draw(graphics, left, y + ROW_HEIGHT - 2, right - left, 3)
        graphics.drawString(font, tr("controller.cpu_order"), left + 6, y + 7, AnScreen.LABEL_GRAY)
        button.setPosition(left + BUTTON_X, y + 3)
        val now = smallestFirst
        if (now == shown) return
        shown = now
        button.text = if (now) tr("controller.cpu_order.smallest") else tr("controller.cpu_order.largest")
        button.message = text("controller.cpu_order").append(": ").append(button.text)
        button.setTooltip(Tooltip.create(if (now) text("controller.cpu_order.smallest.tip") else text("controller.cpu_order.largest.tip")))
    }

    private companion object {
        const val ROW_HEIGHT = 24
        /** Below the toggles of the other rows. */
        const val BUTTON_X = 96
        const val BUTTON_WIDTH = 90
    }
}
