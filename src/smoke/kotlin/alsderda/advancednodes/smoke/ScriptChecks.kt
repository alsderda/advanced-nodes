package alsderda.advancednodes.smoke

import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.smoke.LiveNetwork.Companion.PLANKS
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.TerminalBlockEntity
import damien.nodeworks.card.StorageCard
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.screen.TerminalOpenData
import damien.nodeworks.script.BufferSource
import damien.nodeworks.script.CardHandle
import damien.nodeworks.script.ItemsHandle
import damien.nodeworks.script.ScriptEngine
import io.netty.buffer.Unpooled
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.alchemy.PotionContents
import net.minecraft.world.item.alchemy.Potions
import net.minecraft.world.item.component.Fireworks
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.material.Fluids

/** Scripts moving items in a running network. */
internal object ScriptChecks {
    private const val STRENGTH = """minecraft:potion[minecraft:potion_contents={potion:"minecraft:strength"}]"""

    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build()
        store(net, ItemStack(ModItems.STORAGE_CARD))
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("box")) })
        variants(net)
        refusedInsert(net)
        roomForInsert(net)
        craftedIntoCard(net)
        longTimeout(net)
        net.clear()
    }

    private fun store(net: LiveNetwork, card: ItemStack) {
        card.set(DataComponents.CUSTOM_NAME, Component.literal("store"))
        (net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity).setStack(Direction.UP, 0, card)
    }

    /** What the script prints. */
    private fun script(net: LiveNetwork, text: String): List<String> {
        val out = ArrayList<String>()
        val engine = ScriptEngine(net.level, net.nodePos, net.nodePos) { message, _ -> out += message }
        engine.start(mapOf("main" to text))
        engine.stop()
        return out
    }

    private fun potion(kind: net.minecraft.core.Holder<net.minecraft.world.item.alchemy.Potion>) = PotionContents.createItemStack(Items.POTION, kind)
    private fun Container.holds(kind: net.minecraft.core.Holder<net.minecraft.world.item.alchemy.Potion>) =
        (0 until containerSize).sumOf { i -> getItem(i).takeIf { ItemStack.isSameItemSameComponents(it, potion(kind)) }?.count ?: 0 }

    private fun variants(net: LiveNetwork) {
        fun state(out: List<String>) = "healing ${net.target.holds(Potions.HEALING)} and ${net.storage.holds(Potions.HEALING)}, strength ${net.target.holds(Potions.STRENGTH)} and ${net.storage.holds(Potions.STRENGTH)}, printed $out"
        fun insert(call: String): List<String> {
            net.storage.clearContent()
            net.target.clearContent()
            for ((i, kind) in listOf(Potions.HEALING, Potions.STRENGTH, Potions.HEALING).withIndex()) net.target.setItem(i, potion(kind))
            return script(net, "local h = network:get('box'):find('$STRENGTH')\nprint($call)")
        }
        for (call in listOf("network:insert(h)", "network:tryInsert(h)", "network:get('store'):insert(h)", "network:get('store'):tryInsert(h)")) {
            val out = insert(call)
            check("$call moves the potion it was given", net.storage.holds(Potions.STRENGTH) == 1 && net.storage.holds(Potions.HEALING) == 0 && net.target.holds(Potions.HEALING) == 2) { state(out) }
        }
        store(net, ItemStack(ModItems.STORAGE_CARD).also { StorageCard.setNbtFilter(it, StorageCard.Companion.NbtFilter.NO_DATA) })
        for (call in listOf("network:insert(h)", "network:get('store'):insert(h)", "network:get('store'):tryInsert(h)")) {
            val out = insert(call)
            check("$call keeps it out of a card for items without data", net.storage.isEmpty && net.target.holds(Potions.STRENGTH) == 1) { state(out) }
        }
        store(net, ItemStack(ModItems.STORAGE_CARD))
    }

    /** Each of two items would fit, but not both. */
    private fun refusedInsert(net: LiveNetwork) {
        net.storage.clearContent()
        net.target.clearContent()
        net.storage.setItem(0, ItemStack(Items.COBBLESTONE, 10))
        for (i in 1 until net.storage.containerSize - 1) net.storage.setItem(i, ItemStack(Items.STONE, 64))
        net.target.setItem(0, ItemStack(Items.DIRT, 64))
        net.target.setItem(1, ItemStack(Items.COBBLESTONE, 64))
        val out = script(net, "print(network:insert(network:get('box'):find('*')))")
        check("a refused insert puts back what it moved and nothing else", "false" in out && net.storage.count(Items.COBBLESTONE) == 10 && net.storage.count(Items.DIRT) == 0 &&
            net.target.count(Items.COBBLESTONE) == 64 && net.target.count(Items.DIRT) == 64) {
            "${net.storage.count(Items.COBBLESTONE)} cobblestone and ${net.storage.count(Items.DIRT)} dirt stored, ${net.target.count(Items.COBBLESTONE)} and ${net.target.count(Items.DIRT)} left, printed $out"
        }
        net.storage.clearContent()
        net.target.clearContent()
    }

    /** What counts as room for an insert that moves all or nothing. */
    private fun roomForInsert(net: LiveNetwork) {
        fun rockets(count: Int) = ItemStack(Items.FIREWORK_ROCKET, count).also { it.set(DataComponents.FIREWORKS, Fireworks(2, emptyList())) }
        val rest = net.storage.containerSize - 1
        net.storage.setItem(0, rockets(10))
        for (i in 1..rest) net.storage.setItem(i, ItemStack(Items.STONE, 64))
        net.target.setItem(0, rockets(5))
        var out = script(net, "print(network:insert(network:get('box'):find('minecraft:firework_rocket')))")
        check("items with data go onto their own stack in a full storage", "true" in out && net.storage.getItem(0).count == 15 && net.target.isEmpty) { "${net.storage.getItem(0)}, printed $out" }

        net.storage.clearContent()
        net.target.clearContent()
        store(net, FluidChecks.storageCard("minecraft:cobblestone"))
        net.target.setItem(0, ItemStack(Items.DIRT, 8))
        out = script(net, "print(network:insert(network:get('box'):find('minecraft:dirt')))")
        check("a card that keeps an item out has no room for it", "false" in out && out.any { "only 0 of 8 fit" in it } && net.target.count(Items.DIRT) == 8) { out }
        net.target.clearContent()

        val stored = TestTanks.place(net.level, net.storagePos)
        val source = TestTanks.place(net.level, net.targetPos)
        val node = net.level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        store(net, ItemStack(ModItems.STORAGE_CARD))
        node.setStack(Direction.UP, 1, ItemStack(ModItems.STORAGE_CARD))
        with(TestTanks) {
            stored.put(0, Fluids.LAVA, TestTanks.CAPACITY)
            for ((room, fits) in listOf(500 to false, 1000 to true)) {
                stored.put(1, Fluids.WATER, TestTanks.CAPACITY - room)
                source.put(0, Fluids.WATER, 1000)
                out = script(net, "print(network:insert(network:get('box'):find('\$fluid:minecraft:water')))")
                check("1000 mB into a tank behind two cards with room for $room", "$fits" in out && source.count(Fluids.WATER) == (if (fits) 0 else 1000) &&
                    stored.count(Fluids.WATER) == TestTanks.CAPACITY - (if (fits) 0 else room)) { "${stored.count(Fluids.WATER)} stored, ${source.count(Fluids.WATER)} left, printed $out" }
            }
        }
        node.setStack(Direction.UP, 1, ItemStack.EMPTY)
        SmokeScenarios.place(net.level, net.storagePos, Blocks.BARREL.defaultBlockState())
        SmokeScenarios.place(net.level, net.targetPos, Blocks.BARREL.defaultBlockState())
        net.run(2)
    }

    /** What a script does with the items of a craft it handles. */
    private fun craftedIntoCard(net: LiveNetwork) {
        val level = net.level
        val cpu = level.getBlockEntity(net.origin.east(4)) as CraftingCoreBlockEntity
        fun insert(items: ItemsHandle, how: String): String {
            val card = NetworkDiscovery.discoverNetwork(level, net.origin).storageCards.single()
            return CardHandle.create(card, level).method(how, ItemsHandle.toLuaTable(items)).tojstring()
        }
        val lava = FluidRules.resource(Fluids.LAVA)
        for ((rule, fits) in listOf("minecraft:cobblestone" to false, "minecraft:oak_planks" to true)) for (how in listOf("insert", "tryInsert")) {
            store(net, FluidChecks.storageCard(rule))
            net.storage.clearContent()
            cpu.clearBuffer()
            cpu.addToBuffer(ItemStack(PLANKS), 4)
            val out = insert(ItemsHandle("minecraft:oak_planks", "Oak Planks", 4, 64, false, "minecraft:oak_planks", { null }, level, BufferSource.ofItemId(cpu, "minecraft:oak_planks", 4)), how)
            check("$how of a craft's items into a card for $rule", net.storage.count(PLANKS) == (if (fits) 4 else 0) && cpu.bufferUsed == (if (fits) 0L else 4L)) { "$out, ${net.storage.count(PLANKS)}, ${cpu.bufferUsed}" }
        }
        val tank = TestTanks.place(level, net.storagePos)
        with(TestTanks) {
            for ((rule, fits) in listOf("\$fluid:minecraft:water" to false, "\$fluid:minecraft:lava" to true)) for (how in listOf("insert", "tryInsert")) {
                store(net, FluidChecks.storageCard(rule))
                tank.empty()
                cpu.clearBuffer()
                cpu.addToBuffer(lava.key, 1000)
                val out = insert(ItemsHandle.fromBuffer(lava, 1000, cpu, level), how)
                check("$how of a craft's lava into a card for $rule", tank.count(Fluids.LAVA) == (if (fits) 1000 else 0) && (cpu.bufferUsed == 0L) == fits) { "$out, ${tank.count(Fluids.LAVA)}, ${cpu.bufferUsed}" }
            }
        }
        cpu.clearBuffer()
        SmokeScenarios.place(level, net.storagePos, Blocks.BARREL.defaultBlockState())
        store(net, ItemStack(ModItems.STORAGE_CARD))
    }

    private fun longTimeout(net: LiveNetwork) {
        SmokeScenarios.place(net.level, net.freePos, ModBlocks.TERMINAL.defaultBlockState())
        val terminal = net.level.getBlockEntity(net.freePos) as TerminalBlockEntity
        terminal.markTimedOut("Callback 'recipes(${List(60) { "minecraft:stone" }.joinToString(", ")})' timed out.")
        val sent = runCatching {
            val buf = FriendlyByteBuf(Unpooled.buffer())
            TerminalOpenData.STREAM_CODEC.encode(buf, TerminalOpenData(net.freePos, terminal.getScriptsCopy(), running = false, autoRun = false, layoutIndex = 0, lastError = terminal.lastError))
            TerminalOpenData.STREAM_CODEC.decode(buf).lastError
        }
        check("a terminal opens after a handler for many items timed out", sent.getOrNull()?.startsWith("Callback 'recipes(minecraft:stone") == true) { sent }
        net.level.removeBlock(net.freePos, false)
    }
}
