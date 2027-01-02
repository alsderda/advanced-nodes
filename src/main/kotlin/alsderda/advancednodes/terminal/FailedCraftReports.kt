package alsderda.advancednodes.terminal

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.text
import com.mojang.serialization.Codec
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.item.PortableInventoryTerminalItem
import damien.nodeworks.item.PortableTerminalOpener
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.screen.CrystalBackedSource
import damien.nodeworks.script.cpu.CraftPlan
import damien.nodeworks.script.cpu.CraftState
import net.minecraft.ChatFormatting
import net.minecraft.core.GlobalPos
import net.minecraft.core.Registry
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.neoforged.fml.ModList
import top.theillusivec4.curios.api.CuriosApi

/**
 * An Advanced Wireless Terminal can tell whoever carries it about every craft that fails on the
 * network it is linked to, whoever or whatever ordered it. The setting is on the item.
 */
object FailedCraftReports {
    lateinit var COMPONENT: DataComponentType<Boolean>
        private set

    internal fun register() {
        COMPONENT = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE, Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, "report_failed_crafts"),
            DataComponentType.builder<Boolean>().persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL).build(),
        )
    }

    fun isOn(terminal: ItemStack): Boolean = AnItems.isAdvancedWirelessTerminal(terminal.item) && terminal.get(COMPONENT) == true

    fun set(terminal: ItemStack, on: Boolean) {
        if (!AnItems.isAdvancedWirelessTerminal(terminal.item)) return
        if (on) terminal.set(COMPONENT, true) else terminal.remove(COMPONENT)
    }

    /** [plan] failed on [cpu]. [network] is how Nodeworks names the CPU's network in chat. */
    @JvmStatic
    fun craftFailed(cpu: CraftingCoreBlockEntity, plan: CraftPlan, reason: String, snapshot: NetworkSnapshot, network: String) {
        if (cpu.scheduler.status(plan.orderId).state == CraftState.CANCELLED) return
        val level = cpu.level as? ServerLevel ?: return
        val controller = snapshot.controller?.pos ?: return
        val at = GlobalPos.of(level.dimension(), controller)
        for (player in level.server.playerList.players) {
            // Nodeworks itself tells the player who ordered it.
            if (player.uuid == plan.submitterUuid || !reportsFor(player, at)) continue
            player.sendSystemMessage(text("terminal.craft_failed", network, plan.rootItemName, plan.rootCount, reason).withStyle(ChatFormatting.RED))
        }
    }

    private val curiosLoaded by lazy { ModList.get().isLoaded("curios") }

    private fun reportsFor(player: ServerPlayer, controller: GlobalPos): Boolean {
        fun matches(stack: ItemStack) = isOn(stack) && linkedTo(player, stack) == controller
        val inventory = player.inventory
        if ((0 until inventory.containerSize).any { matches(inventory.getItem(it)) }) return true
        if (PortableTerminalOpener.extraHolders.any { it(player)?.invoke()?.let(::matches) == true }) return true
        // The hotkey only finds the first wearable terminal. A later one may cover this network.
        return curiosLoaded && CuriosApi.getCuriosInventory(player).orElse(null)?.findFirstCurio(::matches)?.isPresent == true
    }

    /** The Network Controller [terminal] reaches from where the player is, by the same rules as opening it. */
    private fun linkedTo(player: ServerPlayer, terminal: ItemStack): GlobalPos? {
        val crystal = PortableInventoryTerminalItem.getInstalledCrystal(terminal)
        if (crystal.isEmpty) return null
        val found = CrystalBackedSource.resolve(player.level().server, crystal, player) { terminal }
        return (found as? CrystalBackedSource.Resolution.Success)?.source?.let { GlobalPos.of(it.dimension, it.entryPoint) }
    }
}
