package alsderda.advancednodes.smoke

import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.smoke.SmokeScenarios.place
import alsderda.advancednodes.terminal.AdvancedTerminal
import alsderda.advancednodes.terminal.FailedCraftReports
import com.mojang.authlib.GameProfile
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.item.PortableInventoryTerminalItem
import damien.nodeworks.item.PortableTerminalOpener
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.script.cpu.CraftPlan
import damien.nodeworks.script.cpu.Operation
import java.util.UUID
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.players.PlayerList
import net.minecraft.world.Container
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.item.ItemStack
import net.neoforged.fml.ModList
import net.neoforged.neoforge.common.util.FakePlayer
import top.theillusivec4.curios.api.CuriosApi

/** An Advanced Wireless Terminal telling who carries it about failed crafts of its network. */
internal object FailedCraftChecks {
    private class Listener(level: ServerLevel, name: String) : FakePlayer(level, GameProfile(UUID.nameUUIDFromBytes(name.toByteArray()), name)) {
        val heard = ArrayList<String>()

        override fun sendSystemMessage(message: Component, overlay: Boolean) {
            if (!overlay) heard += message.string
        }
    }

    private fun field(name: String) = PlayerList::class.java.getDeclaredField(name).apply { isAccessible = true }

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build()
        val otherController = origin.above(6)
        place(level, otherController, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
        fun terminal(antenna: BlockPos): ItemStack {
            place(level, antenna, ModBlocks.BROADCAST_ANTENNA.defaultBlockState())
            val crystal = ItemStack(ModItems.LINK_CRYSTAL)
            (level.getBlockEntity(antenna) as Container).setItem(0, crystal)
            return ItemStack(AnItems.ADVANCED_WIRELESS_TERMINAL).also { PortableInventoryTerminalItem.setInstalledCrystal(it, crystal) }
        }
        val linked = terminal(net.freePos)
        val elsewhere = terminal(otherController.west()).also { FailedCraftReports.set(it, true) }
        NodeConnectionHelper.propagateNetworkId(level, origin)
        NodeConnectionHelper.propagateNetworkId(level, otherController)
        net.run(5)

        val carrier = Listener(level, "carrier")
        val stranger = Listener(level, "stranger")
        for (player in listOf(carrier, stranger)) player.setPos(origin.x + 0.5, origin.y + 2.0, origin.z + 0.5)
        stranger.inventory.setItem(3, elsewhere)
        carrier.inventory.setItem(20, linked)

        val cpu = level.getBlockEntity(origin.east(4)) as CraftingCoreBlockEntity
        /** What the carrier hears of a craft that can't get its ingredient. */
        fun fail(orderedBy: UUID? = null, cancel: Boolean = false): List<String> {
            carrier.heard.clear()
            var ended = false
            val ops = listOf(Operation.Pull(0, emptyList(), "minecraft:diamond", 1))
            cpu.submitCraft(CraftPlan("minecraft:jukebox", 3, ops, setOf(0), submitterUuid = orderedBy, rootItemName = "Jukebox"), level.gameTime) { ended = true }
            if (cancel) cpu.scheduler.cancelAll("cancelled")
            check("the craft ends", net.runUntil(200) { ended })
            return carrier.heard.toList()
        }
        fun one(heard: List<String>) = heard.size == 1 && "Jukebox" in heard[0]

        @Suppress("UNCHECKED_CAST")
        val players = field("players").get(server.playerList) as MutableList<ServerPlayer>
        @Suppress("UNCHECKED_CAST")
        val byId = field("playersByUUID").get(server.playerList) as MutableMap<UUID, ServerPlayer>
        val online = listOf(carrier, stranger)
        players += online
        online.associateByTo(byId) { it.uuid }
        try {
            check("failed crafts are not reported at first", fail().isEmpty()) { carrier.heard }
            val menu = InventoryTerminalMenu.createServer(76, carrier.inventory, level, null, null, true) { carrier.inventory.getItem(20) }
            carrier.containerMenu = menu
            AdvancedTerminal.menuOpened(carrier, menu)
            AdvancedTerminal.reportFailedCrafts(carrier, 999, true)
            check("a request for another menu changes nothing", !FailedCraftReports.isOn(linked))
            AdvancedTerminal.reportFailedCrafts(carrier, 76, true)
            carrier.containerMenu = carrier.inventoryMenu
            check("the button turns it on for the item", FailedCraftReports.isOn(carrier.inventory.getItem(20)))

            check("a craft nobody ordered is reported when it fails", one(fail())) { carrier.heard }
            check("also one of another player", one(fail(orderedBy = UUID(1, 2)))) { carrier.heard }
            check("an own one is reported once", one(fail(orderedBy = carrier.uuid))) { carrier.heard }
            check("a cancelled one is not", fail(cancel = true).isEmpty()) { carrier.heard }
            carrier.inventory.setItem(21, linked.copy())
            check("two terminals report it once", one(fail())) { carrier.heard }

            carrier.inventory.clearContent()
            check("without the terminal nothing is reported", fail().isEmpty()) { carrier.heard }
            val worn: (ServerPlayer) -> (() -> ItemStack)? = { if (it === carrier) ({ linked }) else null }
            PortableTerminalOpener.extraHolders += worn
            try {
                check("a worn terminal reports too", one(fail())) { carrier.heard }
            } finally {
                PortableTerminalOpener.extraHolders -= worn
            }
            if (ModList.get().isLoaded("curios")) {
                val slots = CuriosApi.getCuriosInventory(carrier).orElseThrow()
                // Fake players skip the login event that loads the slot definitions.
                slots.loadDatapacks()
                slots.addTransientSlotModifier("nodeworks", Identifier.parse("advanced_nodes:test"), 1.0, AttributeModifier.Operation.ADD_VALUE)
                val wornSlots = slots.getStacksHandler("nodeworks").orElseThrow()
                wornSlots.update()
                check("the player has two terminal slots", wornSlots.slots == 2) { wornSlots.slots }
                slots.setEquippedCurio("nodeworks", 0, elsewhere.copy())
                slots.setEquippedCurio("nodeworks", 1, linked.copy())
                check("the second worn terminal reports its own network", one(fail())) { carrier.heard }
                slots.setEquippedCurio("nodeworks", 1, ItemStack.EMPTY)
                check("removing the matching worn terminal stops reports", fail().isEmpty()) { carrier.heard }
                slots.setEquippedCurio("nodeworks", 0, ItemStack.EMPTY)
            }
            carrier.inventory.setItem(20, linked)
            carrier.setPos(origin.x + 100_000.5, origin.y + 2.0, origin.z + 0.5)
            check("out of the antenna's range nothing is reported", fail().isEmpty()) { carrier.heard }
            check("a terminal of another network reports none of them", stranger.heard.isEmpty()) { stranger.heard }
        } finally {
            players -= online.toSet()
            online.forEach { byId -= it.uuid }
        }
        for (pos in listOf(otherController, otherController.west())) level.removeBlock(pos, false)
        net.clear()
    }
}
