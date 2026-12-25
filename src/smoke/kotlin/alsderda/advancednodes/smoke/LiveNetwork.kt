package alsderda.advancednodes.smoke

import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.node.AdvancedNodeBlockEntity
import damien.nodeworks.block.entity.InstructionStorageBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.script.NetworkInventoryCache
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.crafting.CraftingInput
import net.minecraft.world.item.crafting.RecipeType
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.Blocks
import java.util.function.BooleanSupplier
import net.minecraft.world.level.block.ChestBlock
import net.minecraft.world.level.block.state.properties.ChestType

/**
 * A small working network for checks that need the game to run: a controller, a storage
 * barrel, a Crafting CPU, the recipe oak log to 4 oak planks, and an Advanced Node with a
 * barrel above it. In a row to the east of [origin].
 */
internal class LiveNetwork(private val server: MinecraftServer, val level: ServerLevel, val origin: BlockPos) {
    val storagePos: BlockPos = origin.east().above()
    val nodePos: BlockPos = origin.east(3)
    val targetPos: BlockPos = nodePos.above()
    val instructionsPos: BlockPos = origin.east(2)
    /** Free for a block under test, next to the controller. */
    val freePos: BlockPos = origin.west()

    val storage get() = level.getBlockEntity(storagePos) as Container
    val target get() = level.getBlockEntity(targetPos) as Container
    val node get() = level.getBlockEntity(nodePos) as AdvancedNodeBlockEntity

    fun build(cpu: Boolean = true) {
        keepLoaded(true)
        SmokeScenarios.place(level, origin, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
        SmokeScenarios.place(level, origin.east(), ModBlocks.NODE.defaultBlockState())
        SmokeScenarios.place(level, storagePos, Blocks.BARREL.defaultBlockState())
        SmokeScenarios.place(level, instructionsPos, ModBlocks.INSTRUCTION_STORAGE.defaultBlockState())
        SmokeScenarios.place(level, nodePos, AnBlocks.ADVANCED_NODE.defaultBlockState())
        SmokeScenarios.place(level, targetPos, Blocks.BARREL.defaultBlockState())
        SmokeScenarios.place(level, origin.east(5), ModBlocks.CRAFTING_STORAGE.defaultBlockState())
        if (cpu) placeCpu()
        (level.getBlockEntity(origin.east()) as NodeBlockEntity).setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))
        val set = ItemStack(ModItems.INSTRUCTION_SET)
        InstructionSet.setRecipe(set, listOf("minecraft:oak_log") + List(8) { "" }, "minecraft:oak_planks", outputCount = 4)
        (level.getBlockEntity(instructionsPos) as InstructionStorageBlockEntity).setItem(0, set)
        NodeConnectionHelper.propagateNetworkId(level, origin)
        waitForTicking()
    }

    /** Goes on with a network an earlier run built and left loaded. */
    fun resume() {
        keepLoaded(true)
        waitForTicking()
    }

    fun placeCpu() = SmokeScenarios.place(level, origin.east(4), ModBlocks.CRAFTING_CORE.defaultBlockState())

    fun reloadCpu() = reload(origin.east(4))

    /** As when the chunk of the block at [pos] unloads and loads again. */
    fun reload(pos: BlockPos) {
        val old = level.getBlockEntity(pos)!!
        val saved = old.saveWithFullMetadata(level.registryAccess())
        old.onChunkUnloaded()
        level.getChunkAt(pos).removeBlockEntity(pos)
        level.setBlockEntity(net.minecraft.world.level.block.entity.BlockEntity.loadStatic(pos, level.getBlockState(pos), saved, level.registryAccess())!!)
        NodeConnectionHelper.propagateNetworkId(level, origin)
    }

    private val secondNode = origin.east().south()

    /** A double chest as storage, with a Storage Card on both halves. */
    fun doubleChest() {
        val chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.EAST)
        level.removeBlock(storagePos, false)
        SmokeScenarios.place(level, secondNode, ModBlocks.NODE.defaultBlockState())
        SmokeScenarios.place(level, storagePos, chest.setValue(ChestBlock.TYPE, ChestType.LEFT))
        SmokeScenarios.place(level, secondNode.above(), chest.setValue(ChestBlock.TYPE, ChestType.RIGHT))
        (level.getBlockEntity(secondNode) as NodeBlockEntity).setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))
        NodeConnectionHelper.propagateNetworkId(level, origin)
        run(5)
    }

    /** Back to the one barrel. */
    fun singleBarrel() {
        for (at in listOf(secondNode.above(), storagePos)) {
            (level.getBlockEntity(at) as Container).clearContent()
            level.removeBlock(at, false)
        }
        level.removeBlock(secondNode, false)
        SmokeScenarios.place(level, storagePos, Blocks.BARREL.defaultBlockState())
        run(5)
    }

    /** Adds the recipes for rockets that fly for one and for two units of gunpowder, the same item with different
     *  data, and gives back both rockets. */
    fun rocketRecipes(slot: Int): List<ItemStack> {
        val instructions = level.getBlockEntity(instructionsPos) as InstructionStorageBlockEntity
        return listOf(1, 2).map { powder ->
            val grid = listOf(Items.PAPER) + List(powder) { Items.GUNPOWDER } + List(8 - powder) { Items.AIR }
            val input = CraftingInput.of(3, 3, grid.map(::ItemStack))
            val made = level.recipeAccess().getRecipeFor(RecipeType.CRAFTING, input, level).orElseThrow().value().assemble(input)
            val set = ItemStack(ModItems.INSTRUCTION_SET)
            InstructionSet.setRecipe(
                set, grid.map { if (it === Items.AIR) "" else BuiltInRegistries.ITEM.getKey(it).toString() },
                "minecraft:firework_rocket", outputCount = made.count, outputStack = made,
            )
            instructions.setItem(slot + powder - 1, set)
            made
        }
    }

    fun keepLoaded(on: Boolean) {
        val chunk = ChunkPos.containing(origin)
        for (dx in -1..1) for (dz in -1..1) level.setChunkForced(chunk.x + dx, chunk.z + dz, on)
    }

    fun clear() {
        for (x in -2..8) for (y in 1 downTo -1) level.removeBlock(origin.offset(x, y, 0), false)
        keepLoaded(false)
    }

    /** Runs the server until [done], at most [max] ticks. True when it got there. */
    fun runUntil(max: Int, done: () -> Boolean): Boolean {
        repeat(max) {
            if (done()) return true
            tick()
        }
        return done()
    }

    private fun tick() {
        // An empty server stops ticking after a minute.
        EMPTY_TICKS.setInt(server, 0)
        // All checks run in one tick, which the watchdog would stop after a minute.
        NEXT_TICK.setLong(server, net.minecraft.util.Util.getNanos())
        TICK.invoke(server, BooleanSupplier { true })
        TASKS.invoke(server)
        while (level.chunkSource.pollTask()) Unit
    }

    private fun ticking() = listOf(nodePos, freePos).all {
        level.getChunkAt(it).fullStatus.isOrAfter(net.minecraft.server.level.FullChunkStatus.ENTITY_TICKING) && level.areEntitiesLoaded(ChunkPos.pack(it))
    }

    /** Chunks start ticking in the background, some time after they are asked to. */
    private fun waitForTicking() {
        val until = System.nanoTime() + 20_000_000_000L
        while (!ticking() && System.nanoTime() < until) {
            tick()
            Thread.sleep(5)
        }
        SmokeScenarios.check("the chunk at $nodePos ticks", ticking())
    }

    /** Has the network notice what was just put into [storage], which takes it up to a second otherwise. */
    fun recount() = NetworkInventoryCache.getOrCreate(level, origin).readAllNow()

    fun run(ticks: Int) = runUntil(ticks) { false }

    companion object {
        /** The scenarios run before the server's own loop starts, so they tick it themselves. */
        private val TICK = MinecraftServer::class.java.getDeclaredMethod("tickServer", BooleanSupplier::class.java).apply { isAccessible = true }
        private val EMPTY_TICKS = MinecraftServer::class.java.getDeclaredField("emptyTicks").apply { isAccessible = true }
        private val NEXT_TICK = MinecraftServer::class.java.getDeclaredField("nextTickTimeNanos").apply { isAccessible = true }
        private val TASKS = net.minecraft.util.thread.BlockableEventLoop::class.java.getDeclaredMethod("runAllTasks").apply { isAccessible = true }

        fun Container.count(item: Item) = countItem(item)
        val LOG: Item = Items.OAK_LOG
        val PLANKS: Item = Items.OAK_PLANKS
    }
}
