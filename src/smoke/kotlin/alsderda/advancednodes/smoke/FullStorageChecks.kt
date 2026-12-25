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
import damien.nodeworks.block.entity.InstructionStorageBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.StorageMeterBlockEntity
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.InstructionSet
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
        for (x in -2..6) for (z in -3..2) level.setBlockAndUpdate(origin.offset(x, -3, z), Blocks.STONE.defaultBlockState())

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
        fun fill(logs: Int, planks: Int) {
            for (slot in 0 until net.storage.containerSize) net.storage.setItem(slot, ItemStack(Items.STICK, 64))
            net.storage.setItem(0, ItemStack(LOG, logs))
            if (planks > 0) net.storage.setItem(1, ItemStack(PLANKS, planks))
        }
        fun lost() = dropped().sumOf { it.item.count }
        stores.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))
        for ((name, place) in orderers.subList(1, 3)) {
            net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
            level.removeBlock(net.freePos, false)
            level.removeBlock(net.freePos.above(), false)
            net.runUntil(2000) { cpu.scheduler.isIdle }
            dropped().forEach { it.discard() }
            fill(logs = 64, planks = 64)
            net.run(25)
            place(ChannelFilter.All)
            (level.getBlockEntity(net.freePos) as? StockManagerBlockEntity)
                ?.change(StockSettings(listOf(StockGroup(1, "Wood", stock = 1000, batch = WANTED, items = listOf(CraftTarget.of(ItemStack(PLANKS))!!)))))
            NodeConnectionHelper.propagateNetworkId(level, origin)
            // It may remember that it didn't fit before.
            net.runUntil(1500) { lost() > 0 }
            val before = lost()
            var refilled = 0
            repeat(5) {
                net.storage.setItem(1, ItemStack(PLANKS, 64 - WANTED))
                if (net.runUntil(3000) { net.storage.count(PLANKS) == 64 }) refilled++
                net.run(300)
            }
            check("$name keeps filling the room others make and drops nothing more", refilled == 5 && before <= WANTED && lost() == before) { "$refilled refills, $before dropped before, ${state()}" }

            // Two logs in a slot of their own, which are just what the next craft takes.
            fill(logs = 2, planks = 0)
            check("$name crafts what fits once its ingredients are gone", net.runUntil(3000) { net.storage.count(PLANKS) == WANTED } && lost() == before, ::state)
        }

        // Only a part of the order fits: 16 logs leave a slot for 64 planks.
        level.removeBlock(net.freePos, false)
        level.removeBlock(net.freePos.above(), false)
        net.runUntil(2000) { cpu.scheduler.isIdle }
        dropped().forEach { it.discard() }
        fill(logs = 64, planks = 0)
        SmokeScenarios.place(level, net.freePos, ModBlocks.STORAGE_METER.defaultBlockState())
        val meter = (level.getBlockEntity(net.freePos) as StorageMeterBlockEntity).also { it.target = ItemStack(PLANKS); it.threshold = WANTED }
        NodeConnectionHelper.propagateNetworkId(level, origin)
        net.run(1500)
        val lostBefore = lost()
        fill(logs = 16, planks = 0)
        net.storage.setItem(1, ItemStack(LOG, 48))
        meter.threshold = 128
        check("an order that only fits in parts goes on", net.runUntil(6000) { net.storage.count(PLANKS) >= 64 } && lost() == lostBefore, ::state)
        level.removeBlock(net.freePos, false)

        // The data of what this recipe makes is only known once it is made.
        net.runUntil(6000) { cpu.scheduler.isIdle }
        dropped().forEach { it.discard() }
        val sets = level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity
        fun recipe(any: Boolean) = sets.setItem(0, ItemStack(ModItems.INSTRUCTION_SET).also {
            InstructionSet.setRecipe(it, listOf("minecraft:oak_log") + List(8) { "" }, "minecraft:oak_planks", outputCount = 4, metadataAny = any)
        })
        recipe(any = true)
        fill(logs = 64, planks = 0)
        net.run(25)
        orderers.first().second(ChannelFilter.All)
        NodeConnectionHelper.propagateNetworkId(level, origin)
        net.run(3000)
        check("a recipe that takes any data drops no more than one craft", net.storage.count(LOG) >= 62, ::state)
        recipe(any = false)

        // Two at once, each with a CPU to itself.
        level.removeBlock(net.freePos, false)
        level.removeBlock(net.freePos.above(), false)
        net.runUntil(2000) { cpu.scheduler.isIdle }
        dropped().forEach { it.discard() }
        val secondCpu = origin.north()
        SmokeScenarios.place(level, secondCpu.north(), ModBlocks.CRAFTING_STORAGE.defaultBlockState())
        SmokeScenarios.place(level, secondCpu, ModBlocks.CRAFTING_CORE.defaultBlockState())
        fill(logs = 64, planks = 64)
        // Not in front of a meter's screen, it doesn't connect there.
        val meters = listOf(net.freePos, origin.above())
        for (pos in meters) {
            SmokeScenarios.place(level, pos, ModBlocks.STORAGE_METER.defaultBlockState())
            (level.getBlockEntity(pos) as StorageMeterBlockEntity).let { it.target = ItemStack(PLANKS); it.threshold = 100 }
        }
        NodeConnectionHelper.propagateNetworkId(level, origin)
        // The first craft of a new meter may drop, it can't know yet.
        net.runUntil(10_000) { lost() > 0 }
        net.run(1000)
        // Counted in logs, what dropped despawns in between.
        val logs = net.storage.count(LOG)
        var refilled = 0
        repeat(5) {
            net.storage.setItem(1, ItemStack(PLANKS, 64 - WANTED))
            if (net.runUntil(3000) { net.storage.count(PLANKS) == 64 }) refilled++
            net.run(300)
        }
        check("two Storage Meters don't both count on the same room", refilled == 5 && net.storage.count(LOG) == logs - 5 * WANTED / 4) { "$refilled refills, $logs logs before, ${state()}" }
        for (pos in meters + listOf(secondCpu, secondCpu.north())) level.removeBlock(pos, false)

        level.removeBlock(net.freePos.above(), false)
        for (x in -2..6) for (z in -3..2) level.removeBlock(origin.offset(x, -3, z), false)
        dropped().forEach { it.discard() }
        stores.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))
        net.clear()
    }
}
