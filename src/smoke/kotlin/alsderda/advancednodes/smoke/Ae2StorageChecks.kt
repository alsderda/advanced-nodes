package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.CraftMode
import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.smoke.LiveNetwork.Companion.LOG
import alsderda.advancednodes.smoke.LiveNetwork.Companion.PLANKS
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.smoke.SmokeScenarios.place
import appeng.api.AECapabilities
import appeng.api.config.Actionable
import appeng.api.networking.security.IActionSource
import appeng.api.stacks.AEFluidKey
import appeng.api.stacks.AEItemKey
import appeng.blockentity.storage.DriveBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.platform.MoveDeadline
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.platform.ScanCursor
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.Items
import net.minecraft.world.level.material.Fluid
import net.minecraft.world.level.material.Fluids

/** An ME network as network storage. Only loaded with AE2 (`-Pae2`). */
internal object Ae2StorageChecks {
    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build()
        fun ae(id: String) = Identifier.parse("ae2:$id")
        fun block(id: String) = BuiltInRegistries.BLOCK.getValue(ae(id)).defaultBlockState()
        val node = origin.south()
        val parts = listOf(ModBlocks.NODE.defaultBlockState(), block("interface"), block("drive"), block("creative_energy_cell"))
        parts.forEachIndexed { i, state -> place(level, node.above(i), state) }
        (level.getBlockEntity(node) as NodeBlockEntity).setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))
        (level.getBlockEntity(node.above(2)) as DriveBlockEntity).internalInventory.setItemDirect(0, ItemStack(BuiltInRegistries.ITEM.getValue(ae("item_storage_cell_64k"))))
        NodeConnectionHelper.propagateNetworkId(level, origin)
        val source = IActionSource.empty()
        val named = AEItemKey.of(ItemStack(LOG).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("keep")) })!!
        val log = AEItemKey.of(LOG)!!
        fun me() = level.getCapability(AECapabilities.ME_STORAGE, node.above(), Direction.DOWN)
        fun has(key: AEItemKey) = me()?.extract(key, 1000, Actionable.SIMULATE, source) ?: 0L
        check("ae2 storage: the ME network is up", net.runUntil(400) { me()?.insert(log, 16, Actionable.SIMULATE, source) == 16L })
        me()!!.insert(named, 5, Actionable.MODULATE, source)
        me()!!.insert(log, 16, Actionable.MODULATE, source)
        me()!!.insert(AEItemKey.of(Items.STONE), 64, Actionable.MODULATE, source)
        net.run(40)

        val storage = PlatformServices.storage
        val from = storage.getItemStorage(level, node.above(), Direction.DOWN)!!
        val to = storage.getItemStorage(level, net.targetPos, Direction.DOWN)!!
        val cursor = ScanCursor()
        // A full barrel and an expired deadline give each move exactly one rejected variant.
        for (i in 0 until net.target.containerSize) net.target.setItem(i, ItemStack(Items.DIRT, 64))
        fun tryOne() = MoveDeadline.within(0L) {
            storage.moveItems(from, to, { true }, 1L, cursor, item = LOG)
            cursor.key
        }
        val first = tryOne()
        val second = tryOne()
        check("ae2 storage: timed moves resume after a rejected variant", setOf(first, second) == setOf(log, named))
        net.target.clearContent()

        fun card(item: Item, amount: Int, craft: CraftMode) = TransferChecks.card(
            TransferSettings(TransferMode.STOCK, craft, interval = 1, entries = listOf(TransferSettings.Entry(ItemStackTemplate(item), amount))),
        )
        fun state() = "${has(log)} logs, ${has(named)} named, ${net.target.count(PLANKS)} planks brought"
        net.node.setStack(Direction.UP, 0, card(Items.STONE, 40, CraftMode.NEVER))
        check("ae2 storage: a card brings its item and no other", net.runUntil(200) { net.target.count(Items.STONE) == 40 } &&
            net.target.count(LOG) == 0 && has(AEItemKey.of(Items.STONE)) == 24L)
        net.target.clearContent()
        net.node.setStack(Direction.UP, 0, card(PLANKS, 10, CraftMode.MISSING))
        check("ae2 storage: what is missing is crafted from it", net.runUntil(4000) { net.target.count(PLANKS) == 10 }, ::state)
        net.run(100)
        check("ae2 storage: only the plain logs were used", has(log) == 13L && has(named) == 5L, ::state)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        net.target.clearContent()
        with(TestTanks) { fluids(net, node.above(2)) }
        for (i in parts.indices) level.removeBlock(node.above(i), false)
        net.clear()
    }

    private fun TestTanks.fluids(net: LiveNetwork, drive: BlockPos) {
        val level = net.level
        (level.getBlockEntity(drive) as DriveBlockEntity).internalInventory.setItemDirect(1, ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse("ae2:fluid_storage_cell_64k"))))
        val tank = place(level, net.targetPos)
        val source = IActionSource.empty()
        fun me() = level.getCapability(AECapabilities.ME_STORAGE, drive.below(), Direction.DOWN)!!
        fun has(fluid: Fluid) = me().extract(AEFluidKey.of(fluid), 100_000, Actionable.SIMULATE, source)
        fun state() = "water ${has(Fluids.WATER)} and ${tank.count(Fluids.WATER)}, lava ${has(Fluids.LAVA)} and ${tank.count(Fluids.LAVA)}"
        fun set(mode: TransferMode, amount: Int, rule: String) =
            net.node.setStack(Direction.UP, 0, TransferChecks.card(TransferSettings(mode, interval = 1, entries = listOf(FluidChecks.rule(rule, amount)), types = FluidChecks.ALL)))
        net.run(20)
        me().insert(AEFluidKey.of(Fluids.WATER), 20_000, Actionable.MODULATE, source)
        me().insert(AEFluidKey.of(Fluids.LAVA), 20_000, Actionable.MODULATE, source)
        net.run(20)
        set(TransferMode.STOCK, 3500, "\$fluid:minecraft:lava")
        net.run(40)
        check("ae2 storage: a card stocks a fluid from it", tank.count(Fluids.LAVA) == 3500 && has(Fluids.LAVA) == 16_500L && tank.count(Fluids.WATER) == 0, ::state)
        tank.put(1, Fluids.WATER, 1000)
        set(TransferMode.EXTRACT, 1, "\$fluid:*")
        check("ae2 storage: a card puts fluids into it", net.runUntil(60) { has(Fluids.LAVA) == 20_000L && has(Fluids.WATER) == 21_000L } &&
            tank.count(Fluids.LAVA) == 0 && tank.count(Fluids.WATER) == 0, ::state)
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
    }
}
