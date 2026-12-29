package alsderda.advancednodes.tool

import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.network.CardPanelPayload
import alsderda.advancednodes.node.NodeCardRules
import alsderda.advancednodes.stock.Craftables
import alsderda.advancednodes.text
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.NodeCard
import damien.nodeworks.screen.NodeSideScreenHandler
import net.minecraft.ChatFormatting
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentSerialization
import net.minecraft.network.codec.StreamCodec
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import java.util.WeakHashMap

/**
 * The network's cards beside a node screen, for a player who carries an Advanced Network Tool. Clicking one
 * puts it in the side that is shown, crafting it first if need be, and cards dropped on the panel go to storage.
 */
object CardPanel {
    /** A card the network has [stored], or can make. */
    data class Entry(val card: ItemStackTemplate, val stored: Long, val craftable: Boolean) {
        val blank: Boolean get() = card.components() == DataComponentPatch.EMPTY
    }

    /** [problem] ends the key `tool.problem.*`, empty when the network is in reach. [message] is about what the player just did. */
    data class View(val problem: String, val cards: List<Entry>, val message: Component? = null) {
        companion object {
            val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, View> = StreamCodec.of(
                { buf, v ->
                    buf.writeUtf(v.problem)
                    buf.writeVarInt(v.cards.size)
                    for (e in v.cards) {
                        ItemStackTemplate.STREAM_CODEC.encode(buf, e.card)
                        buf.writeVarLong(e.stored)
                        buf.writeBoolean(e.craftable)
                    }
                    buf.writeBoolean(v.message != null)
                    v.message?.let { ComponentSerialization.STREAM_CODEC.encode(buf, it) }
                },
                { buf ->
                    View(
                        buf.readUtf(), List(buf.readVarInt()) { Entry(ItemStackTemplate.STREAM_CODEC.decode(buf), buf.readVarLong(), buf.readBoolean()) },
                        if (buf.readBoolean()) ComponentSerialization.STREAM_CODEC.decode(buf) else null,
                    )
                },
            )
        }
    }

    private const val REFRESH_TICKS = 20L
    /** Configured cards listed per kind. */
    private const val MAX_VARIANTS = 128

    /** What each open menu was last told, null for no panel. */
    private val sent = WeakHashMap<NodeSideScreenHandler, View?>()

    /** What each open menu shows as [View.message], and until when. */
    private val messages = WeakHashMap<NodeSideScreenHandler, Pair<Component, Long>>()
    private const val MESSAGE_TICKS = 160L

    /** Says [message] in the panel, if [player] has one open. */
    fun tell(player: ServerPlayer, message: Component) {
        val menu = player.containerMenu as? NodeSideScreenHandler ?: return
        messages[menu] = message to player.level().gameTime + MESSAGE_TICKS
        update(player, menu)
    }

    private val CARDS by lazy { BuiltInRegistries.ITEM.filterIsInstance<NodeCard>() }

    fun tick(server: MinecraftServer, tick: Long) {
        for (player in server.playerList.players) {
            val menu = player.containerMenu as? NodeSideScreenHandler ?: continue
            if (menu !in sent || tick % REFRESH_TICKS == 0L) update(player, menu)
        }
    }

    private fun update(player: ServerPlayer, menu: NodeSideScreenHandler) {
        val message = messages[menu]?.takeIf { player.level().gameTime < it.second }?.first
        val now = view(player, menu)?.copy(message = message)
        val known = menu in sent
        // Also that there is none at first: menu ids repeat, and the client still knows the last panel for this one.
        if (sent.put(menu, now) != now || !known) player.connection.send(CardPanelPayload(menu.containerId, now))
    }

    /** The first tool with a network in reach, else the first one. */
    private fun find(player: ServerPlayer): Pair<ToolNetwork?, String>? {
        val inventory = player.inventory
        val found = (0 until inventory.containerSize).asSequence().map(inventory::getItem).filter { it.item is NetworkTool }
            .map { ToolNetwork.find(player, it) }.toList()
        return found.firstOrNull { it.first != null } ?: found.firstOrNull()
    }

    private fun node(player: ServerPlayer, menu: NodeSideScreenHandler): NodeBlockEntity? =
        (player.level().getBlockEntity(menu.getNodePos()) as? NodeBlockEntity)?.takeIf { it.stillValid(player) }

    fun view(player: ServerPlayer, menu: NodeSideScreenHandler): View? {
        val (network, problem) = find(player) ?: return null
        val node = node(player, menu) ?: return null
        if (network == null) return View(problem, emptyList())
        val craftable = Craftables.on(network.level, network.snapshot)
        val cache = network.cache
        return View("", CARDS.filter { NodeCardRules.fits(node, ItemStack(it)) }.flatMap { card ->
            val blank = ItemStackTemplate(card)
            val stored = network.stored(blank)
            val makes = CraftTarget(blank) in craftable
            val variants = cache.variantsOf(BuiltInRegistries.ITEM.getKey(card).toString()).take(MAX_VARIANTS)
                .filter { it.count > 0 }.map { Entry(ItemStackTemplate(card, it.componentsPatch), it.count, false) }
            (if (stored > 0 || makes) listOf(Entry(blank, stored, makes)) else emptyList()) + variants
        })
    }

    private fun openMenu(player: ServerPlayer, containerId: Int): NodeSideScreenHandler? =
        (player.containerMenu as? NodeSideScreenHandler)?.takeIf { it.containerId == containerId && !player.isSpectator }

    /** Puts [card] in the side [player] looks at. */
    fun take(player: ServerPlayer, containerId: Int, card: ItemStackTemplate) {
        val menu = openMenu(player, containerId) ?: return
        val network = find(player)?.first ?: return
        val node = node(player, menu) ?: return
        val kind = card.item().value() as? NodeCard ?: return
        if (!NodeCardRules.fits(node, ItemStack(kind))) return
        val into = ToolOrders.Destination(player.level(), node.blockPos, menu.activeSide)
        fun full() = ToolBuilding.tell(player, text("tool.side_full").withStyle(ChatFormatting.RED))
        val slot = space(into, card) ?: return full()
        val taken = network.take(card)
        when {
            taken != null -> insert(into, slot, taken)
            card.components() != DataComponentPatch.EMPTY -> {}
            // Those being made need their slots.
            ToolOrders.onTheWay(into) >= freeSlots(node, into.side).size -> full()
            else -> ToolOrders.orderCard(player, network, card, into)
        }
        update(player, menu)
    }

    /** Stores the cards on the player's cursor, or [one] of them. */
    fun store(player: ServerPlayer, containerId: Int, one: Boolean) {
        val menu = openMenu(player, containerId) ?: return
        val network = find(player)?.first ?: return
        val carried = menu.carried
        if (carried.item !is NodeCard) return
        val stored = network.store(if (one) carried.copyWithCount(1) else carried.copy())
        if (stored == 0) return ToolBuilding.tell(player, text("tool.no_room").withStyle(ChatFormatting.RED))
        menu.setCarried(carried.copyWithCount(carried.count - stored))
        update(player, menu)
    }

    /** The first slot that is free for [card], null without one or once the node is gone. */
    fun space(into: ToolOrders.Destination, card: ItemStackTemplate): Int? {
        val node = nodeAt(into) ?: return null
        if (!NodeCardRules.fits(node, card.create()) || node.faceRole(into.side) == NodeBlockEntity.FaceRole.PIPE) return null
        val delivery = into.delivery
        if (delivery != null) return delivery.slot.takeIf { delivery.fits(node) && node.getStack(into.side, it).isEmpty }
        return freeSlots(node, into.side).firstOrNull()
    }

    private fun freeSlots(node: NodeBlockEntity, side: Direction): List<Int> =
        (0 until NodeBlockEntity.SLOTS_PER_SIDE).filter { node.getStack(side, it).isEmpty }

    fun insert(into: ToolOrders.Destination, slot: Int, card: ItemStack) {
        nodeAt(into)?.setStack(into.side, slot, card)
        into.level.playSound(null, into.node, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 1f, 1f)
    }

    private fun nodeAt(into: ToolOrders.Destination): NodeBlockEntity? =
        if (into.level.isLoaded(into.node)) into.level.getBlockEntity(into.node) as? NodeBlockEntity else null
}
