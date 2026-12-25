package alsderda.advancednodes.tool

import alsderda.advancednodes.craft.CraftOrder
import alsderda.advancednodes.craft.CraftProblems
import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.stock.Craftables
import alsderda.advancednodes.text
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.CraftingHelper
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStackTemplate
import java.util.UUID

/** The crafts players ordered with their tools. Kept in memory only: after a restart the CPU still finishes
 *  them, just nobody is told. */
object ToolOrders {
    /** Where in a node a card goes once it is made. */
    data class Destination(val level: ServerLevel, val node: BlockPos, val side: Direction)

    private class Pending(val player: UUID, val network: ToolNetwork, val target: CraftTarget, val order: CraftOrder, val into: Destination?) {
        /** Since when a finished card is waited for. */
        var waits = 0
    }

    /** One that no CPU was free for yet, tried again [until] then. */
    private class Waiting(val player: UUID, val network: ToolNetwork, val target: CraftTarget, val count: Int, val into: Destination?, val until: Long)

    private val pending = ArrayList<Pending>()
    private val waiting = ArrayList<Waiting>()

    private data class Failure(val message: Component, val until: Long)

    private val failures = HashMap<Pair<UUID, CraftTarget>, Failure>()

    /** Planning a craft that can't start takes a while, and a held button asks five times a second. */
    private const val RETRY_TICKS = 60L
    /** How long a finished craft may take to reach storage. */
    private const val ARRIVAL_TICKS = 100
    private const val START_TICKS = 20
    /** Ten minutes. */
    private const val WAIT_TICKS = 12_000L
    /** Per player. */
    private const val MAX_WAITING = 64

    fun reset() {
        pending.clear()
        waiting.clear()
        failures.clear()
    }

    fun isCrafting(network: ToolNetwork, block: ItemStackTemplate): Boolean {
        val target = CraftTarget(block)
        fun here(other: ToolNetwork) = other.pos == network.pos && other.level === network.level
        return pending.any { it.into == null && it.target == target && here(it.network) } ||
            waiting.any { it.into == null && it.target == target && here(it.network) } ||
            CraftOrder.plansOf(network.level, network.snapshot, network.pos).any { plan -> CraftOrder.isFor(plan, target) && pending.none { it.order.plan === plan } }
    }

    /** Orders [batch] of [block], unless some are on their way. With [ranOut] the player is waiting for one
     *  and hears about it each time, otherwise only when something happens. */
    fun order(player: ServerPlayer, network: ToolNetwork, block: ItemStackTemplate, batch: Int, ranOut: Boolean) {
        val target = CraftTarget(block)
        if (isCrafting(network, block)) {
            if (ranOut) ToolBuilding.tell(player, text("tool.still_crafting", target.name()).withStyle(ChatFormatting.YELLOW))
            return
        }
        submit(player, network, target, batch, null, ranOut)
    }

    /** How many cards are being made for that side of a node. */
    fun onTheWay(into: Destination): Int = pending.count { it.into == into } + waiting.count { it.into == into }

    /** Orders one [card] for a node. */
    fun orderCard(player: ServerPlayer, network: ToolNetwork, card: ItemStackTemplate, into: Destination) =
        submit(player, network, CraftTarget(card), 1, into, true)

    private fun submit(player: ServerPlayer, network: ToolNetwork, target: CraftTarget, count: Int, into: Destination?, ranOut: Boolean) {
        val now = network.level.gameTime
        val key = player.uuid to target
        failures[key]?.let {
            if (now < it.until) {
                if (ranOut) ToolBuilding.tell(player, it.message)
                return
            }
        }
        failures.remove(key)
        val message = if (Craftables.has(network.level, network.snapshot, target)) {
            val request = Waiting(player.uuid, network, target, count, into, now + WAIT_TICKS)
            val problem = start(request)
            when {
                problem == null -> return ToolBuilding.tell(player, requested(if (ranOut) "tool.requested" else "tool.requested_early", pending.last()))
                problem === CraftProblems.CPUS_BUSY && waiting.count { it.player == player.uuid } < MAX_WAITING -> {
                    waiting += request
                    return ToolBuilding.tell(player, text("tool.waiting", count, target.name()).withStyle(ChatFormatting.YELLOW))
                }
                else -> cantCraft(target, problem)
            }
        } else if (!ranOut) return
        else text("tool.none_left", target.name()).append(" ").append(text("tool.no_recipe")).withStyle(ChatFormatting.RED)
        failures[key] = Failure(message, now + RETRY_TICKS)
        ToolBuilding.tell(player, message)
    }

    private fun requested(key: String, order: Pending) = text(key, maxOf(order.order.makes, 1L), order.target.name()).withStyle(ChatFormatting.AQUA)

    private fun cantCraft(target: CraftTarget, problem: Problem) = text("tool.cant_craft", target.name(), problem.title).withStyle(ChatFormatting.RED)

    /** Hands it to a CPU. Null when one took it, else what is in the way. */
    private fun start(r: Waiting): Problem? =
        when (val result = BlockCraftSubmitter.submit(r.network.level, r.network.pos, r.target.stack(), r.count, ChannelFilter.All)) {
            is BlockCraftSubmitter.Result.Submitted -> {
                pending += Pending(r.player, r.network, r.target, CraftOrder(r.network.level, r.target, result), r.into)
                null
            }
            BlockCraftSubmitter.Result.NoCpu -> CraftProblems.NO_CPU
            is BlockCraftSubmitter.Result.Failed ->
                if (result.reason == CraftingHelper.ALL_CPUS_BUSY) CraftProblems.CPUS_BUSY else CraftProblems.explain(result.reason, nameOf = CraftOrder::nameOf)
            else -> CraftProblems.NO_CONTROLLER
        }

    /** Starts what waited for a CPU, in the order it was asked for. */
    private fun startWaiting(server: MinecraftServer) {
        // One that needs a big CPU doesn't hold up those a small one can make, just more of the same.
        val busy = HashSet<List<Any>>()
        waiting.removeIf { r ->
            val network = r.network
            val same = listOf(network.level, network.pos, r.target, r.count)
            val expired = network.level.gameTime >= r.until
            // Without its controller the network looks as if it had no CPU.
            if (!expired && (!network.level.isLoaded(network.pos) || same in busy || CraftingHelper.cpuAvailability(network.level, network.snapshot) == CraftingHelper.CpuAvailability.ALL_BUSY))
                return@removeIf false
            val problem = start(r)
            if (problem === CraftProblems.CPUS_BUSY && !expired) {
                busy += same
                return@removeIf false
            }
            server.playerList.getPlayer(r.player)?.let {
                ToolBuilding.tell(it, if (problem == null) requested("tool.requested", pending.last()) else cantCraft(r.target, problem))
            }
            true
        }
    }

    fun tick(server: MinecraftServer) {
        if (failures.isNotEmpty()) failures.values.removeIf { it.until + RETRY_TICKS < server.overworld().gameTime }
        if (waiting.isNotEmpty() && server.tickCount % START_TICKS == 0) startWaiting(server)
        if (pending.isEmpty()) return
        pending.removeIf { p ->
            val player = server.playerList.getPlayer(p.player)
            when (succeeded(p)) {
                null -> false
                false -> {
                    val why = if (p.order.isComplete) p.order.problem else CraftProblems.CPU_REMOVED
                    player?.let { ToolBuilding.tell(it, cantCraft(p.target, why)) }
                    true
                }
                true -> if (p.into == null) {
                    player?.let { ToolBuilding.tell(it, text("tool.ready", maxOf(p.order.makes, 1L), p.target.name()).withStyle(ChatFormatting.GREEN)) }
                    true
                } else deliver(p, p.into, player)
            }
        }
    }

    /** Null while it is still being made. */
    private fun succeeded(p: Pending): Boolean? {
        val level = p.network.level
        return when {
            p.order.isComplete -> p.order.success
            !p.order.isLost(level) -> null
            p.order.finishedLater -> true
            p.order.goesOn(level) -> null
            else -> false
        }
    }

    /** Puts a finished card in the node it was made for. False while the card isn't in storage yet. */
    private fun deliver(p: Pending, into: Destination, player: ServerPlayer?): Boolean {
        val card = p.target.item!!
        val space = CardPanel.space(into, card)
        val taken = if (space == null) null else p.network.take(card)
        if (space != null && taken == null && p.waits++ < ARRIVAL_TICKS) return false
        if (space != null && taken != null) CardPanel.insert(into, space, taken)
        val key = if (taken != null) "tool.card_inserted" else "tool.card_ready"
        player?.let { ToolBuilding.tell(it, text(key, p.target.name()).withStyle(ChatFormatting.GREEN)) }
        return true
    }
}
