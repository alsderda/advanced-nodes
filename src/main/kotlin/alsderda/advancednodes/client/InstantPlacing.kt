package alsderda.advancednodes.client

import alsderda.advancednodes.network.InstantPlacePayload
import alsderda.advancednodes.tool.BuildTool
import alsderda.advancednodes.tool.HoldPath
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
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.neoforged.neoforge.client.event.InputEvent

/** Instant placing: after a normal click, a held button places blocks each tick along a [HoldPath]. */
internal object InstantPlacing {
    private class Hold(val level: ClientLevel, val slot: Int, val tool: BuildTool, val first: BlockPos, val before: BlockState, val path: HoldPath) {
        var age = 0
        var placed = false
        /** Every block of the path. */
        val built = hashSetOf(first)
        /** Those that aren't there yet, in the order of the path, and when the server was last asked for them. */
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
        return Hold(level, player.inventory.selectedSlot, tool, first, level.getBlockState(first), HoldPath(first, hit.direction, player.position()))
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
        if (!hold.placed && hold.age > ANSWER_TICKS) return stop()

        val view = Without(level, hold.built)
        val cells = hold.path.advance(player.position(), player.eyePosition, player.lookAngle, player.blockInteractionRange()) { from, to ->
            view.clip(ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player)).takeIf { it.type == HitResult.Type.BLOCK }
        }
        hold.built += cells
        for (cell in cells) hold.missing.putIfAbsent(cell, NOT_ASKED)
        val block = hold.tool.selected(ToolSettings.of(player.mainHandItem))?.item()?.value()
        hold.missing.keys.removeIf {
            !InstantBuilding.isFree(level, it) || level.getBlockState(it).block.asItem() === block || !player.isWithinBlockInteractionRange(it, InstantBuilding.EXTRA_REACH)
        }
        val now = hold.missing.filter { (cell, asked) -> hold.age - asked >= RETRY_TICKS && !player.boundingBox.intersects(AABB(cell)) }.keys
        if (now.isEmpty()) return
        for (cell in now) hold.missing[cell] = hold.age
        for (some in now.chunked(HoldPath.MAX_CELLS)) PlatformServices.clientNetworking.sendToServer(InstantPlacePayload(hold.first, some))
        player.swing(InteractionHand.MAIN_HAND)
    }

    /** The [level] without some blocks, and without grass and the like. */
    private class Without(private val level: BlockGetter, private val blocks: Set<BlockPos>) : BlockGetter {
        private fun isGone(pos: BlockPos) = pos in blocks || InstantBuilding.isFree(level, pos)
        override fun getBlockState(pos: BlockPos): BlockState = if (isGone(pos)) Blocks.AIR.defaultBlockState() else level.getBlockState(pos)
        override fun getFluidState(pos: BlockPos): FluidState = if (isGone(pos)) Fluids.EMPTY.defaultFluidState() else level.getFluidState(pos)
        override fun getBlockEntity(pos: BlockPos): BlockEntity? = if (isGone(pos)) null else level.getBlockEntity(pos)
        override fun getHeight(): Int = level.height
        override fun getMinY(): Int = level.minY
    }
}
