package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.CraftMode
import alsderda.advancednodes.card.CraftingCardSettings
import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.smoke.LiveNetwork.Companion.LOG
import alsderda.advancednodes.smoke.LiveNetwork.Companion.PLANKS
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.smoke.TestTanks.count
import alsderda.advancednodes.smoke.TestTanks.put
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.card.StorageCard
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkRateLimits
import damien.nodeworks.script.NetworkStorageHelper
import damien.nodeworks.script.RecipeIngredient
import damien.nodeworks.script.ScriptEngine
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.material.Fluid
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import org.slf4j.LoggerFactory
import kotlin.random.Random

/**
 * Random networks, for what nobody thought of checking. Every round builds one from its own seed and says what is wrong
 * with it, if anything. The smoke server always runs the same ones, see docs/DEVELOPMENT.md for new ones.
 */
internal object RandomChecks {
    private val logger = LoggerFactory.getLogger("advanced_nodes-smoke")
    private val seconds: Int? = Integer.getInteger("advanced_nodes.random")
    private val seed: Int? = Integer.getInteger("advanced_nodes.seed")

    /** Whether only these were asked for. */
    val alone get() = seconds != null || seed != null

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        BreakingCrafts(server, level, origin).let { rounds("crafts lose nothing while things break", 1000, it::round); it.end() }
        FluidCounts(server, level, origin.offset(0, 0, 16)).let { rounds("fluids are counted right", 1000, it::round); it.end() }
        RandomMoves(server, level, origin.offset(0, 0, 32)).let { rounds("cards move all they can", 500, it::round); it.end() }
        RandomTerminal(server, level, origin.offset(0, 0, 48)).let { rounds("players lose nothing at a terminal", 300, it::round); it.end() }
    }

    private fun rounds(what: String, usual: Int, round: (Random) -> String?) {
        val from = seed ?: if (seconds != null) (System.nanoTime() ushr 10).toInt() and 0xFFFFFF else 1
        val until = System.nanoTime() + (seconds ?: 0) * 250_000_000L
        val failures = ArrayList<String>()
        var done = 0
        while (if (seed == null && seconds != null) System.nanoTime() < until else done < (if (seed != null) 1 else usual)) {
            val seed = from + done++
            val problem = try {
                round(Random(seed))
            } catch (e: Exception) {
                logger.error("Seed {} threw", seed, e)
                e.toString()
            } ?: continue
            failures += "seed $seed: $problem"
            if (failures.size == MAX_FAILURES) break
        }
        check("$what, in $done random networks from seed $from", failures.isEmpty()) { failures.joinToString("\n") }
    }

    private const val MAX_FAILURES = 5

    private val COLORS = listOf(DyeColor.WHITE, DyeColor.RED, DyeColor.BLUE)
    private val FLUIDS: List<Fluid> = listOf(Fluids.WATER, Fluids.LAVA)

    private fun Container.fill(random: Random, stack: () -> ItemStack) {
        val full = random.nextInt(4) == 0
        for (slot in 0 until containerSize) if (full || random.nextInt(4) == 0) setItem(slot, stack())
    }

    /** Scripts and cards that craft while the CPU breaks, reloads or is told to stop and Storage Cards come and go. */
    private class BreakingCrafts(server: MinecraftServer, private val level: ServerLevel, origin: BlockPos) {
        private val net = LiveNetwork(server, level, origin).also { it.build() }
        private val stores = level.getBlockEntity(origin.east()) as NodeBlockEntity
        private val storeSides = listOf(Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH)
        private val targetSides = listOf(Direction.UP, Direction.DOWN, Direction.NORTH)
        private val storePlaces = storeSides.map { origin.east().relative(it) }
        private val places = storePlaces + targetSides.map { net.nodePos.relative(it) }
        private val machine = net.nodePos.south()
        private val sets = origin.south()
        private val cpuPos = origin.east(4)
        private val cpu get() = level.getBlockEntity(cpuPos) as CraftingCoreBlockEntity
        private val area = AABB(origin.offset(-6, -4, -6).center, origin.offset(12, 8, 6).center)
        private val recipes: List<String>

        /** What the machine made and used up, on top of what there was. */
        private val changed = HashMap<Any, Long>()

        init {
            level.setBlockAndUpdate(sets, AnBlocks.ADVANCED_PROCESSING_STORAGE.defaultBlockState())
            NodeConnectionHelper.propagateNetworkId(level, origin)
            fun item(item: Item, count: Int) = RecipeIngredient(ItemStack(item), count)
            fun fluid(fluid: Fluid, amount: Int) = RecipeIngredient.of(FluidRules.resource(fluid), amount)
            recipes = listOf(
                listOf(item(Items.COBBLESTONE, 2)) to item(Items.DIRT, 1),
                listOf(fluid(Fluids.WATER, 500), item(Items.DIRT, 1)) to item(Items.ENDER_PEARL, 1),
                listOf(item(Items.ENDER_PEARL, 1)) to fluid(Fluids.LAVA, 1000),
            ).mapIndexed { slot, (inputs, output) ->
                val set = ItemStack(AnItems.ADVANCED_PROCESSING_SET)
                ProcessingSet.setRecipe(set, "", inputs, listOf(output), 0, registryAccess = level.registryAccess())
                (level.getBlockEntity(sets) as Container).setItem(slot, set)
                ProcessingSet.computeRecipeId(set, level.registryAccess())
            }
        }

        fun round(random: Random): String? {
            build(random)
            net.run(2)
            net.recount()
            val before = contents()
            changed.clear()
            val log = ArrayList<String>()
            order(random, log)
            val engine = ScriptEngine(level, net.nodePos, net.nodePos) { _, _ -> }
            NetworkRateLimits.clearAll()
            engine.start(mapOf("main" to script(random).also { log += it }.joinToString("\n")))
            repeat(random.nextInt(5, 60)) {
                disturb(random, log)
                engine.tick(PlatformServices.modState.tickCount)
                tick()
            }
            engine.stop()
            for (side in targetSides) net.node.setStack(side, 1, ItemStack.EMPTY)
            if (!net.runUntil(4000) { work(); cpu.scheduler.isIdle && !cpu.isCrafting }) return "the CPU never got done\n${log.joinToString("\n")}"
            net.run(2)
            val after = contents()
            val expected = (before.keys + changed.keys).associateWith { (before[it] ?: 0L) + (changed[it] ?: 0L) }
            val off = (after.keys + expected.keys).filter { (after[it] ?: 0L) != (expected[it] ?: 0L) }
            if (off.isEmpty()) return null
            return off.joinToString { "$it ${expected[it]} -> ${after[it]}" } + "\n" + log.joinToString("\n")
        }

        fun end() {
            clear()
            level.removeBlock(machine, false)
            (level.getBlockEntity(sets) as Container).clearContent()
            level.removeBlock(sets, false)
            for (place in places) level.removeBlock(place, false)
            net.clear()
        }

        private fun clear() {
            cpu.clearBuffer()
            for (side in Direction.entries) for (slot in 0 until NodeBlockEntity.SLOTS_PER_SIDE) {
                stores.setStack(side, slot, ItemStack.EMPTY)
                net.node.setStack(side, slot, ItemStack.EMPTY)
            }
            for (place in places + machine) {
                (level.getBlockEntity(place) as? Container)?.clearContent()
                level.removeBlock(place, false)
            }
            dropped().forEach { it.discard() }
        }

        private fun build(random: Random) {
            clear()
            TestTanks.set(machine, TestTanks.Tank())
            level.setBlockAndUpdate(machine, TestTanks.MACHINE.defaultBlockState())
            for ((i, place) in places.withIndex()) {
                // There is always a tank with room, fluid without any is lost with its CPU.
                val block = if (i == 0) Blocks.SPONGE else listOf(Blocks.BARREL, Blocks.BARREL, Blocks.BARREL, Blocks.BARREL, Blocks.CHEST, Blocks.CHEST, TestTanks.MACHINE).random(random)
                if (block === Blocks.SPONGE || block === TestTanks.MACHINE) TestTanks.set(place, TestTanks.Tank().also {
                    for ((slot, fluid) in FLUIDS.withIndex()) it.put(slot, fluid, random.nextInt(3000))
                })
                level.setBlockAndUpdate(place, block.defaultBlockState())
                (level.getBlockEntity(place) as? Container)?.fill(random) {
                    val stack = ItemStack(listOf(LOG, PLANKS, Items.COBBLESTONE, Items.DIRT, Items.ENDER_PEARL, Items.WOODEN_SWORD).random(random))
                    stack.count = random.nextInt(1, stack.maxStackSize + 1)
                    if (stack.item === Items.COBBLESTONE && random.nextBoolean()) stack.set(DataComponents.CUSTOM_NAME, Component.literal("named"))
                    stack
                }
            }
            for (side in storeSides) for (slot in 0..random.nextInt(2)) stores.setStack(side, slot, storageCard(random, "store ${side.serializedName}"))
            for ((i, side) in targetSides.withIndex()) {
                net.node.setStack(side, 0, ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("target $i")) })
            }
            net.node.setStack(Direction.SOUTH, 0, ItemStack(AnItems.CRAFTING_CARD).also { CraftingCardSettings.set(it, CraftingCardSettings(recipes)) })
        }

        private fun storageCard(random: Random, name: String) = ItemStack(ModItems.STORAGE_CARD).also {
            it.set(DataComponents.CUSTOM_NAME, Component.literal(name))
            if (random.nextBoolean()) {
                StorageCard.setFilterRules(it, List(random.nextInt(1, 3)) { FILTERS.random(random) })
                if (random.nextBoolean()) StorageCard.setFilterMode(it, StorageCard.Companion.FilterMode.DENY)
            }
            CardChannel.set(it, COLORS.random(random))
            StorageCard.setPriority(it, random.nextInt(3))
        }

        /** Advanced Transfer Cards that craft what they bring. */
        private fun order(random: Random, log: MutableList<String>) {
            for (side in targetSides) if (random.nextBoolean()) {
                val settings = TransferSettings(
                    TransferMode.STOCK, listOf(CraftMode.MISSING, CraftMode.ALWAYS).random(random), interval = random.nextInt(1, 6),
                    entries = listOf(TransferSettings.Entry(ItemStackTemplate(listOf(PLANKS, Items.DIRT, Items.ENDER_PEARL).random(random)), random.nextInt(1, 100))),
                )
                net.node.setStack(side, 1, TransferChecks.card(settings))
                log += "$side: $settings"
            }
        }

        private fun script(random: Random) = List(random.nextInt(1, 4)) {
            val made = listOf("minecraft:oak_planks", "minecraft:dirt", "minecraft:ender_pearl", "minecraft:ender_pearl").random(random)
            val to = listOf("network", "network:get('target ${random.nextInt(3)}')", "network:channel('red')").random(random)
            when (random.nextInt(5)) {
                0 -> "network:craft('$made', ${random.nextInt(1, 100)}):connect(function(items) if items then $to:insert(items) end end)"
                1 -> "network:craft('$made', ${random.nextInt(1, 100)})"
                2 -> "network:craft('\$fluid:minecraft:lava', ${random.nextInt(1, 9) * 500})"
                3 -> "stocker:ensure('$made'):to(${listOf("network", "'target ${random.nextInt(3)}'").random(random)}):keep(${random.nextInt(1, 300)}):every(${random.nextInt(1, 6)}):start()"
                else -> "for _, items in network:findEach('${FILTERS.random(random)}') do $to:insert(items, ${random.nextInt(1, 300)}) end"
            }
        }

        private fun disturb(random: Random, log: MutableList<String>) {
            when (random.nextInt(15)) {
                0 -> {
                    log += "the CPU loads anew"
                    net.reloadCpu()
                }
                1 -> {
                    val side = storeSides.random(random)
                    log += "the card at $side is gone for a moment"
                    val card = stores.getStack(side, 0).copy()
                    stores.setStack(side, 0, ItemStack.EMPTY)
                    repeat(random.nextInt(3)) { tick() }
                    stores.setStack(side, 0, card)
                }
                2, 3 -> {
                    log += "the CPU breaks"
                    level.destroyBlock(cpuPos, false)
                    repeat(random.nextInt(3)) { tick() }
                    level.setBlockAndUpdate(cpuPos, ModBlocks.CRAFTING_CORE.defaultBlockState())
                }
                4 -> {
                    log += "the craft is cancelled"
                    cpu.cancelJob()
                }
            }
        }

        private fun tick() {
            work()
            net.run(1)
        }

        private fun dropped() = level.getEntitiesOfClass(ItemEntity::class.java, area).toList()

        /** The machine does what its recipes say. What was dropped stays where it can be counted. */
        private fun work() {
            for (entity in dropped()) {
                entity.isNoGravity = true
                entity.setDeltaMovement(0.0, 0.0, 0.0)
                entity.setUnlimitedLifetime()
            }
            val items = level.getBlockEntity(machine) as Container
            val tank = TestTanks.at(machine)
            fun find(item: Item, count: Int) = (0 until items.containerSize).firstOrNull { slot -> items.getItem(slot).let { it.item === item && it.count >= count } }
            fun use(slot: Int, count: Int) {
                note(items.getItem(slot), -count.toLong())
                items.removeItem(slot, count)
            }
            fun make(item: Item) {
                val slot = find(item, 1)?.takeIf { items.getItem(it).count < item.defaultMaxStackSize } ?: (0 until items.containerSize).first { items.getItem(it).isEmpty }
                items.setItem(slot, ItemStack(item, items.getItem(slot).count + 1))
                note(items.getItem(slot), 1)
            }
            // The tank has a place for each fluid.
            fun pour(fluid: Fluid, amount: Int): Boolean {
                val slot = (0..1).firstOrNull { tank.getResource(it).`is`(fluid) } ?: (0..1).firstOrNull { tank.getAmountAsInt(it) == 0 } ?: return false
                val next = tank.getAmountAsInt(slot) + amount
                if (next !in 0..TestTanks.CAPACITY) return false
                tank.put(slot, fluid, next)
                changed.merge(fluid, amount.toLong(), Long::plus)
                return true
            }
            val dirt = find(Items.DIRT, 1)
            val stone = find(Items.COBBLESTONE, 2)
            val pearl = find(Items.ENDER_PEARL, 1)
            when {
                dirt != null && tank.count(Fluids.WATER) >= 500 && pour(Fluids.WATER, -500) -> { use(dirt, 1); make(Items.ENDER_PEARL) }
                stone != null -> { use(stone, 2); make(Items.DIRT) }
                pearl != null && pour(Fluids.LAVA, 1000) -> use(pearl, 1)
            }
        }

        private fun note(stack: ItemStack, count: Long) = changed.merge(kindOf(stack), count, Long::plus)

        private fun kindOf(stack: ItemStack): Any = stack.item to stack.componentsPatch

        /** Everything there is, with logs as the planks they make. */
        private fun contents(): Map<Any, Long> {
            val all = HashMap<Any, Long>()
            fun add(stack: ItemStack) {
                if (stack.isEmpty) return
                if (stack.`is`(LOG)) all.merge(kindOf(ItemStack(PLANKS)), 4L * stack.count, Long::plus)
                else all.merge(kindOf(stack), stack.count.toLong(), Long::plus)
            }
            for (place in places + machine) {
                (level.getBlockEntity(place) as? Container)?.let { for (slot in 0 until it.containerSize) add(it.getItem(slot)) }
                if (level.getBlockState(place).block.let { it === Blocks.SPONGE || it === TestTanks.MACHINE }) {
                    for (fluid in FLUIDS) all.merge(fluid, TestTanks.at(place).count(fluid).toLong(), Long::plus)
                }
            }
            dropped().forEach { add(it.item) }
            // Only fluids stay in a CPU that is done.
            for (fluid in FLUIDS) all.merge(fluid, cpu.getBufferCount(FluidRules.resource(fluid).key), Long::plus)
            return all
        }

        private companion object {
            val FILTERS = listOf(
                "*", "\$item:*", "\$fluid:*", "\$fluid:minecraft:water", "#minecraft:logs",
                "minecraft:oak_log", "minecraft:oak_planks", "minecraft:cobblestone", "minecraft:dirt", "minecraft:ender_pearl",
            )
        }
    }

    /** What a network remembers about its fluids against what its tanks hold, while blocks, cards and tanks change. */
    private class FluidCounts(server: MinecraftServer, private val level: ServerLevel, private val origin: BlockPos) {
        private class Mount(val node: BlockPos, val side: Direction) {
            val block: BlockPos = node.relative(side)
        }

        private val net = LiveNetwork(server, level, origin).also { it.build(cpu = false) }
        private val row = List(3) { origin.east(1 + it).south(2) }
        private val nodes = listOf(origin.east().south()) + row + row.map { it.south() } + row.map { it.south().above() }

        /** Two cards can look at each upper block, from below and from the side, and one at each lower block. */
        private val mounts = row.map { Mount(it, Direction.UP) } + row.map { Mount(it.south().above(), Direction.NORTH) } + row.map { Mount(it, Direction.DOWN) }
        private val blocks = mounts.map { it.block }.distinct()

        init {
            (level.getBlockEntity(origin.east()) as NodeBlockEntity).setStack(Direction.UP, 0, ItemStack.EMPTY)
            for (pos in nodes) level.setBlockAndUpdate(pos, ModBlocks.NODE.defaultBlockState())
            NodeConnectionHelper.propagateNetworkId(level, origin)
            net.run(3)
        }

        private val cache get() = NetworkInventoryCache.getOrCreate(level, origin).also { it.touch() }

        /** What a terminal knows, which is only told what changed. */
        private val shown = HashMap<Long, Pair<String, Long>>()
        private var seen = 0L

        fun round(random: Random): String? {
            clear()
            // Either blocks share tanks, or their faces have tanks of their own.
            val faces = random.nextBoolean()
            for (block in blocks) place(random, block)
            for (mount in mounts) if (random.nextInt(3) > 0) setCard(random, mount, faces)
            showAll()
            val log = ArrayList<String>()
            repeat(12) {
                repeat(random.nextInt(1, 5)) { change(random, faces, log) }
                cache.readAllNow()
                compare(sure = true)?.let { return "$it\n${log.joinToString("\n")}" }
                repeat(2) { move(random, log) }
                compare(sure = !faces)?.let { return "$it right after a move\n${log.joinToString("\n")}" }
                // What moved through one face may show on another, which is looked at again on the next tick.
                net.run(2)
                compare(sure = true)?.let { return "$it after a move\n${log.joinToString("\n")}" }
            }
            return null
        }

        fun end() {
            clear()
            for (pos in nodes.reversed()) level.removeBlock(pos, false)
            net.clear()
        }

        private fun clear() {
            for (mount in mounts) for (slot in 0..1) node(mount).setStack(mount.side, slot, ItemStack.EMPTY)
            for (block in blocks) remove(block)
        }

        private fun remove(block: BlockPos) {
            (level.getBlockEntity(block) as? Container)?.clearContent()
            level.removeBlock(block, false)
            for (side in Direction.entries) TestTanks.sides.remove(block to side)
        }

        private fun node(mount: Mount) = level.getBlockEntity(mount.node) as NodeBlockEntity

        private fun place(random: Random, block: BlockPos, tank: TestTanks.Tank = TestTanks.Tank().also { pour(random, it) }) {
            remove(block)
            TestTanks.set(block, tank)
            level.setBlockAndUpdate(block, listOf(Blocks.SPONGE, TestTanks.MACHINE).random(random).defaultBlockState())
        }

        private fun pour(random: Random, tank: TestTanks.Tank) {
            val slot = random.nextInt(2)
            tank.put(slot, FLUIDS[slot], 1000 * random.nextInt(9))
        }

        /** Of two tanks with the same fluid on [faces] of one block only one counts. With several cards on a face, a
         *  channel may count another one than all channels together. */
        private fun setCard(random: Random, mount: Mount, faces: Boolean) = node(mount).setStack(mount.side, if (faces) 0 else random.nextInt(2), ItemStack(ModItems.STORAGE_CARD).also {
            CardChannel.set(it, COLORS.random(random))
            StorageCard.setPriority(it, random.nextInt(4))
        })

        private fun change(random: Random, faces: Boolean, log: MutableList<String>) {
            val mount = mounts.random(random)
            val block = blocks.random(random)
            when (random.nextInt(8)) {
                0 -> { log += "card at ${mount.node} ${mount.side}"; setCard(random, mount, faces) }
                1 -> { log += "no cards at ${mount.node} ${mount.side}"; for (slot in 0..1) node(mount).setStack(mount.side, slot, ItemStack.EMPTY) }
                2 -> { log += "no block at $block"; remove(block) }
                3 -> { log += "new tank at $block"; place(random, block) }
                4 -> {
                    val other = blocks.random(random)
                    if (faces) {
                        log += "a tank of its own for ${mount.side.opposite} of ${mount.block}"
                        TestTanks.sides[mount.block to mount.side.opposite] = TestTanks.Tank().also { pour(random, it) }
                        // Told to the network as a real block does.
                        level.invalidateCapabilities(mount.block)
                    } else if (other != block) {
                        log += "$block joins the tank of $other"
                        place(random, block, TestTanks.at(other))
                    }
                }
                5 -> { log += "other contents at $block"; pour(random, TestTanks.at(block)) }
                6 -> (level.getBlockEntity(block) as? Container)?.setItem(random.nextInt(3), ItemStack(Items.COAL, random.nextInt(9)))
                7 -> net.run(random.nextInt(3))
            }
        }

        /** Something Nodeworks moves itself, which the network is told about. */
        private fun move(random: Random, log: MutableList<String>) {
            val network = NetworkDiscovery.discoverNetwork(level, origin)
            val id = idOf(FLUIDS.random(random))
            if (random.nextBoolean()) {
                val amount = 1000L * random.nextInt(1, 60)
                log += "$amount $id in"
                NetworkStorageHelper.insertFluidAcrossNetwork(level, network, id, amount, cache)
                return
            }
            val card = network.storageCards.randomOrNull(random) ?: return
            val tank = NetworkStorageHelper.getFluidStorage(level, card) ?: return
            val taken = PlatformServices.storage.extractFluid(tank, { it == id }, 1000L * random.nextInt(1, 6))
            log += "$taken $id out of ${card.capability.adjacentPos}"
            cache.onFluidMoved(card, id, -taken)
        }

        private fun idOf(fluid: Fluid) = FluidRules.resource(fluid).id

        /** What is wrong with the counts. Not [sure] of them, it only checks what terminals are told. */
        private fun compare(sure: Boolean): String? {
            val cache = cache
            val changes = cache.changesSince(seen)
            if (changes == null) showAll() else {
                changes.removed.forEach(shown::remove)
                for (entry in changes.fluids) shown[entry.serial] = entry.info.fluidId to entry.info.amount
                seen = cache.changeSeq
            }
            val held = cache.getAllFluidEntries().filter { it.info.amount > 0 }.associate { it.info.fluidId to it.info.amount }
            val told = shown.values.filter { it.second > 0 }.toMap()
            if (told != held) return "terminals show $told, the network has $held"
            if (!sure) return null
            val network = NetworkDiscovery.discoverNetwork(level, origin)
            for (id in FLUIDS.map(::idOf)) for (color in COLORS + null) {
                val real = NetworkStorageHelper.countFluid(level, network, { it == id }, color?.let(ChannelFilter::Color) ?: ChannelFilter.All)
                val counted = if (color == null) cache.fluidAmount(id) else cache.channelFluidCounts(color)[id] ?: 0L
                if (real != counted) return "$real $id on ${color ?: "all channels"}, but $counted counted"
            }
            val coal = NetworkStorageHelper.countItems(level, network, { it.`is`(Items.COAL) }, ChannelFilter.All)
            return if (coal == cache.count("minecraft:coal")) null else "$coal coal, but ${cache.count("minecraft:coal")} counted"
        }

        private fun showAll() {
            shown.clear()
            for (entry in cache.getAllFluidEntries()) shown[entry.serial] = entry.info.fluidId to entry.info.amount
            seen = cache.changeSeq
        }
    }
}
