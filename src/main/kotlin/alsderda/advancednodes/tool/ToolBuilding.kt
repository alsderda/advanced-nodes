package alsderda.advancednodes.tool

import alsderda.advancednodes.antenna.AdvancedAntenna
import alsderda.advancednodes.network.InstantMissedPayload
import alsderda.advancednodes.text
import damien.nodeworks.block.NodeBlock
import damien.nodeworks.block.entity.BroadcastAntennaBlockEntity
import damien.nodeworks.item.NodeBlockItem
import damien.nodeworks.registry.ModBlocks
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.GlobalPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundSoundPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundSource
import net.minecraft.util.TriState
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.BlockHitResult
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent

/** What right-clicking a block with a [BuildTool] does, on the server. */
object ToolBuilding {

    /** Above the hotbar, and in the card panel, which has the hotbar behind it. */
    fun tell(player: ServerPlayer, message: Component) {
        player.sendSystemMessage(message, true)
        CardPanel.tell(player, message)
    }

    private fun problem(player: ServerPlayer, message: net.minecraft.network.chat.MutableComponent) = tell(player, message.withStyle(ChatFormatting.RED))

    /** Nodeworks closes most of its screens once the player is more than this many blocks away. */
    private const val SCREEN_RANGE = 8.0

    /** With Tool Reach, a click on a part of a network can come from too far away for its screen, so it places instead. */
    fun onRightClickBlock(event: PlayerInteractEvent.RightClickBlock) {
        if (event.itemStack.item !is BuildTool) return
        if (event.hand == InteractionHand.MAIN_HAND && ToolSettings.of(event.itemStack).configuring) {
            if (event.level.getBlockState(event.pos).block is NodeBlock) event.useBlock = TriState.FALSE
            return
        }
        val pos = AdvancedAntenna.base(event.level, event.pos)
        if (BuiltInRegistries.BLOCK.getKey(event.level.getBlockState(pos).block).namespace !in NetworkTool.NAMESPACES) return
        val player = event.entity
        if (!player.blockPosition().closerThan(pos, SCREEN_RANGE) || !player.position().closerThan(pos.center, SCREEN_RANGE)) event.useBlock = TriState.FALSE
    }

    fun use(player: ServerPlayer, level: ServerLevel, tool: BuildTool, context: UseOnContext): InteractionResult {
        // NeoForge records blocks that change while an item is used, as placed by it. The block's own
        // item does that below, and what a craft changes in a CPU isn't placed by anyone.
        level.captureBlockSnapshots = false
        val goOn = InstantBuilding.clicked(player)
        val stack = context.itemInHand
        val pos = context.clickedPos
        if (player.isShiftKeyDown && link(player, level, stack, pos)) return InteractionResult.SUCCESS_SERVER

        val settings = ToolSettings.of(stack)
        if (settings.configuring) return NodeConfiguration.use(player, level, stack, pos)
        val hit = BlockHitResult(context.clickLocation, context.clickedFace, pos, context.isInside)
        val replacement = if (player.isShiftKeyDown) tool.replacement(settings, level.getBlockState(pos)) else null
        if (!settings.instant || replacement != null) return build(player, level, tool, stack, hit, replacement) ?: InteractionResult.FAIL

        val at = tool.selected(settings)?.let { target(level, player, it.create(), hit) }
        val before = at?.let(level::getBlockState)
        val result = build(player, level, tool, stack, hit) ?: InteractionResult.FAIL
        if (at != null) {
            if (result.consumesAction() && level.getBlockState(at) !== before) InstantBuilding.placed(player, level, at, hit)
            else if (!goOn(at)) player.connection.send(InstantMissedPayload(at))
        }
        return result
    }

    /** Places the selected block at [hit], or swaps the clicked block for [replacement]. Null when there is none to place. */
    internal fun build(
        player: ServerPlayer, level: ServerLevel, tool: BuildTool, stack: ItemStack, hit: BlockHitResult, replacement: ItemStackTemplate? = null,
    ): InteractionResult? {
        val settings = ToolSettings.of(stack)
        val block = replacement ?: tool.selected(settings)
        if (block == null) {
            problem(player, text("tool.no_blocks", Component.keybind(BuildTool.SETTINGS_KEY)))
            return null
        }

        if (player.hasInfiniteMaterials()) return place(player, level, block.create(), hit, replacement != null)

        val inventory = player.inventory
        val (network, unreachable) = ToolNetwork.find(player, stack)
        val pipes = carried(inventory, PIPE)
        val slot = CARRIED.firstOrNull { matches(inventory.getItem(it), block) }
        val result = if (slot != null) {
            place(player, level, inventory.removeItem(slot, 1), hit, replacement != null) { left ->
                when {
                    !matches(left, block) -> giveBack(player, network, left)
                    inventory.getItem(slot).isEmpty -> inventory.setItem(slot, left)
                    else -> inventory.placeItemBackInInventory(left)
                }
            }
        } else {
            val name = block.create().hoverName
            if (network == null) {
                problem(player, text("tool.none_left", name).append(" ").append(text("tool.problem.$unreachable")))
                return null
            }
            val taken = network.take(block)
            if (taken == null) {
                ToolOrders.order(player, network, block, settings.batch, ranOut = true)
                return null
            }
            place(player, level, taken, hit, replacement != null) { left -> giveBack(player, network, left) }
        }
        // The Node's item hands the pipe it replaced to the player.
        if (replacement != null && network != null && carried(inventory, PIPE) > pipes)
            giveBack(player, network, inventory.removeItem(CARRIED.first { matches(inventory.getItem(it), PIPE) }, 1))
        if (result.consumesAction() && network != null && left(player, network, block) <= settings.orderAt)
            ToolOrders.order(player, network, block, settings.batch, ranOut = false)
        return result
    }

    private val PIPE by lazy { ItemStackTemplate(ModBlocks.PIPE.asItem()) }

    /** The slots blocks are used from, not what the player wears. */
    val CARRIED = (0 until Inventory.INVENTORY_SIZE) + Inventory.SLOT_OFFHAND

    /** How many of [block] the player has with them. */
    fun carried(inventory: Inventory, block: ItemStackTemplate): Long =
        CARRIED.sumOf { i -> inventory.getItem(i).let { if (matches(it, block)) it.count.toLong() else 0L } }

    fun matches(stack: ItemStack, block: ItemStackTemplate): Boolean =
        !stack.isEmpty && stack.item === block.item().value() && stack.componentsPatch == block.components()

    /** In the inventory and the network's storage together. */
    private fun left(player: ServerPlayer, network: ToolNetwork, block: ItemStackTemplate): Long =
        carried(player.inventory, block) + network.stored(block)

    /** To storage, and to the inventory what doesn't fit there. */
    internal fun giveBack(player: ServerPlayer, network: ToolNetwork?, items: ItemStack) {
        val rest = items.copyWithCount(items.count - (network?.store(items) ?: 0))
        if (!rest.isEmpty) player.inventory.placeItemBackInInventory(rest)
    }

    /** Where a click at [hit] puts the block [stack]. */
    fun target(level: Level, player: Player, stack: ItemStack, hit: BlockHitResult): BlockPos {
        val target = BlockPlaceContext(level, player, InteractionHand.MAIN_HAND, stack, hit)
        return ((stack.item as? BlockItem)?.updatePlacementContext(target) ?: target).clickedPos
    }

    /** Uses [stack], and hands what is left of it to [giveBack]. [replace] swaps the clicked block for it, as a
     *  Node's item does with a pipe. */
    private fun place(
        player: ServerPlayer, level: ServerLevel, stack: ItemStack, hit: BlockHitResult, replace: Boolean, giveBack: (ItemStack) -> Unit = {},
    ): InteractionResult {
        val context = UseOnContext(level, player, InteractionHand.MAIN_HAND, stack, hit)
        val at = target(level, player, stack, hit)
        val before = level.getBlockState(at)
        val inventory = player.inventory
        val slot = inventory.selectedSlot
        val tool = inventory.selectedItem
        val sneaking = player.isShiftKeyDown
        var result: InteractionResult = InteractionResult.FAIL
        // Some items put something else in the hand, such as the bucket powder snow was in, so the tool can't be there.
        inventory.setSelectedItem(stack)
        // Nodes replace a pipe for a player who isn't sneaking.
        if (replace) player.setShiftKeyDown(false) else if (stack.item is NodeBlockItem) player.setShiftKeyDown(true)
        try {
            result = stack.useOn(context)
            // Food that can't be planted here is eaten instead.
            if (player.isUsingItem) {
                player.stopUsingItem()
                result = InteractionResult.FAIL
            }
        } finally {
            player.setShiftKeyDown(sneaking)
            val left = if (result.consumesAction()) inventory.getItem(slot) else stack
            inventory.setItem(slot, tool)
            if (!left.isEmpty) giveBack(left)
        }
        // NeoForge tells the client what was in the hand when something prevents placing.
        if (!result.consumesAction()) player.connection.send(inventory.createInventoryUpdatePacket(slot))
        else if (!replace && level.getBlockState(at) !== before) playSound(player, level, at)
        return result
    }

    /** The one who places a block hears it from their own client, which doesn't know what the tool places. */
    private fun playSound(player: ServerPlayer, level: ServerLevel, pos: BlockPos) {
        val sound = level.getBlockState(pos).getSoundType(level, pos, player)
        sounds += player to ClientboundSoundPacket(
            BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound.placeSound), SoundSource.BLOCKS, pos.x + 0.5, pos.y + 0.5, pos.z + 0.5,
            (sound.volume + 1f) / 2f, sound.pitch * 0.8f, level.random.nextLong(),
        )
    }

    private val sounds = ArrayList<Pair<ServerPlayer, ClientboundSoundPacket>>()

    /** At the end of the tick, after its blocks were sent. Mods that work out how a sound echoes look at the blocks
     *  around it from another thread. A block entity that arrives meanwhile can be added by both threads at once,
     *  which breaks the chunk's list of them and crashes the client. This can't rule that out for blocks of the
     *  next tick, but those rarely arrive while a new sound is looked at. */
    fun sendSounds() {
        for ((player, sound) in sounds) player.connection.send(sound)
        sounds.clear()
    }

    fun reset() = sounds.clear()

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

    /** The player wants the block at [pos] in the tool, see [ToolSettings.withPicked]. */
    fun pick(player: ServerPlayer, pos: BlockPos) {
        val stack = player.mainHandItem
        val tool = stack.item as? BuildTool ?: return
        val settings = ToolSettings.of(stack)
        val level = player.level()
        // One block further than the client's reach, as Minecraft allows for its own pick block.
        if (player.isSpectator || settings.configuring || !player.isWithinBlockInteractionRange(pos, 1.0) || !level.isLoaded(pos)) return
        val state = level.getBlockState(pos)
        val item = state.getCloneItemStack(pos, level, false, player)
        val block = if (item.isEmpty) null else ItemStackTemplate.fromNonEmptyStack(item.copyWithCount(1))
        if (block == null || !tool.takes(block, player.registryAccess())) {
            problem(player, text("tool.cant_pick", if (item.isEmpty) state.block.name else item.hoverName))
            return
        }
        ToolSettings.set(stack, settings.withPicked(block, tool.selected(settings), ToolEnchantments.slots(stack)))
        ToolStatus.update(player)
    }
}
