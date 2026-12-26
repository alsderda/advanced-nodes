package alsderda.advancednodes.smoke

import alsderda.advancednodes.AnHooks
import alsderda.advancednodes.meter.AdvancedMeter
import alsderda.advancednodes.meter.MeterOpenData
import alsderda.advancednodes.meter.MeterSettings
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.smoke.LiveNetwork.Companion.PLANKS
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.upgrade.BlockUpgrade
import alsderda.advancednodes.upgrade.UpgradeTarget
import damien.nodeworks.block.StorageMeterBlock
import damien.nodeworks.block.entity.StorageMeterBlockEntity
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.registry.ModBlocks
import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.BlockHitResult
import net.neoforged.neoforge.common.util.FakePlayerFactory

/** The Advanced Storage Meter in a running network, for items and for fluids. */
internal object MeterChecks {
    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build()
        val pos = net.freePos
        fun entity() = level.getBlockEntity(pos) as StorageMeterBlockEntity
        fun meter() = AdvancedMeter.of(entity())!!
        fun signal() = level.getSignal(pos, Direction.UP)
        fun state() = "${entity().displayCount} of ${entity().threshold}, signal ${signal()}, ${entity().target} ${meter().fluid}, job ${entity().hasActiveJob}, ${entity().errorLines}"

        SmokeScenarios.place(level, pos, ModBlocks.STORAGE_METER.defaultBlockState().setValue(StorageMeterBlock.FACING, Direction.WEST))
        entity().target = ItemStack(PLANKS)
        entity().threshold = 6
        check("an ordinary meter has no Advanced state", AdvancedMeter.of(entity()) == null)
        check("storage meter upgrade", BlockUpgrade.upgrade(level, pos) == BlockUpgrade.Result.Upgraded(UpgradeTarget.STORAGE_METER))
        check("storage meter upgrade keeps its settings", entity().type === AnBlockEntities.ADVANCED_STORAGE_METER && entity().target.`is`(PLANKS) && entity().threshold == 6 &&
            level.getBlockState(pos).getValue(StorageMeterBlock.FACING) == Direction.WEST, ::state)
        net.storage.setItem(0, ItemStack(LiveNetwork.LOG, 4))
        check("it still crafts items", net.runUntil(6000) { net.storage.count(PLANKS) >= 8 && !entity().hasActiveJob && signal() == 0 }, ::state)

        // The count a meter was saved with can be from long ago.
        entity().autocraftEnabled = false
        entity().threshold = 40
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(PLANKS, 20))
        check("it waits with crafting off", net.runUntil(100) { entity().displayCount == 20L && signal() == 15 }, ::state)
        entity().autocraftEnabled = true
        net.storage.setItem(0, ItemStack(LiveNetwork.LOG, 32))
        net.recount()
        net.reload(pos)
        check("a loaded meter counts before it crafts", net.runUntil(6000) { net.storage.count(PLANKS) > 0 && !entity().hasActiveJob } && net.storage.count(PLANKS) == 40) {
            "${net.storage.count(PLANKS)} planks, ${state()}"
        }

        // From here on a tank is the storage.
        net.storage.clearContent()
        val tank = TestTanks.place(level, net.storagePos)
        with(TestTanks) {
            tank.put(0, Fluids.WATER, 2500)
            tank.put(1, Fluids.LAVA, 9000)
            meter().settings = meter().settings.of(ItemStack(Items.WATER_BUCKET)).copy(threshold = 3)
            net.run(80)
            check("a bucket counts buckets", entity().displayCount == 0L && signal() == 15, ::state)

            meter().settings = meter().settings.counterpart()!!
            check("its fluid takes over the amount", meter().fluid == "minecraft:water" && entity().target.isEmpty && entity().threshold == 3000 && entity().errorLines.isEmpty(), ::state)
            net.run(80)
            check("a fluid is counted in mB and gives a signal while it is low", entity().displayCount == 2500L && signal() == 15, ::state)
            check("a fluid without a recipe isn't crafted, and the meter says so", !entity().hasActiveJob && entity().errorLines.isNotEmpty(), ::state)
            // Crafting off, a craft that fails would have the chunk saved as well.
            meter().settings = meter().settings.copy(autocraft = false)
            val chunk = level.getChunkAt(pos)
            chunk.tryMarkSaved()
            tank.put(0, Fluids.WATER, 2600)
            check("a new count doesn't have its chunk saved", net.runUntil(80) { entity().displayCount == 2600L } && !chunk.isUnsaved, ::state)
            tank.put(0, Fluids.WATER, 3000)
            check("the signal stops once there is enough", net.runUntil(80) { signal() == 0 } && entity().displayCount == 3000L, ::state)
            chunk.tryMarkSaved()
            tank.put(0, Fluids.WATER, 100)
            check("a signal that starts is saved", net.runUntil(80) { signal() == 15 } && chunk.isUnsaved, ::state)
            tank.put(0, Fluids.WATER, 3000)
            net.runUntil(80) { signal() == 0 }
            meter().settings = meter().settings.copy(autocraft = true)

            meter().settings = meter().settings.copy(channel = ChannelFilter.Color(DyeColor.RED).toNbtInt())
            check("another channel's fluid doesn't count", net.runUntil(80) { signal() == 15 } && entity().displayCount == 0L, ::state)
            meter().settings = meter().settings.copy(channel = ChannelFilter.All.toNbtInt())
            check("and with no channel all does", net.runUntil(80) { signal() == 0 } && entity().displayCount == 3000L, ::state)

            net.reload(pos)
            check("the fluid survives a reload", meter().fluid == "minecraft:water" && entity().threshold == 3000, ::state)
            net.run(80)
            check("and is still counted", entity().displayCount == 3000L && signal() == 0, ::state)
        }

        val player = FakePlayerFactory.getMinecraft(level)
        val hit = BlockHitResult(pos.center, Direction.UP, pos, false)
        fun use(stack: ItemStack) = level.getBlockState(pos).useItemOn(stack, level, player, InteractionHand.MAIN_HAND, hit)
        check("using the fluid's bucket on it goes on to its screen", use(ItemStack(Items.WATER_BUCKET)) == InteractionResult.TRY_WITH_EMPTY_HAND && meter().fluid == "minecraft:water", ::state)

        AnHooks.diagnosticMeter(entity())
        val lines = listOf("Target: (none)", "Stored: 3000", "Threshold: 3000", "Autocraft: on", "Below threshold: no").map(AnHooks::diagnosticDetail)
        AnHooks.diagnosticReset()
        check("the Diagnostic Tool names the fluid", lines.drop(1) == listOf("Stored: 3000 mB", "Threshold: 3000 mB", "Autocraft: on", "Below threshold: no") &&
            lines[0] != "Target: (none)") { lines }

        use(ItemStack(Items.COAL, 5))
        check("using an item on it watches that, in items", meter().fluid == null && entity().target.`is`(Items.COAL) && entity().threshold == 3, ::state)

        settings(level, meter())
        level.removeBlock(pos, false)
        net.clear()
    }

    private fun settings(level: ServerLevel, meter: AdvancedMeter) {
        val fluid = MeterSettings(ItemStack.EMPTY, "minecraft:lava", 64_000, 3, false)
        val buf = RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess())
        val pos = BlockPos(1, 2, 3)
        MeterOpenData.STREAM_CODEC.encode(buf, MeterOpenData(pos, fluid))
        check("the settings survive sending", MeterOpenData.STREAM_CODEC.decode(buf).let { it.pos == pos && it.settings.fluid == "minecraft:lava" && it.settings.copy(item = fluid.item) == fluid })
        check("a fluid without a bucket has no counterpart", fluid.copy(fluid = null, item = ItemStack(Items.COD_BUCKET)).counterpart() == null &&
            fluid.copy(fluid = null).counterpart() == null)
        meter.settings = MeterSettings(ItemStack(Items.COAL, 64), "minecraft:empty", Int.MAX_VALUE, -1, true)
        check("made-up settings are brought into range", meter.entity.target.count == 1 && meter.fluid == null && meter.entity.threshold == MeterSettings.MAX_ITEMS) { meter.settings }
        meter.settings = MeterSettings(ItemStack(Items.COAL), "minecraft:lava", -5, -1, true)
        check("a fluid wins over an item", meter.entity.target.isEmpty && meter.fluid == "minecraft:lava" && meter.entity.threshold == 0) { meter.settings }
        meter.settings = meter.settings.of(ItemStack.EMPTY)
        check("the target can be cleared", meter.entity.target.isEmpty && meter.fluid == null) { meter.settings }
    }
}
