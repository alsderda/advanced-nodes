package alsderda.advancednodes.client

import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.handler.ParallelMode
import alsderda.advancednodes.handler.RefillMode
import alsderda.advancednodes.interfaces.InterfaceHandler
import alsderda.advancednodes.network.SetDistributedPayload
import alsderda.advancednodes.network.SetParallelModePayload
import alsderda.advancednodes.network.SetRefillModePayload
import alsderda.advancednodes.network.SetSharedTimeoutPayload
import alsderda.advancednodes.network.SetTagModePayload
import alsderda.advancednodes.network.ToggleTagPayload
import alsderda.advancednodes.policy.worksInBatches
import alsderda.advancednodes.screen.AdvancedHandlerMenu
import alsderda.advancednodes.text
import alsderda.advancednodes.tr
import alsderda.advancednodes.trLines
import damien.nodeworks.compat.buttonNum
import damien.nodeworks.compat.mouseX
import damien.nodeworks.compat.mouseY
import damien.nodeworks.network.MultiProcessingHandlerSetChannelPayload
import damien.nodeworks.network.MultiProcessingHandlerTogglePayload
import damien.nodeworks.network.NetworkSettingsRegistry
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.screen.Icons
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.item.DyeColor

/**
 * Settings of the Advanced Multi-Processing Handler, see [RecipePicker], with its channels and how it
 * shares out the work on buttons beside the window.
 *
 * An Interface Handler has no output channel. Its screen shows how full it is too.
 *
 * What is ticked and set is read from the client's block entity each frame, the sets and tags
 * come with the menu.
 */
class AdvancedHandlerScreen(menu: AdvancedHandlerMenu, inventory: Inventory, title: Component) :
    AnScreen<AdvancedHandlerMenu>(menu, inventory, title, RecipePicker.WIDTH, RecipePicker.height(modes = true)), RecipePicker.Target {

    private val handler: AdvancedHandler? get() = AdvancedHandler.of(Minecraft.getInstance().level?.getBlockEntity(menu.devicePos))
    private val isInterface get() = handler?.isInterface == true
    private val parallel get() = handler?.parallelMode ?: ParallelMode.OFF
    private val refill get() = handler?.refill ?: RefillMode.EMPTY

    override val titleColor: Int get() = handler?.networkId?.let(NetworkSettingsRegistry::getColor) ?: NO_NETWORK

    override val picks: RecipePicker.Picks
        get() {
            val handler = handler ?: return RecipePicker.Picks(menu.tagMode, menu.bound, menu.boundTag)
            return RecipePicker.Picks(handler.tagMode, handler.savedSetNames(), handler.boundTag)
        }
    override val maxRecipes get() = menu.maxSets
    override val maxByLabel get() = AnServerConfig.advancedHandler.maxByLabel

    private val picker = RecipePicker(this, this, modes = true)
    override val panes get() = picker.panes
    /** The menu's sync [picker] has the lists of. */
    private var version = -1

    private lateinit var parallelButton: SideToggle
    private lateinit var refillButton: SideToggle
    private lateinit var distributedToggle: SideToggle
    private var timeoutToggle: SideToggle? = null

    private fun send(payload: CustomPacketPayload) = PlatformServices.clientNetworking.sendToServer(payload)

    override fun pickRecipe(name: String, on: Boolean) = send(MultiProcessingHandlerTogglePayload(menu.devicePos, name, on))

    override fun pickTag(tag: String, on: Boolean) = send(ToggleTagPayload(menu.devicePos, tag, on))

    override fun setTagMode(on: Boolean) = send(SetTagModePayload(menu.devicePos, on))

    private fun refresh() {
        if (version != menu.version) {
            version = menu.version
            // A bound set that is no longer on the network comes as an empty one.
            picker.offer(menu.sets.filter { it.set.inputs.isNotEmpty() || it.set.outputs.isNotEmpty() }.map { RecipePicker.Recipe(it.set, it.claimedBy, it.recipeTag) }, menu.tags)
        }
        distributedToggle.active = handler?.entity?.worksInBatches == true
        timeoutToggle?.active = parallel != ParallelMode.OFF
    }

    // ---- Layout ----

    override fun build() {
        picker.build()
        channel("handler.in", SideMark.IN, output = false) { handler?.entity?.inputChannel ?: DyeColor.BLUE }
        if (!isInterface) channel("handler.out", SideMark.OUT, output = true) { handler?.entity?.outputChannel ?: DyeColor.RED }
        parallelButton = addBeside({ x, y ->
            SideToggle(x, y, SideIcon.PARALLEL::draw, text("parallel"), {
                when (parallel) {
                    ParallelMode.OFF -> SideMark.OFF
                    ParallelMode.PER_INPUT_CARD -> SideMark.PER_CARD
                    ParallelMode.ON -> SideMark.ON
                }
            }) { cycleParallel(back = false) }
        }) {
            val mode = parallel
            listOf(
                tr("parallel.current", text("parallel.${mode.key}")),
                tr(if (isInterface && mode == ParallelMode.PER_INPUT_CARD) "interface.per_input_card.tip" else "parallel.${mode.key}.tip"),
                tr("parallel.click", text("parallel.${mode.next(canBeOff = !isInterface).key}")),
            )
        }
        distributedToggle = addBeside({ x, y ->
            SideToggle(x, y, SideIcon.DISTRIBUTED::draw, text("handler.distributed"), { if (handler?.distributed != false) SideMark.ON else SideMark.OFF }) {
                send(SetDistributedPayload(menu.devicePos, handler?.distributed == false))
            }
        }) { trLines(when {
            !distributedToggle.active -> "handler.distributed.no_batches.tip"
            handler?.distributed != false -> "handler.distributed.on.tip"
            else -> "handler.distributed.off.tip"
        }) }
        if (!isInterface) timeoutToggle = addBeside({ x, y ->
            SideToggle(x, y, SideIcon.SHARED_TIMEOUT::draw, text("shared_timeout"), { if (handler?.sharedTimeout == true) SideMark.ON else SideMark.OFF }) {
                send(SetSharedTimeoutPayload(menu.devicePos, handler?.sharedTimeout == false))
            }
        }) { trLines(sharedTimeoutTip(parallel != ParallelMode.OFF, handler?.sharedTimeout == true)) }
        refillButton = addBeside({ x, y -> refillToggle(x, y, { refill }) { cycleRefill(back = false) } }) { refillTip(refill) }
        // Brings its own tooltip, for Nodeworks' screens.
        addBeside({ x, y -> BatchesToggle(leftPos, topPos, menu.containerId, menu.devicePos).also { it.setPosition(x, y) } })
        addBeside({ x, y ->
            SideButton(x, y, text("handler.guide"), { graphics, ix, iy -> Icons.QUESTION_9.drawTopLeft(graphics, ix + 4, iy + 4, 9, 9) }) {
                PlatformServices.guidebook.open(if (isInterface) INTERFACE_GUIDE_PAGE else GUIDE_PAGE)
            }
        }) { trLines("handler.guide") }
        refresh()
    }

    private fun channel(key: String, mark: SideMark, output: Boolean, color: () -> DyeColor) {
        addBeside({ x, y ->
            SidePicker.channel(x, y, text(key), mark, color) { send(MultiProcessingHandlerSetChannelPayload(menu.devicePos, output, it.id)) }
        }) { trLines("$key.tip", Component.translatable("color.minecraft.${color().serializedName}")) }
    }

    private fun cycleParallel(back: Boolean) = send(SetParallelModePayload(menu.devicePos, parallel.next(back, canBeOff = !isInterface).id))

    private fun cycleRefill(back: Boolean) = send(SetRefillModePayload(menu.devicePos, refill.next(back).id))

    // ---- Drawing ----

    override fun drawPanel(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        refresh()
        if (!isInterface) return picker.draw(graphics, mouseX, mouseY)
        val slots = menu.usedSlots.get()
        val tanks = menu.usedTanks.get()
        val inside = tr("interface.contents", slots + tanks)
        val width = font.width(inside) + 2
        picker.draw(graphics, mouseX, mouseY, roomAtEnd = width + 4)
        // Fluids are lost with the block.
        picker.drawAtEnd(graphics, inside, if (tanks > 0) RecipePicker.FULL else LABEL_GRAY)
        if (picker.overStatus(mouseX, mouseY, width)) tooltip(trLines("interface.contents.tip", slots, InterfaceHandler.ITEM_SLOTS, tanks, InterfaceHandler.TANKS))
    }

    // ---- Input ----

    override fun panelClicked(event: MouseButtonEvent): Boolean {
        if (event.buttonNum == 1 && parallelButton.isMouseOver(event.mouseX, event.mouseY)) {
            click()
            cycleParallel(back = true)
            return true
        }
        if (event.buttonNum == 1 && refillButton.isMouseOver(event.mouseX, event.mouseY)) {
            click()
            cycleRefill(back = true)
            return true
        }
        return picker.clicked(event.mouseX.toInt(), event.mouseY.toInt())
    }

    private companion object {
        const val NO_NETWORK = 0x888888
        const val GUIDE_PAGE = "nodeworks:advanced_nodes/advanced_multi_processing_handler.md"
        const val INTERFACE_GUIDE_PAGE = "nodeworks:advanced_nodes/advanced_interface_handler.md"
    }
}
