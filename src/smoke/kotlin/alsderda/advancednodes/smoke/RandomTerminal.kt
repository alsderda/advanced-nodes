package alsderda.advancednodes.smoke

import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.smoke.TestTanks.count
import alsderda.advancednodes.smoke.TestTanks.put
import alsderda.advancednodes.terminal.AdvancedTerminal
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.InstructionStorageBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.card.StorageCard
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.CraftQueueManager
import damien.nodeworks.screen.InventoryTerminalMenu
import damien.nodeworks.screen.NodeBackedSource
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponentPatch
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import net.neoforged.neoforge.common.util.FakePlayerFactory
import kotlin.random.Random

/** A player who clicks around in an Advanced Terminal. Whatever they do, nothing may get lost or come out of nowhere. */
internal class RandomTerminal(server: MinecraftServer, private val level: ServerLevel, private val origin: BlockPos) {
    private val net = LiveNetwork(server, level, origin).also { it.build() }
    private val stores = level.getBlockEntity(origin.east()) as NodeBlockEntity
    private val storeSides = listOf(Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH)
    private val places = storeSides.map { origin.east().relative(it) }
    private val cpu get() = level.getBlockEntity(origin.east(4)) as CraftingCoreBlockEntity
    private val player = FakePlayerFactory.getMinecraft(level)
    private val area = AABB(origin.offset(-12, -210, -12).center, origin.offset(16, 8, 12).center)
    private lateinit var menu: InventoryTerminalMenu

    init {
        level.setBlockAndUpdate(net.freePos, AnBlocks.ADVANCED_TERMINAL.defaultBlockState())
        val sets = level.getBlockEntity(net.instructionsPos) as InstructionStorageBlockEntity
        sets.clearContent()
        for ((slot, recipe) in listOf(List(9) { COAL } to (BLOCK to 1), listOf(BLOCK) + List(8) { "" } to (COAL to 9)).withIndex()) {
            sets.setItem(slot, ItemStack(ModItems.INSTRUCTION_SET).also { InstructionSet.setRecipe(it, recipe.first, recipe.second.first, outputCount = recipe.second.second) })
        }
        NodeConnectionHelper.propagateNetworkId(level, origin)
        net.run(3)
    }

    fun round(random: Random): String? {
        clear()
        val log = ArrayList<String>()
        for ((i, place) in places.withIndex()) {
            // The first has room for fluids and takes them all.
            if (i == 0) TestTanks.set(place, TestTanks.Tank().also { it.put(0, Fluids.WATER, 1000 * random.nextInt(9)) })
            level.setBlockAndUpdate(place, (if (i == 0) Blocks.SPONGE else listOf(Blocks.BARREL, Blocks.HOPPER, Blocks.AIR).random(random)).defaultBlockState())
            (level.getBlockEntity(place) as? Container)?.let { fill(random, it, it.containerSize) }
        }
        for (side in storeSides) stores.setStack(side, 0, card(random, side == Direction.DOWN).also { log += "store $side: ${it.components.get(DataComponents.CUSTOM_DATA)}" })
        fill(random, player.inventory, 36)
        player.setPos(net.freePos.x + 0.5, net.freePos.y + 1.0, net.freePos.z + 0.5)
        player.inventory.selectedSlot = 0
        net.run(1)
        net.recount()
        open()
        val before = contents()
        repeat(random.nextInt(10, 120)) {
            val had = if (cpu.isCrafting) null else contents()
            val what = act(random)
            log += what
            hold()
            menu.broadcastChanges()
            if (had != null && !cpu.isCrafting) differences(had, contents())?.let { off -> return "$what: $off\n${log.joinToString("\n")}" }
            tooMany()?.let { off -> return "$what: $off\n${log.joinToString("\n")}" }
            if (random.nextInt(4) == 0) net.run(1)
        }
        close()
        hold()
        if (!net.runUntil(4000) { !cpu.isCrafting && cpu.scheduler.isIdle }) return "the CPU never got done\n${log.joinToString("\n")}"
        net.run(21)
        return differences(before, contents())?.let { "$it\n${log.joinToString("\n")}" }
    }

    fun end() {
        clear()
        for (place in places) level.removeBlock(place, false)
        level.removeBlock(net.freePos, false)
        net.clear()
    }

    private fun open() {
        menu = InventoryTerminalMenu.createServer(80, player.inventory, level, NodeBackedSource(level.dimension(), net.freePos), net.freePos)
        player.containerMenu = menu
        AdvancedTerminal.menuOpened(player, menu)
        menu.broadcastChanges()
    }

    private fun close() {
        menu.removed(player)
        player.containerMenu = player.inventoryMenu
    }

    private fun clear() {
        CraftQueueManager.getQueue(player.uuid).clear()
        cpu.cancelJob()
        cpu.clearBuffer()
        for (side in storeSides) stores.setStack(side, 0, ItemStack.EMPTY)
        for (place in places) {
            (level.getBlockEntity(place) as? Container)?.clearContent()
            level.removeBlock(place, false)
        }
        player.inventory.clearContent()
        player.containerMenu = player.inventoryMenu
        dropped().forEach { it.discard() }
    }

    /** What was dropped would drift out of reach on its way down. */
    private fun hold() {
        for (item in dropped()) {
            item.isNoGravity = true
            item.setDeltaMovement(0.0, 0.0, 0.0)
        }
    }

    /** Only what the test uses: the area reaches the ground, where a chicken may lay an egg. */
    private fun dropped() = level.getEntitiesOfClass(ItemEntity::class.java, area) { it.item.item in THINGS }.toList()

    private fun card(random: Random, all: Boolean) = ItemStack(ModItems.STORAGE_CARD).also {
        CardChannel.set(it, COLORS.random(random))
        StorageCard.setPriority(it, random.nextInt(3))
        if (all || random.nextBoolean()) return@also
        StorageCard.setFilterRules(it, List(random.nextInt(1, 3)) { idOf(THINGS.random(random)) })
        if (random.nextBoolean()) StorageCard.setFilterMode(it, StorageCard.Companion.FilterMode.DENY)
    }

    private fun fill(random: Random, container: Container, slots: Int) {
        val full = random.nextInt(3) == 0
        for (slot in 0 until slots) if (full || random.nextInt(4) == 0) container.setItem(slot, stack(random))
    }

    private fun stack(random: Random): ItemStack {
        val stack = ItemStack(THINGS.random(random))
        if (stack.`is`(Items.DIRT)) when (random.nextInt(4)) {
            0 -> stack.set(DataComponents.CUSTOM_NAME, Component.literal("named"))
            1 -> stack.set(DataComponents.MAX_STACK_SIZE, 1)
        }
        if (stack.`is`(Items.TOTEM_OF_UNDYING) && random.nextBoolean()) stack.set(DataComponents.MAX_STACK_SIZE, 16)
        stack.count = random.nextInt(1, stack.maxStackSize + 1)
        return stack
    }

    private fun act(random: Random): String {
        val shown = stack(random)
        val id = idOf(shown.item)
        when (random.nextInt(16)) {
            0, 1, 2 -> {
                val action = random.nextInt(9)
                menu.handleGridClick(player, id, action, shown.componentsPatch)
                return "grid $id ${shown.componentsPatch} $action"
            }
            3 -> {
                val action = listOf(0, 3).random(random)
                menu.handleFluidGridClick(player, "minecraft:water", action)
                return "water $action"
            }
            4, 5, 6 -> {
                val slot = random.nextInt(36)
                val action = random.nextInt(4)
                menu.handlePlayerSlotClick(player, slot, action)
                return "inventory $slot $action"
            }
            7 -> {
                val type = random.nextInt(2)
                val slots = List(random.nextInt(1, 10)) { if (type == 0) random.nextInt(36, 45) else random.nextInt(36) }
                menu.handleDistribute(player, type, slots)
                return "distribute $type $slots"
            }
            8 -> {
                menu.handleCollect(player, id)
                return "collect $id"
            }
            9 -> {
                val action = random.nextInt(3)
                menu.handleCraftGridAction(player, action)
                return "grid action $action"
            }
            10, 11 -> return craft(random)
            12, 13 -> {
                // More often on what the grid makes.
                val slot = if (random.nextBoolean()) InventoryTerminalMenu.CRAFT_OUTPUT_SLOT else random.nextInt(-1, 46)
                val type = listOf(ContainerInput.PICKUP, ContainerInput.QUICK_MOVE, ContainerInput.SWAP, ContainerInput.THROW, ContainerInput.PICKUP_ALL).random(random)
                val button = if (type == ContainerInput.SWAP) listOf(0, 3, 8, 40).random(random) else if (type == ContainerInput.QUICK_MOVE) random.nextInt(3) else random.nextInt(2)
                if (slot < 0 && type != ContainerInput.PICKUP) return "nothing"
                menu.clicked(slot, button, type, player)
                return "click $slot $button $type"
            }
            14 -> {
                val made = listOf(BLOCK, COAL).random(random)
                val count = random.nextInt(1, 70)
                val entry = CraftQueueManager.getQueue(player.uuid).randomOrNull(random)
                if (entry != null && random.nextInt(3) > 0) {
                    val action = random.nextInt(3)
                    menu.handleQueueExtract(player, entry.id, action)
                    return "take order ${entry.itemId} $action"
                }
                menu.handleCraftRequest(player, made, count)
                return "order $made $count"
            }
            else -> when (random.nextInt(4)) {
                0 -> {
                    close()
                    open()
                    return "open again"
                }
                1 -> {
                    val side = storeSides.drop(1).random(random)
                    stores.setStack(side, 0, card(random, false))
                    return "another card at $side"
                }
                2 -> {
                    menu.selectChannel(if (random.nextBoolean()) ChannelFilter.All else ChannelFilter.Color(COLORS.random(random)))
                    return "another channel"
                }
                else -> {
                    net.run(random.nextInt(1, 25))
                    return "wait"
                }
            }
        }
    }

    /** Fills the grid as JEI does. */
    private fun craft(random: Random): String {
        val (recipe, grid) = RECIPES.random(random)
        val nine = grid + List(9 - grid.size) { Items.AIR }
        val key = Identifier.withDefaultNamespace(recipe)
        val announced = random.nextInt(3) > 0
        if (announced) AdvancedTerminal.announceRecipe(player, menu.containerId, key, nine.map(::ItemStack), 0)
        menu.handleCraftGridFill(player, key, nine.map { if (it === Items.AIR) "" else idOf(it) })
        return "recipe $recipe${if (announced) " from JEI" else ""}"
    }

    private fun idOf(item: Item) = BuiltInRegistries.ITEM.getKey(item).toString()

    /** Everything there is, taken apart into what recipes turn into each other. */
    private fun contents(): Map<Any, Long> {
        val all = HashMap<Any, Long>()
        fun add(item: Item, patch: DataComponentPatch, count: Long) {
            for ((part, each) in PARTS[item] ?: listOf((item to patch) to 1)) all.merge(part, each * count, Long::plus)
        }
        fun add(stack: ItemStack) = if (stack.isEmpty) Unit else add(stack.item, stack.componentsPatch, stack.count.toLong())
        for (place in places) (level.getBlockEntity(place) as? Container)?.let { for (slot in 0 until it.containerSize) add(it.getItem(slot)) }
        for (slot in 0 until player.inventory.containerSize) add(player.inventory.getItem(slot))
        if (player.containerMenu === menu) for (slot in 0 until 9) add(menu.craftingContainer.getItem(slot))
        add(player.containerMenu.carried)
        dropped().forEach { add(it.item) }
        for ((id, count) in cpu.getBufferContents()) add(BuiltInRegistries.ITEM.getValue(Identifier.parse(id)), DataComponentPatch.EMPTY, count)
        all.merge(WATER, TestTanks.at(places[0]).count(Fluids.WATER).toLong(), Long::plus)
        return all
    }

    private fun differences(before: Map<Any, Long>, after: Map<Any, Long>): String? =
        (before.keys + after.keys).filter { (before[it] ?: 0L) != (after[it] ?: 0L) }.takeIf { it.isNotEmpty() }?.joinToString { "$it ${before[it] ?: 0} -> ${after[it] ?: 0}" }

    private fun tooMany(): String? =
        ((0 until player.inventory.containerSize).map { player.inventory.getItem(it) } + (0 until 9).map { menu.craftingContainer.getItem(it) } + menu.carried + dropped().map { it.item })
            .firstOrNull { it.count > it.maxStackSize }?.let { "$it ${it.componentsPatch} in one stack" }

    private companion object {
        const val COAL = "minecraft:coal"
        const val BLOCK = "minecraft:coal_block"
        const val WATER = "water"
        val COLORS = listOf(DyeColor.WHITE, DyeColor.RED)
        val THINGS: List<Item> = listOf(
            Items.COAL, Items.COAL_BLOCK, Items.DIRT, Items.DIRT, Items.TOTEM_OF_UNDYING, Items.BUCKET, Items.WATER_BUCKET,
            Items.HONEY_BOTTLE, Items.HONEY_BLOCK, Items.GLASS_BOTTLE, Items.SUGAR,
        )
        val PARTS: Map<Item, List<Pair<Any, Int>>> = mapOf(
            Items.COAL to listOf(COAL to 1), Items.COAL_BLOCK to listOf(COAL to 9),
            Items.BUCKET to listOf("bucket" to 1), Items.WATER_BUCKET to listOf("bucket" to 1, WATER to 1000),
            Items.HONEY_BOTTLE to listOf("glass" to 1, "honey" to 3), Items.GLASS_BOTTLE to listOf("glass" to 1),
            Items.HONEY_BLOCK to listOf("honey" to 12), Items.SUGAR to listOf("honey" to 1),
        )
        val RECIPES: List<Pair<String, List<Item>>> = listOf(
            "coal_block" to List(9) { Items.COAL },
            "coal" to listOf(Items.COAL_BLOCK),
            "honey_block" to listOf(Items.HONEY_BOTTLE, Items.HONEY_BOTTLE, Items.AIR, Items.HONEY_BOTTLE, Items.HONEY_BOTTLE),
            "honey_bottle" to listOf(Items.HONEY_BLOCK) + List(4) { Items.GLASS_BOTTLE },
            "sugar_from_honey_bottle" to listOf(Items.HONEY_BOTTLE),
        )
    }
}
