package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.CraftMode
import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.smoke.LiveNetwork.Companion.LOG
import alsderda.advancednodes.smoke.LiveNetwork.Companion.PLANKS
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.stock.StockGroup
import alsderda.advancednodes.stock.StockManagerBlockEntity
import alsderda.advancednodes.stock.StockSettings
import damien.nodeworks.block.entity.CraftRequesterBlockEntity
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.StorageMeterBlockEntity
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.TransferCard
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB

/** Blocks and cards that keep ordering a craft whose result has nowhere to go. */
internal object FullStorageChecks {
    private const val WANTED = 8

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build()
        val stores = level.getBlockEntity(origin.east()) as NodeBlockEntity
        val cpu = level.getBlockEntity(origin.east(4)) as CraftingCoreBlockEntity
        // The dropped items land next to the CPU instead of leaving the loaded chunks.
        for (x in 2..6) for (z in -2..2) level.setBlockAndUpdate(origin.offset(x, -3, z), Blocks.STONE.defaultBlockState())

        fun card(craft: CraftMode, channel: ChannelFilter) = net.node.setStack(Direction.UP, 0, TransferChecks.card(
            TransferSettings(TransferMode.STOCK, craft, interval = 5, entries = listOf(TransferSettings.Entry(ItemStackTemplate(PLANKS), WANTED))),
        ).also { TransferCard.setChannelFilter(it, channel) })
        val orderers = listOf<Pair<String, (ChannelFilter) -> Unit>>(
            "a Storage Meter" to { channel ->
                SmokeScenarios.place(level, net.freePos, ModBlocks.STORAGE_METER.defaultBlockState())
                (level.getBlockEntity(net.freePos) as StorageMeterBlockEntity).let { it.target = ItemStack(PLANKS); it.threshold = WANTED; it.channel = channel }
            },
            "a Craft Requester" to { channel ->
                SmokeScenarios.place(level, net.freePos, ModBlocks.CRAFT_REQUESTER.defaultBlockState())
                (level.getBlockEntity(net.freePos) as CraftRequesterBlockEntity).let { it.target = ItemStack(PLANKS); it.batchSize = WANTED; it.outputChannel = channel }
                level.setBlockAndUpdate(net.freePos.above(), Blocks.REDSTONE_BLOCK.defaultBlockState())
            },
            "a Stock Manager" to { channel ->
                SmokeScenarios.place(level, net.freePos, AnBlocks.STOCK_MANAGER.defaultBlockState())
                (level.getBlockEntity(net.freePos) as StockManagerBlockEntity)
                    .change(StockSettings(listOf(StockGroup(1, "Wood", stock = WANTED, batch = WANTED, items = listOf(CraftTarget.of(ItemStack(PLANKS))!!))), channel = channel))
            },
            "a Transfer Card that crafts what is missing" to { channel -> card(CraftMode.MISSING, channel) },
            "a Transfer Card that crafts everything" to { channel -> card(CraftMode.ALWAYS, channel) },
        )
        val around = AABB(origin.offset(-4, -4, -6).center, origin.offset(10, 6, 6).center)
        fun dropped() = level.getEntitiesOfClass(ItemEntity::class.java, around).filter { it.item.`is`(PLANKS) }
        fun state() = "${net.storage.count(LOG)} logs and ${net.storage.count(PLANKS)} planks in storage, ${net.target.count(PLANKS)} in the target, ${dropped().sumOf { it.item.count }} dropped"
        val red = ChannelFilter.Color(DyeColor.RED)
        for ((name, place) in orderers) for ((where, channel, storageCard) in listOf(
            Triple("full storage", ChannelFilter.All, ItemStack(ModItems.STORAGE_CARD)),
            Triple("storage whose rules keep it out", ChannelFilter.All, FluidChecks.storageCard("minecraft:oak_log")),
            Triple("a channel without storage", red, ItemStack(ModItems.STORAGE_CARD)),
            Triple("a channel whose storage keeps it out", red, FluidChecks.storageCard("minecraft:oak_log").also { CardChannel.set(it, DyeColor.RED) }),
        )) {
            net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
            level.removeBlock(net.freePos, false)
            level.removeBlock(net.freePos.above(), false)
            net.runUntil(2000) { cpu.scheduler.isIdle }
            dropped().forEach { it.discard() }
            net.target.clearContent()
            stores.setStack(Direction.UP, 0, storageCard)
            val full = where == "full storage"
            for (slot in 0 until net.storage.containerSize) net.storage.setItem(slot, if (full) ItemStack(Items.STICK, 64) else ItemStack.EMPTY)
            net.storage.setItem(0, ItemStack(LOG, 64))
            net.run(25)
            place(channel)
            NodeConnectionHelper.propagateNetworkId(level, origin)
            // The first craft into full storage can't know yet.
            if (full) net.runUntil(3000) { dropped().isNotEmpty() }
            net.run(1000)
            check("$name with $where drops no more than one craft", net.storage.count(LOG) >= (if (full) 62 else 64) && dropped().sumOf { it.item.count } <= (if (full) WANTED else 0), ::state)
            if (!full) continue
            val logs = net.storage.count(LOG)
            val lost = dropped().sumOf { it.item.count }
            net.storage.setItem(1, ItemStack.EMPTY)
            check("$name goes on once there is room", net.runUntil(3000) { net.storage.count(PLANKS) + net.target.count(PLANKS) >= WANTED }, ::state)
            net.run(100)
            check("$name then drops nothing", dropped().sumOf { it.item.count } == lost && net.storage.count(LOG) < logs, ::state)
        }
        level.removeBlock(net.freePos.above(), false)
        for (x in 2..6) for (z in -2..2) level.removeBlock(origin.offset(x, -3, z), false)
        dropped().forEach { it.discard() }
        stores.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))
        net.clear()
    }
}
