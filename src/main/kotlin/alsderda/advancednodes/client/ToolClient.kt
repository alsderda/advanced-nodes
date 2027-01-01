package alsderda.advancednodes.client

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.config.AnClientConfig
import alsderda.advancednodes.network.OpenToolPayload
import alsderda.advancednodes.network.PickBlockPayload
import alsderda.advancednodes.network.SelectBlockPayload
import alsderda.advancednodes.network.ToolStatusPayload
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.text
import alsderda.advancednodes.tool.BuildTool
import alsderda.advancednodes.tool.ToolBuilding
import alsderda.advancednodes.tool.ToolSettings
import damien.nodeworks.compat.blit
import damien.nodeworks.compat.drawCenteredString
import damien.nodeworks.compat.renderItem
import damien.nodeworks.platform.PlatformServices
import net.minecraft.ChatFormatting
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.InputEvent
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent
import net.neoforged.neoforge.client.event.RegisterItemDecorationsEvent
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
import net.neoforged.neoforge.client.gui.VanillaGuiLayers
import net.neoforged.neoforge.client.settings.KeyConflictContext
import net.neoforged.neoforge.common.NeoForge
import com.mojang.blaze3d.platform.InputConstants
import java.text.NumberFormat

/** The building tools in the hand: Shift + scroll, Shift + pick block, the key for their settings, and the blocks above the hotbar. */
object ToolClient {
    private val category = KeyMapping.Category(id("advanced_nodes"))
    private val settingsKey = KeyMapping(BuildTool.SETTINGS_KEY, KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_G), category)

    /** What the server last said about the selected block. */
    var status: ToolStatusPayload? = null

    /** The block just scrolled to, until the server had time to say the same. */
    private var chosen: ItemStackTemplate? = null
    private var chosenFor = 0
    /** The hotbar slot of the tool it was chosen on. */
    private var chosenIn = -1

    private var showFor = 0
    private var wasHolding = false

    private const val ECHO_TICKS = 20
    private const val SHOW_TICKS = 50
    private const val FADE_TICKS = 10

    private fun id(path: String) = Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, path)

    fun register(modBus: IEventBus) {
        modBus.addListener<RegisterKeyMappingsEvent> {
            it.registerCategory(category)
            it.register(settingsKey)
        }
        modBus.addListener<RegisterGuiLayersEvent> { event ->
            event.registerAbove(VanillaGuiLayers.HOTBAR, id("tool_blocks")) { graphics, delta -> draw(graphics, delta.getGameTimeDeltaPartialTick(false)) }
        }
        modBus.addListener<RegisterItemDecorationsEvent> { event ->
            for (tool in tools()) event.register(tool) { graphics, _, stack, x, y -> decorate(graphics, stack, x, y) }
        }
        NeoForge.EVENT_BUS.addListener<InputEvent.MouseScrollingEvent> { if (scrolled(it)) it.isCanceled = true }
        NeoForge.EVENT_BUS.addListener<InputEvent.InteractionKeyMappingTriggered> {
            if (it.isPickBlock && picked()) it.isCanceled = true
            InstantPlacing.used(it, ::selected)
        }
        NeoForge.EVENT_BUS.addListener<ClientTickEvent.Post> {
            tick()
            InstantPlacing.tick()
        }
    }

    fun tools() = listOf(AnItems.ADVANCED_NETWORK_TOOL, AnItems.ADVANCED_BUILDING_TOOL)

    private fun held(): Pair<BuildTool, ItemStack>? {
        val stack = Minecraft.getInstance().player?.takeIf { !it.isSpectator }?.mainHandItem ?: return null
        return (stack.item as? BuildTool)?.let { it to stack }
    }

    private fun selected(tool: BuildTool, settings: ToolSettings): ItemStackTemplate? =
        tool.selected(chosen?.takeIf { Minecraft.getInstance().player?.inventory?.selectedSlot == chosenIn }?.let { settings.copy(selected = it) } ?: settings)

    private fun tick() {
        val held = held()
        while (settingsKey.consumeClick()) if (held != null) PlatformServices.clientNetworking.sendToServer(OpenToolPayload)
        if (chosenFor > 0 && --chosenFor == 0) chosen = null
        if (showFor > 0) showFor--
        if (held != null && !wasHolding) showFor = SHOW_TICKS
        if (held != null && Minecraft.getInstance().player!!.isShiftKeyDown) showFor = maxOf(showFor, FADE_TICKS + 1)
        if (held == null || Minecraft.getInstance().player!!.inventory.selectedSlot != chosenIn) chosen = null
        wasHolding = held != null
    }

    private fun scrolled(event: InputEvent.MouseScrollingEvent): Boolean {
        val minecraft = Minecraft.getInstance()
        if (minecraft.screen != null || minecraft.player?.isShiftKeyDown != true) return false
        val (tool, stack) = held() ?: return false
        val settings = ToolSettings.of(stack)
        if (settings.configuring) return false
        val options = tool.options(settings)
        // macOS turns the wheel sideways while Shift is held.
        val steps = if (event.accumulatedScrollY != 0) event.accumulatedScrollY else -event.accumulatedScrollX
        if (options.isEmpty() || steps == 0) return true
        val next = options[Math.floorMod(options.indexOf(selected(tool, settings)) - Integer.signum(steps), options.size)]
        chosen = next
        chosenFor = ECHO_TICKS
        chosenIn = minecraft.player!!.inventory.selectedSlot
        showFor = SHOW_TICKS
        PlatformServices.clientNetworking.sendToServer(SelectBlockPayload(next))
        return true
    }

    /** Only the server knows what some blocks are as an item, so the slots change once it answers. */
    private fun picked(): Boolean {
        val minecraft = Minecraft.getInstance()
        if (minecraft.player?.isShiftKeyDown != true) return false
        val (_, stack) = held() ?: return false
        if (ToolSettings.of(stack).configuring) return false
        val hit = (minecraft.hitResult as? BlockHitResult)?.takeIf { it.type == HitResult.Type.BLOCK } ?: return false
        chosen = null
        showFor = SHOW_TICKS
        PlatformServices.clientNetworking.sendToServer(PickBlockPayload(hit.blockPos))
        return true
    }

    private val gear = id("textures/gui/configuration.png")

    internal fun drawGear(graphics: GuiGraphicsExtractor) {
        graphics.blit(gear, 0, 0, 16, 16, 0f, 0f, 24, 24, 24, 24)
    }

    /** The selected block, small on the tool's own icon. */
    private fun decorate(graphics: GuiGraphicsExtractor, stack: ItemStack, x: Int, y: Int): Boolean {
        val tool = stack.item as? BuildTool ?: return false
        val settings = ToolSettings.of(stack)
        val block = when {
            settings.configuring -> null
            held()?.second === stack -> selected(tool, settings)
            else -> tool.selected(settings)
        }
        if (block == null && !settings.configuring) return false
        graphics.pose().pushMatrix()
        graphics.pose().translate(x + 8f, y + 8f)
        graphics.pose().scale(0.55f, 0.55f)
        if (block == null) drawGear(graphics) else graphics.renderItem(block.create(), 0, 0)
        graphics.pose().popMatrix()
        return false
    }

    // ---- Above the hotbar -----------------------------------------------------

    private const val CELL = 20
    private const val SIDE = 3
    private const val NAME_H = 12
    private const val PANEL = 0x101018
    private const val EDGE = 0x5B6CFF

    private fun draw(graphics: GuiGraphicsExtractor, partial: Float) {
        val minecraft = Minecraft.getInstance()
        if (showFor <= 0 || minecraft.options.hideGui || !AnClientConfig.showsToolBlocks) return
        val (tool, stack) = held() ?: return
        val settings = ToolSettings.of(stack)
        val options = tool.options(settings)
        val block = selected(tool, settings) ?: return
        val alpha = ((showFor - partial) / FADE_TICKS).coerceIn(0f, 1f)
        fun faded(rgb: Int, strength: Int) = ((strength * alpha).toInt().coerceIn(0, 255) shl 24) or rgb

        val at = options.indexOf(block)
        val side = minOf(SIDE, (options.size - 1) / 2)
        // Never off the screen, which can be smaller than the one it was set for.
        val half = CELL / 2 + SIDE * (CELL + 1)
        val center = (graphics.guiWidth() / 2 + AnClientConfig.toolBlocksRight).coerceAtMost(graphics.guiWidth() - half).coerceAtLeast(half)
        val top = (graphics.guiHeight() - AnClientConfig.toolBlocksBottom - CELL).coerceAtLeast(NAME_H)
        for (offset in -side..side) {
            val x = center - CELL / 2 + offset * (CELL + 1)
            val current = offset == 0
            graphics.fill(x, top, x + CELL, top + CELL, faded(if (current) EDGE else PANEL, if (current) 255 else 150))
            if (current) graphics.fill(x + 1, top + 1, x + CELL - 1, top + CELL - 1, faded(PANEL, 230))
            // Items can't be faded, so they leave with the last of the frame.
            if (alpha > 0.3f) graphics.renderItem(options[Math.floorMod(at + offset, options.size)].create(), x + 2, top + 2)
        }
        if (alpha > 0.1f) graphics.drawCenteredString(minecraft.font, label(block), center, top - NAME_H, faded(0xFFFFFF, 255))
    }

    private fun label(block: ItemStackTemplate): Component {
        val player = Minecraft.getInstance().player!!
        val name = Component.empty().append(block.create().hoverName)
        if (player.hasInfiniteMaterials()) return name
        val status = status?.takeIf { it.block == block } ?: return name
        val carried = ToolBuilding.carried(player.inventory, block)
        val count = carried + status.stored
        name.append("  ").append(Component.literal(NumberFormat.getIntegerInstance().format(count)).withStyle(if (count == 0L) ChatFormatting.RED else ChatFormatting.GRAY))
        if (status.crafting) name.append("  ").append(text("tool.crafting").withStyle(ChatFormatting.AQUA))
        if (!status.connected) name.append("  ").append(text("tool.offline").withStyle(ChatFormatting.RED))
        return name
    }

    fun leftWorld() {
        status = null
        chosen = null
        InstantPlacing.stop()
    }
}
