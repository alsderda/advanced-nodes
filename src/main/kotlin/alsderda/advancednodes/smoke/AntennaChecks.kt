package alsderda.advancednodes.smoke

import alsderda.advancednodes.antenna.AdvancedAntenna
import alsderda.advancednodes.antenna.AdvancedAntennaMenu
import alsderda.advancednodes.antenna.AntennaLinks
import alsderda.advancednodes.item.AdvancedUpgradeItem
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.AntennaSegmentBlock
import damien.nodeworks.block.entity.BroadcastAntennaBlockEntity
import damien.nodeworks.item.LinkCrystalItem
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.BlockHitResult
import net.neoforged.neoforge.common.util.FakePlayerFactory

/** The Advanced Broadcast Antenna as a block. What it offers AE2 is in [Ae2AntennaChecks]. */
internal object AntennaChecks {

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build()
        val pos = net.freePos
        val player = FakePlayerFactory.getMinecraft(level)
        player.inventory.clearContent()
        player.setPos(pos.x + 0.5, pos.y + 1.0, pos.z + 2.5)

        placeAntenna(level, pos, ModBlocks.BROADCAST_ANTENNA)
        val old = antenna(level, pos)
        old.setItem(1, ItemStack(ModItems.DIMENSION_RANGE_UPGRADE))
        old.setItem(0, ItemStack(ModItems.LINK_CRYSTAL))
        val frequency = old.frequencyId
        val crystal = old.getItem(0).copy()
        check("the crystal is paired before the upgrade", LinkCrystalItem.isEncoded(crystal))

        // The kit works on any part of the antenna.
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack(AnItems.ADVANCED_UPGRADE, 2))
        val top = pos.above(4)
        (AnItems.ADVANCED_UPGRADE as AdvancedUpgradeItem).useOn(UseOnContext(player, InteractionHand.MAIN_HAND, BlockHitResult(top.center, Direction.UP, top, false)))
        val upgraded = antenna(level, pos)
        check("a kit upgrades a placed antenna", upgraded.type === AnBlockEntities.ADVANCED_BROADCAST_ANTENNA &&
            AdvancedAntenna.isAdvanced(upgraded) && player.mainHandItem.count == 1)
        check("the upgraded antenna still stands", standing(level, pos))
        check("it keeps its frequency, crystal and upgrade", upgraded.frequencyId == frequency &&
            ItemStack.matches(upgraded.getItem(0), crystal) && upgraded.getItem(1).item === ModItems.DIMENSION_RANGE_UPGRADE)
        val picked = level.getBlockState(top).getCloneItemStack(top, level, false, player)
        check("picking an upper part gives the advanced antenna", picked.item === AnBlocks.ADVANCED_BROADCAST_ANTENNA.asItem()) { picked }
        check("it finds the network beside it", AdvancedAntenna.network(upgraded) != null)

        val menu = AdvancedAntennaMenu.createServer(91, player.inventory, upgraded)
        player.inventory.setItem(9, ItemStack(Items.STICK))
        val held = upgraded.removeItem(0, 1)
        menu.quickMoveStack(player, AdvancedAntennaMenu.UPGRADE + 1)
        check("the crystal slot refuses what can't be linked", upgraded.getItem(0).isEmpty && player.inventory.getItem(9).count == 1)
        player.inventory.setItem(9, held)
        menu.quickMoveStack(player, AdvancedAntennaMenu.UPGRADE + 1)
        check("the crystal slot still takes a crystal", LinkCrystalItem.isEncoded(upgraded.getItem(0)))
        upgraded.setItem(0, ItemStack.EMPTY)
        check("the menu knows of the network", menu.hasNetwork)
        menu.quickMoveStack(player, AdvancedAntennaMenu.UPGRADE)
        check("the range upgrade can be taken out", upgraded.getItem(1).isEmpty)

        range(server, player, upgraded)

        if (AntennaLinks.available) Ae2AntennaChecks.run(net, player, upgraded)

        level.destroyBlock(pos.above(2), true)
        check("breaking a part takes the whole antenna", (0..4).all { level.getBlockState(pos.above(it)).isAir })
        player.inventory.clearContent()
        net.clear()
    }

    private fun range(server: MinecraftServer, player: ServerPlayer, antenna: BroadcastAntennaBlockEntity) {
        val at = antenna.blockPos.center
        val home = player.position()
        fun reachesAt(distance: Double): Boolean {
            player.setPos(at.x + distance, at.y, at.z)
            return AdvancedAntenna.reaches(antenna, player)
        }
        check("without an upgrade it reaches 128 blocks", reachesAt(127.0) && !reachesAt(129.0))
        antenna.setItem(1, ItemStack(ModItems.DIMENSION_RANGE_UPGRADE))
        val nether = FakePlayerFactory.getMinecraft(server.getLevel(Level.NETHER)!!)
        check("the dimension upgrade reaches everywhere in it", reachesAt(100_000.0) && !AdvancedAntenna.reaches(antenna, nether))
        antenna.setItem(1, ItemStack(ModItems.MULTI_DIMENSION_RANGE_UPGRADE))
        check("the multi-dimension upgrade reaches other dimensions", AdvancedAntenna.reaches(antenna, nether))
        antenna.setItem(1, ItemStack.EMPTY)
        player.setPos(home)
    }

    /** Kept for the reload, with an upgrade in it. */
    fun leave(level: ServerLevel, pos: BlockPos) {
        placeAntenna(level, pos, AnBlocks.ADVANCED_BROADCAST_ANTENNA)
        antenna(level, pos).setItem(1, ItemStack(ModItems.MULTI_DIMENSION_RANGE_UPGRADE))
        check("a placed advanced antenna stands", standing(level, pos))
    }

    fun reloaded(level: ServerLevel, pos: BlockPos) {
        val antenna = level.getBlockEntity(pos) as? BroadcastAntennaBlockEntity
        check("reload: the antenna stays Advanced with its upgrade", antenna?.type === AnBlockEntities.ADVANCED_BROADCAST_ANTENNA &&
            antenna!!.allowsCrossDimension && standing(level, pos))
    }

    private fun antenna(level: ServerLevel, pos: BlockPos) = level.getBlockEntity(pos) as BroadcastAntennaBlockEntity

    private fun placeAntenna(level: ServerLevel, pos: BlockPos, block: Block) {
        SmokeScenarios.place(level, pos, block.defaultBlockState())
        block.setPlacedBy(level, pos, level.getBlockState(pos), null, ItemStack(block))
    }

    private fun standing(level: ServerLevel, pos: BlockPos) = (1..4).all { level.getBlockState(pos.above(it)).block is AntennaSegmentBlock }
}
