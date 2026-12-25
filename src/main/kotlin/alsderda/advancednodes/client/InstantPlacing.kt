package alsderda.advancednodes.client

import alsderda.advancednodes.network.InstantPlacePayload
import alsderda.advancednodes.tool.BuildTool
import alsderda.advancednodes.tool.HoldColumn
import alsderda.advancednodes.tool.InstantBuilding
import alsderda.advancednodes.tool.ToolBuilding
import alsderda.advancednodes.tool.ToolSettings
import damien.nodeworks.platform.PlatformServices
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.neoforged.neoforge.client.event.InputEvent

/** Instant placing: after a normal click, a held button goes on with a [HoldColumn]. */
internal object InstantPlacing {
    private class Hold(val level: ClientLevel, val slot: Int, val tool: BuildTool, val first: BlockPos, val before: BlockState, val column: HoldColumn) {
        var age = 0
        var placed = false
        /** Blocks of the column that aren't there yet, from the first on, and when the server was last asked for them. */
        val missing = LinkedHashMap<BlockPos, Int>()
    }

    private var hold: Hold? = null

    /** How long the first block may take to show up. Without it, the click did something else, such as open a door. */
    private const val ANSWER_TICKS = 40
    /** Storage can run out and a cow can stand in the way, so blocks that are missing are asked for again. */
    private const val RETRY_TICKS = 5
    private const val NOT_ASKED = -RETRY_TICKS

    fun stop() {
        hold = null
    }

    /** The click placed nothing. Minecraft's next one tries again. */
    fun missed(first: BlockPos) {
        if (hold?.first == first) stop()
    }

    /** Minecraft uses the item, for a click and then every fourth tick. */
    fun used(event: InputEvent.InteractionKeyMappingTriggered, selected: (BuildTool, ToolSettings) -> ItemStackTemplate?) {
        if (!event.isUseItem || event.isCanceled) return
        if (hold != null) {
            event.isCanceled = true
            event.setSwingHand(false)
        } else if (event.hand == InteractionHand.MAIN_HAND) hold = start(selected)
    }

    private fun start(selected: (BuildTool, ToolSettings) -> ItemStackTemplate?): Hold? {
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player ?: return null
        val level = minecraft.level ?: return null
        val stack = player.mainHandItem
        val tool = stack.item as? BuildTool ?: return null
        val settings = ToolSettings.of(stack)
        val hit = (minecraft.hitResult as? BlockHitResult)?.takeIf { it.type == HitResult.Type.BLOCK } ?: return null
        if (!settings.instant || player.isSpectator) return null
        if (player.isShiftKeyDown && tool.replacement(settings, level.getBlockState(hit.blockPos)) != null) return null
        val block = selected(tool, settings) ?: return null
        val first = ToolBuilding.target(level, player, block.create(), hit)
        // It fits once the player is out of the way, Minecraft's own clicks try that sooner.
        if (player.boundingBox.intersects(AABB(first))) return null
        return Hold(level, player.inventory.selectedSlot, tool, first, level.getBlockState(first), HoldColumn(first, hit.direction))
    }

    private fun isHeld(hold: Hold, minecraft: Minecraft, player: LocalPlayer) = minecraft.options.keyUse.isDown && minecraft.screen == null &&
        minecraft.level === hold.level && player.isAlive && player.inventory.selectedSlot == hold.slot &&
        player.mainHandItem.let { it.item === hold.tool && ToolSettings.of(it).instant }

    fun tick() {
        val hold = hold ?: return
        val minecraft = Minecraft.getInstance()
        if (minecraft.isPaused) return
        val player = minecraft.player
        if (player == null || !isHeld(hold, minecraft, player)) return stop()
        val level = hold.level
        hold.age++
        if (!hold.placed) hold.placed = level.getBlockState(hold.first) !== hold.before
        if (!hold.placed) {
            if (hold.age > ANSWER_TICKS) stop()
            return
        }

        val cells = hold.column.grow(player.eyePosition) {
            InstantBuilding.isFree(level, it) && player.isWithinBlockInteractionRange(it, InstantBuilding.EXTRA_REACH) && !player.boundingBox.intersects(AABB(it))
        }
        for (cell in cells) hold.missing[cell] = NOT_ASKED
        val block = hold.tool.selected(ToolSettings.of(player.mainHandItem))?.item()?.value()
        hold.missing.keys.removeIf {
            !InstantBuilding.isFree(level, it) || level.getBlockState(it).block.asItem() === block || !player.isWithinBlockInteractionRange(it, InstantBuilding.EXTRA_REACH)
        }
        val now = hold.missing.filter { (cell, asked) -> hold.age - asked >= RETRY_TICKS && !player.boundingBox.intersects(AABB(cell)) }.keys
        if (now.isEmpty()) return
        // Some never fit, such as a torch on a torch. Asking for those again shouldn't keep the arm swinging.
        if (now.any { hold.missing[it] == NOT_ASKED }) player.swing(InteractionHand.MAIN_HAND)
        for (cell in now) hold.missing[cell] = hold.age
        for (some in now.chunked(HoldColumn.MAX_CELLS)) PlatformServices.clientNetworking.sendToServer(InstantPlacePayload(hold.first, some))
    }
}
