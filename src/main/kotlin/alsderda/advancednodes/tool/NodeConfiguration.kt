package alsderda.advancednodes.tool

import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.node.AddonCard
import alsderda.advancednodes.stock.Craftables
import alsderda.advancednodes.node.NodeCardRules
import alsderda.advancednodes.text
import damien.nodeworks.block.NodeBlock
import damien.nodeworks.block.PipeBlock
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity.Companion.SLOTS_PER_SIDE
import damien.nodeworks.card.NodeCard
import damien.nodeworks.network.Connectable
import damien.nodeworks.network.NodeConnectionHelper
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtOps
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.component.CustomData
import net.minecraft.world.level.block.Block
import java.lang.ref.WeakReference

object NodeConfiguration {
    private const val KEY = "advanced_nodes_configuration"
    private val slots = 0 until NodeBlockEntity.TOTAL_SLOTS

    fun use(player: ServerPlayer, level: ServerLevel, tool: ItemStack, pos: BlockPos): InteractionResult {
        val node = level.getBlockEntity(pos) as? NodeBlockEntity ?: return InteractionResult.PASS
        if (!player.isShiftKeyDown) copy(player, tool, node)
        else if (player.mayBuild() && level.mayInteract(player, pos)) paste(player, tool, node)
        return InteractionResult.SUCCESS_SERVER
    }

    private fun problem(player: ServerPlayer, key: String) =
        ToolBuilding.tell(player, text(key).withStyle(ChatFormatting.RED))

    // Only copy settings. Other components, such as enchantments, belong to the physical card.
    private fun configured(template: ItemStack, card: ItemStack): ItemStack {
        card.set(DataComponents.CUSTOM_NAME, template.get(DataComponents.CUSTOM_NAME))
        card.set(DataComponents.CUSTOM_DATA, template.get(DataComponents.CUSTOM_DATA))
        AddonCard.copySettings(template, card, false)
        return card
    }

    private fun copy(player: ServerPlayer, tool: ItemStack, node: NodeBlockEntity) {
        val ops = player.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        val tag = CompoundTag()
        for (side in Direction.entries) tag.putBoolean(side.name, node.forcedPipeBlocked(side))
        for (i in slots) {
            val stack = node.getItem(i)
            if (stack.isEmpty) continue
            val card = configured(stack, ItemStack(stack.item))
            val encoded = ItemStack.CODEC.encodeStart(ops, card).result().orElse(null)
                ?: return problem(player, "tool.copy_failed")
            tag.put(i.toString(), encoded)
        }
        // Keep the tool below the client's NBT limit even alongside its building settings.
        if (tag.sizeInBytes() > 1024 * 1024) return problem(player, "tool.copy_failed")
        val data = tool.get(DataComponents.CUSTOM_DATA)?.copyTag() ?: CompoundTag()
        data.put(KEY, tag)
        tool.set(DataComponents.CUSTOM_DATA, CustomData.of(data))
        ToolBuilding.tell(player, text("tool.copied"))
    }

    private fun paste(player: ServerPlayer, tool: ItemStack, node: NodeBlockEntity) {
        val tag = tool.get(DataComponents.CUSTOM_DATA)?.copyTag()?.getCompound(KEY)?.orElse(null)
            ?: return problem(player, "tool.no_copy")
        val level = player.level()
        val ops = player.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        val blocked = Direction.entries.filter { tag.getBooleanOr(it.name, false) }
        val wanted = mutableMapOf<Int, ItemStack>()
        for (i in slots) {
            val encoded = tag.get(i.toString()) ?: continue
            val card = ItemStack.CODEC.parse(ops, encoded).result().orElse(null)
            if (card == null || card.item !is NodeCard || !NodeCardRules.fits(node, card)) return problem(player, "tool.incompatible")
            val side = Direction.entries[i / SLOTS_PER_SIDE]
            val pos = node.blockPos.relative(side)
            val neighbor = if (level.isLoaded(pos)) level.getBlockEntity(pos) as? Connectable else null
            if (side !in blocked && neighbor != null && neighbor.adjacencyFaceAllowed(side.opposite, null) &&
                !neighbor.forcedPipeBlocked(side.opposite)) return problem(player, "tool.pipe_face")
            wanted[i] = card
        }

        if (Direction.entries.any { ToolOrders.onTheWay(ToolOrders.Destination(level, node.blockPos, it)) > 0 })
            return problem(player, "tool.cards_pending")

        val (network, reason) = ToolNetwork.find(player, tool)
        val spare = slots.map(node::getItem).filterNot { it.isEmpty }.map { it.copy() }
        // Don't dismantle a working node if there's no way to supply a required kind of card.
        if (!player.hasInfiniteMaterials()) for ((kind, count) in wanted.values.groupingBy { it.item }.eachCount()) {
            val blank = ItemStackTemplate(kind)
            val need = count - spare.filter { it.item === kind }.sumOf { it.count } - ToolBuilding.carried(player.inventory, blank)
            if (need <= 0) continue
            if (network == null) return problem(player, "tool.problem.$reason")
            if (network.stored(blank) < need && !Craftables.has(network.level, network.snapshot, CraftTarget(blank))) {
                ToolBuilding.tell(player, text("tool.none_left", blank.create().hoverName).append(" ").append(text("tool.no_recipe")).withStyle(ChatFormatting.RED))
                return
            }
        }
        val ready = mutableMapOf<Int, ItemStack>()
        val missing = mutableMapOf<Int, ItemStack>()
        for ((i, template) in wanted) {
            val blank = ItemStackTemplate(template.item)
            val existing = spare.firstOrNull { !it.isEmpty && it.item === template.item }
            val carried = ToolBuilding.CARRIED.firstOrNull { ToolBuilding.matches(player.inventory.getItem(it), blank) }
            val card = when {
                existing != null -> existing.split(1)
                player.hasInfiniteMaterials() -> blank.create()
                carried != null -> player.inventory.removeItem(carried, 1)
                else -> network?.take(blank)
            }
            if (card == null) missing[i] = template
            else ready[i] = configured(template, card)
        }
        for (i in slots) {
            val stack = ready[i] ?: ItemStack.EMPTY
            if (!ItemStack.matches(node.getItem(i), stack)) node.setItem(i, stack)
        }
        for (stack in spare) if (!stack.isEmpty) ToolBuilding.giveBack(player, network, stack)
        connections(level, node, blocked)
        if (missing.isEmpty()) return ToolBuilding.tell(player, text("tool.pasted"))
        if (network == null) return problem(player, "tool.problem.$reason")
        for ((i, template) in missing) {
            val side = Direction.entries[i / SLOTS_PER_SIDE]
            val into = ToolOrders.Destination(level, node.blockPos, side, Delivery(node, i % SLOTS_PER_SIDE, template))
            ToolOrders.orderCard(player, network, ItemStackTemplate(template.item), into)
        }
    }

    class Delivery(node: NodeBlockEntity, val slot: Int, private val template: ItemStack) {
        private val original = WeakReference(node)
        fun fits(node: NodeBlockEntity) = original.get() === node
        fun apply(card: ItemStack) = configured(template, card)
    }

    private fun connections(level: ServerLevel, node: NodeBlockEntity, blocked: List<Direction>) {
        val changes = Direction.entries.filter { node.forcedPipeBlocked(it) != (it in blocked) }
        if (changes.isEmpty()) return
        changes.forEach(node::toggleForcedPipeBlock)
        // As with the wrench, refresh both ends even if the change just split the network.
        val ends = listOf(node.blockPos) + changes.map { node.blockPos.relative(it) }.filter(level::isLoaded)
        for (pos in ends) {
            val state = level.getBlockState(pos)
            val next = when (state.block) {
                is NodeBlock -> NodeBlock.rebuildState(level, pos, state)
                is PipeBlock -> PipeBlock.rebuildState(level, pos, state)
                else -> continue
            }
            if (next != state) level.setBlock(pos, next, Block.UPDATE_ALL)
        }
        for (pos in ends) NodeConnectionHelper.propagateNetworkId(level, pos, ends)
    }
}
