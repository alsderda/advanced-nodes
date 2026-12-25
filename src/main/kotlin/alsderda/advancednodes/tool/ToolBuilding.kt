package alsderda.advancednodes.tool

import alsderda.advancednodes.antenna.AdvancedAntenna
import alsderda.advancednodes.text
import damien.nodeworks.block.entity.BroadcastAntennaBlockEntity
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.GlobalPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundSoundPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.phys.BlockHitResult

/** What right-clicking a block with a [BuildTool] does, on the server. */
object ToolBuilding {

    /** Above the hotbar, and in the card panel, which has the hotbar behind it. */
    fun tell(player: ServerPlayer, message: Component) {
        player.sendSystemMessage(message, true)
        CardPanel.tell(player, message)
    }

    private fun problem(player: ServerPlayer, message: net.minecraft.network.chat.MutableComponent): InteractionResult {
        tell(player, message.withStyle(ChatFormatting.RED))
        return InteractionResult.FAIL
    }

    fun use(player: ServerPlayer, level: ServerLevel, tool: BuildTool, context: UseOnContext): InteractionResult {
        // NeoForge records blocks that change while an item is used, as placed by it. The block's own
        // item does that below, and what a craft changes in a CPU isn't placed by anyone.
        level.captureBlockSnapshots = false
        val stack = context.itemInHand
        val pos = context.clickedPos
        if (player.isShiftKeyDown && link(player, level, stack, pos)) return InteractionResult.SUCCESS_SERVER

        val settings = ToolSettings.of(stack)
        val replacement = if (player.isShiftKeyDown) tool.replacement(settings, level.getBlockState(pos)) else null
        val block = replacement ?: tool.selected(settings)
            ?: return problem(player, text("tool.no_blocks", Component.keybind(BuildTool.SETTINGS_KEY)))
        val hit = BlockHitResult(context.clickLocation, context.clickedFace, pos, context.isInside)

        if (player.hasInfiniteMaterials()) return place(player, level, block.create(), hit, replacement != null)

        val inventory = player.inventory
        val (network, unreachable) = ToolNetwork.find(player, stack)
        val slot = (0 until inventory.containerSize).firstOrNull { matches(inventory.getItem(it), block) }
        val result = if (slot != null) {
            place(player, level, inventory.getItem(slot), hit, replacement != null).also { inventory.setChanged() }
        } else {
            val name = block.create().hoverName
            if (network == null) return problem(player, text("tool.none_left", name).append(" ").append(text("tool.problem.$unreachable")))
            val taken = network.take(block)
            if (taken == null) {
                ToolOrders.order(player, network, block, settings.batch, ranOut = true)
                return InteractionResult.FAIL
            }
            place(player, level, taken, hit, replacement != null).also { giveBack(player, network, taken) }
        }
        if (result.consumesAction() && network != null && left(player, network, block) <= settings.orderAt(block))
            ToolOrders.order(player, network, block, settings.batch, ranOut = false)
        return result
    }

    fun matches(stack: ItemStack, block: ItemStackTemplate): Boolean =
        !stack.isEmpty && stack.item === block.item().value() && stack.componentsPatch == block.components()

    /** In the inventory and the network's storage together. */
    private fun left(player: ServerPlayer, network: ToolNetwork, block: ItemStackTemplate): Long =
        (0 until player.inventory.containerSize).sumOf { i -> player.inventory.getItem(i).let { if (matches(it, block)) it.count.toLong() else 0L } } +
            network.stored(block)

    private fun giveBack(player: ServerPlayer, network: ToolNetwork, taken: ItemStack) {
        if (taken.isEmpty) return
        val rest = taken.copyWithCount(taken.count - network.store(taken))
        if (!rest.isEmpty) player.inventory.placeItemBackInInventory(rest)
    }

    /** Uses [stack] as if the player held it. [replace] swaps the clicked block for it, as a Node's item does with a pipe. */
    private fun place(player: ServerPlayer, level: ServerLevel, stack: ItemStack, hit: BlockHitResult, replace: Boolean): InteractionResult {
        val context = UseOnContext(level, player, InteractionHand.MAIN_HAND, stack, hit)
        // Nodes only replace a pipe for a player who isn't sneaking.
        if (replace) {
            player.setShiftKeyDown(false)
            return try { stack.useOn(context) } finally { player.setShiftKeyDown(true) }
        }
        val at = BlockPlaceContext(context).clickedPos
        val before = level.getBlockState(at)
        val result = stack.useOn(context)
        if (result.consumesAction() && level.getBlockState(at) !== before) playSound(player, level, at)
        return result
    }

    /** The one who places a block hears it from their own client, which doesn't know what the tool places. */
    private fun playSound(player: ServerPlayer, level: ServerLevel, pos: BlockPos) {
        val sound = level.getBlockState(pos).getSoundType(level, pos, player)
        player.connection.send(ClientboundSoundPacket(
            BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound.placeSound), SoundSource.BLOCKS, pos.x + 0.5, pos.y + 0.5, pos.z + 0.5,
            (sound.volume + 1f) / 2f, sound.pitch * 0.8f, level.random.nextLong(),
        ))
    }

    /** Links [tool] when [clicked] is part of an Advanced Broadcast Antenna. */
    private fun link(player: ServerPlayer, level: ServerLevel, tool: ItemStack, clicked: BlockPos): Boolean {
        val pos = AdvancedAntenna.base(level, clicked)
        val antenna = level.getBlockEntity(pos) as? BroadcastAntennaBlockEntity ?: return false
        if (!AdvancedAntenna.isAdvanced(antenna)) return false
        link(tool, GlobalPos.of(level.dimension(), pos))
        if (AdvancedAntenna.network(antenna) == null) tell(player, text("tool.linked_no_network").withStyle(ChatFormatting.YELLOW))
        else tell(player, text("tool.just_linked").withStyle(ChatFormatting.GREEN))
        return true
    }

    fun link(tool: ItemStack, antenna: GlobalPos) = ToolSettings.set(tool, ToolSettings.of(tool).copy(antenna = antenna))

    /** The player scrolled to [block]. */
    fun select(player: ServerPlayer, block: ItemStackTemplate) {
        val stack = player.mainHandItem
        val tool = stack.item as? BuildTool ?: return
        val settings = ToolSettings.of(stack)
        if (block !in tool.options(settings)) return
        ToolSettings.set(stack, settings.copy(selected = block))
        ToolStatus.update(player)
    }


}
