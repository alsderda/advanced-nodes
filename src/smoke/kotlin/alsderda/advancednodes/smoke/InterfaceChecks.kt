@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
package alsderda.advancednodes.smoke

import alsderda.advancednodes.AnHooks
import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.card.TransferType
import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.handler.ParallelMode
import alsderda.advancednodes.handler.RefillMode
import alsderda.advancednodes.interfaces.InterfaceHandler
import alsderda.advancednodes.interfaces.TransferLine
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.registry.AnItems
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import damien.nodeworks.block.ProcessingHandlerBlock
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.card.TransferCard
import damien.nodeworks.card.CardChannel
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.RecipeIngredient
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
import net.minecraft.world.item.Items
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.transfer.item.ItemResource
import net.neoforged.neoforge.transfer.transaction.Transaction

/**
 * Two Advanced Interface Handlers side by side, whose networks in front are one, with two machines on it. Each machine has
 * an input Storage Card and a Transfer Card that extracts, in a Node and in an Advanced Node. Machines do nothing by
 * themselves, the checks change what is in them.
 */
internal class InterfaceChecks private constructor(server: MinecraftServer, private val level: ServerLevel, origin: BlockPos) {
    private val net = LiveNetwork(server, level, origin)
    private val setsPos = origin.south()
    private val firstPos = origin.south(2)
    private val secondPos = firstPos.east()
    private val leftNode = origin.south(3)
    private val rightNode = leftNode.east()
    private val leftPos = leftNode.west()
    private val rightPos = rightNode.east()
    private val tankPos = origin.east().below()
    private val secondCpu = origin.east(3).south()

    private val first get() = AdvancedHandler.of(level.getBlockEntity(firstPos))!!
    private val second get() = AdvancedHandler.of(level.getBlockEntity(secondPos))!!
    private val AdvancedHandler.inside: InterfaceHandler get() = interfaceHandler!!
    private val left get() = level.getBlockEntity(leftPos) as Container
    private val right get() = level.getBlockEntity(rightPos) as Container
    private val cpus get() = listOf(net.origin.east(4), secondCpu).map { level.getBlockEntity(it) as CraftingCoreBlockEntity }

    private fun item(item: Item, count: Int = 1) = RecipeIngredient(ItemStack(item), count)

    private fun recipe(slot: Int, inputs: List<RecipeIngredient>, outputs: List<RecipeIngredient>): String {
        val set = ItemStack(AnItems.ADVANCED_PROCESSING_SET)
        ProcessingSet.setRecipe(set, "", inputs, outputs, 0, registryAccess = level.registryAccess())
        (level.getBlockEntity(setsPos) as ProcessingStorageBlockEntity).setItem(slot, set)
        return ProcessingSet.computeRecipeId(set, level.registryAccess())
    }

    private fun named(card: ItemStack, name: String) = card.also { if (name.isNotEmpty()) it.set(DataComponents.CUSTOM_NAME, Component.literal(name)) }

    private fun cards(leftName: String, rightName: String, leftOut: String = leftName, rightOut: String = rightName) {
        fun input(name: String) = named(ItemStack(ModItems.STORAGE_CARD).also { CardChannel.set(it, DyeColor.BLUE) }, name)
        val node = level.getBlockEntity(leftNode) as NodeBlockEntity
        node.setStack(Direction.WEST, 0, input(leftName))
        node.setStack(Direction.WEST, 1, named(ItemStack(ModItems.TRANSFER_CARD).also {
            TransferCard.setFilterRules(it, listOf("minecraft:stone", "minecraft:glass", "\$fluid:minecraft:water"))
        }, leftOut))
        val advanced = level.getBlockEntity(rightNode) as NodeBlockEntity
        advanced.setStack(Direction.EAST, 0, input(rightName))
        advanced.setStack(Direction.EAST, 1, named(TransferChecks.card(TransferSettings(
            TransferMode.EXTRACT, entries = listOf("minecraft:stone", "minecraft:glass", "\$fluid:minecraft:water").map { FluidChecks.rule(it) }, types = TransferType.entries.toSet(),
        )), rightOut))
        net.run(30)
    }

    private fun build() {
        net.build()
        TestTanks.place(level, tankPos)
        (level.getBlockEntity(net.origin.east()) as NodeBlockEntity).setStack(Direction.DOWN, 0, ItemStack(ModItems.STORAGE_CARD))
        SmokeScenarios.place(level, setsPos, AnBlocks.ADVANCED_PROCESSING_STORAGE.defaultBlockState())
        SmokeScenarios.place(level, setsPos.east(), AnBlocks.ADVANCED_PROCESSING_STORAGE.defaultBlockState())
        SmokeScenarios.place(level, secondCpu, ModBlocks.CRAFTING_CORE.defaultBlockState())
        SmokeScenarios.place(level, secondCpu.south(), ModBlocks.CRAFTING_STORAGE.defaultBlockState())
        for (pos in listOf(firstPos, secondPos))
            SmokeScenarios.place(level, pos, AnBlocks.ADVANCED_INTERFACE_HANDLER.defaultBlockState().setValue(ProcessingHandlerBlock.FACING, Direction.SOUTH))
        SmokeScenarios.place(level, leftNode, ModBlocks.NODE.defaultBlockState())
        SmokeScenarios.place(level, rightNode, AnBlocks.ADVANCED_NODE.defaultBlockState())
        for (pos in listOf(leftPos, rightPos)) TestTanks.place(level, pos, TestTanks.MACHINE)
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        cards("", "")
        first.entity.bindSet(recipe(0, listOf(item(Items.COBBLESTONE)), listOf(item(Items.STONE))))
        second.entity.bindSet(recipe(1, listOf(item(Items.SAND)), listOf(item(Items.GLASS))))
        second.entity.bindSet(recipe(2, listOf(RecipeIngredient.of(FluidRules.resource(Fluids.LAVA), 1500)), listOf(RecipeIngredient.of(FluidRules.resource(Fluids.WATER), 250))))
        net.run(30)
    }

    private fun clear() {
        for (x in -1..2) for (z in 1..3) level.removeBlock(net.origin.offset(x, 0, z), false)
        for (pos in listOf(tankPos, secondCpu, secondCpu.south())) level.removeBlock(pos, false)
        net.clear()
    }

    private fun state() = "storage ${all(net.storage)}, left ${all(left)}, right ${all(right)}, handlers ${first.inside.items.slots.filter { !it.isEmpty }.map { it.content }} " +
        "${second.inside.items.slots.filter { !it.isEmpty }.map { it.content }}, CPUs ${cpus.map { "${it.isCrafting} ${it.bufferState.contentsByItemId()} ${it.scheduler.currentFailureReason}" }}"

    private fun all(at: Container) = (0 until at.containerSize).map(at::getItem).filter { !it.isEmpty }

    private fun order(item: Item, count: Int = 1) = BlockCraftSubmitter.submit(level, net.nodePos, ItemStack(item), count, ChannelFilter.All)
    private val BlockCraftSubmitter.Result.done get() = (this as? BlockCraftSubmitter.Result.Submitted)?.pending?.let { it.isComplete && it.success } == true

    private fun stock(vararg stacks: ItemStack) {
        net.storage.clearContent()
        stacks.forEachIndexed { i, stack -> net.storage.setItem(i, stack) }
        net.recount()
        net.run(5)
    }

    /** The machine that got [input], once one did. */
    private fun fed(input: Item): Container? {
        net.runUntil(4000) { left.count(input) + right.count(input) > 0 }
        return listOf(left, right).firstOrNull { it.count(input) > 0 }
    }

    private fun Container.make(output: Item, count: Int = 1) {
        clearContent()
        setItem(0, ItemStack(output, count))
    }

    /** As much of [item] as a hopper could put in. */
    private fun AdvancedHandler.push(item: Item, count: Int): Int {
        val items = level.getCapability(Capabilities.Item.BLOCK, blockPos, Direction.UP)!!
        return Transaction.openRoot().use { tx -> items.insert(ItemResource.of(item), count, tx).also { tx.commit() } }
    }

    private fun settings() {
        check("an Interface Handler has its own type and inventory", first.entity.type === AnBlockEntities.ADVANCED_INTERFACE_HANDLER && first.interfaceHandler != null)
        check("it starts with one recipe per input card", first.parallelMode == ParallelMode.PER_INPUT_CARD)
        first.setParallelMode(ParallelMode.OFF)
        check("it can't be limited to one recipe", first.parallelMode == ParallelMode.PER_INPUT_CARD)
        check("the button leaves out the setting it doesn't have", ParallelMode.PER_INPUT_CARD.next(back = true, canBeOff = false) == ParallelMode.ON &&
            ParallelMode.ON.next(canBeOff = false) == ParallelMode.PER_INPUT_CARD)
        AnHooks.diagnosticReset()
        AnHooks.diagnosticNames(first.entity, emptyList())
        check("the Diagnostic Tool shows no output channel for it", AnHooks.diagnosticDetail("__channelL:Outputs|RED") != "__channelL:Outputs|RED" &&
            AnHooks.diagnosticDetail("__channelL:Inputs|BLUE") == "__channelL:Inputs|BLUE")
        AnHooks.diagnosticReset()
        check("both share one network in front", first.inside.subnet != null && first.inside.subnet == second.inside.subnet)
    }

    private fun leftovers() {
        stock()
        check("anything can go in", first.push(Items.DIRT, 10) == 10)
        val items = level.getCapability(Capabilities.Item.BLOCK, firstPos, Direction.UP)!!
        check("nothing comes out again", Transaction.openRoot().use { items.extract(ItemResource.of(Items.DIRT), 10, it) } == 0)
        check("what no craft waits for goes to storage", net.runUntil(5) { net.storage.count(Items.DIRT) == 10 } && first.inside.isEmpty, ::state)
        left.setItem(0, ItemStack(Items.STONE, 3))
        right.setItem(0, ItemStack(Items.STONE, 4))
        check("also from both kinds of Transfer Card", net.runUntil(4000) { net.storage.count(Items.STONE) == 7 } && left.count(Items.STONE) + right.count(Items.STONE) == 0, ::state)
    }

    /** What the second handler waits for arrives in the first and the other way around. */
    private fun shared() {
        for ((input, output, other) in listOf(Triple(Items.SAND, Items.GLASS, first), Triple(Items.COBBLESTONE, Items.STONE, second))) {
            stock(ItemStack(input, 4))
            val job = order(output)
            val machine = fed(input)
            check("$output is started", machine != null) { "$job ${state()}" }
            machine?.clearContent()
            net.run(200)
            check("it waits for its output", !job.done, ::state)
            check("the other handler takes it", other.push(output, 1) == 1)
            check("and the craft gets it", net.runUntil(4000) { job.done } && net.runUntil(20) { net.storage.count(output) == 1 }, ::state)
        }
        // The same through the Transfer Cards, several at once, in both machines.
        stock(ItemStack(Items.SAND, 16), ItemStack(Items.COBBLESTONE, 16))
        val jobs = listOf(order(Items.GLASS, 5), order(Items.STONE, 3))
        val done = net.runUntil(4000) {
            for (machine in listOf(left, right)) for ((input, output) in listOf(Items.SAND to Items.GLASS, Items.COBBLESTONE to Items.STONE)) {
                val n = machine.count(input)
                if (n > 0) machine.make(output, n)
            }
            jobs.all { it.done }
        }
        check("two handlers run at once in the same machines", done && net.runUntil(20) { net.storage.count(Items.GLASS) == 5 && net.storage.count(Items.STONE) == 3 }, ::state)
    }

    private fun slowMachine() {
        stock(ItemStack(Items.SAND, 4))
        val job = order(Items.GLASS)
        val machine = fed(Items.SAND)
        net.run(6200)
        check("a craft has no time limit", (job as? BlockCraftSubmitter.Result.Submitted)?.pending?.isComplete == false, ::state)
        machine?.make(Items.GLASS)
        check("and ends once the machine is done", net.runUntil(4000) { job.done }, ::state)
    }

    /** Nothing goes into a machine with ingredients of another craft in it, also those of the other handler. */
    private fun fullMachines() {
        stock(ItemStack(Items.SAND, 4))
        left.setItem(0, ItemStack(Items.COBBLESTONE))
        right.setItem(0, ItemStack(Items.COBBLESTONE))
        val job = order(Items.GLASS)
        net.run(2000)
        check("a machine with ingredients left in it gets no more", left.count(Items.SAND) + right.count(Items.SAND) == 0 && !job.done, ::state)
        right.clearContent()
        check("the one without gets them", net.runUntil(4000) { right.count(Items.SAND) == 1 } && left.count(Items.SAND) == 0, ::state)
        left.clearContent()
        right.make(Items.GLASS)
        check("and the craft ends", net.runUntil(4000) { job.done }, ::state)

        second.setParallelMode(ParallelMode.ON)
        left.setItem(0, ItemStack(Items.COBBLESTONE))
        right.setItem(0, ItemStack(Items.COBBLESTONE))
        val anyway = order(Items.GLASS)
        check("with Parallel on they don't matter", fed(Items.SAND) != null, ::state)
        second.setParallelMode(ParallelMode.PER_INPUT_CARD)
        listOf(left, right).forEach { it.clearContent() }
        second.push(Items.GLASS, 1)
        net.runUntil(4000) { anyway.done }
    }

    /** What is left in a machine doesn't keep it from getting more of the same craft. */
    private fun refill() {
        stock(ItemStack(Items.SAND, 64), ItemStack(Items.SAND, 36))
        left.setItem(0, ItemStack(Items.COBBLESTONE))
        for (slot in 1 until right.containerSize) right.setItem(slot, ItemStack(Items.BEDROCK, 64))
        second.setRefill(RefillMode.HALF)
        val job = order(Items.GLASS, 100)
        check("a full load goes in", net.runUntil(4000) { right.count(Items.SAND) == 64 }, ::state)
        fun make(count: Int) {
            right.removeItem(0, count)
            second.push(Items.GLASS, count)
        }
        make(31)
        net.run(100)
        check("a machine over half full gets no more", right.count(Items.SAND) == 33, ::state)
        make(1)
        check("a half empty one does", net.runUntil(100) { right.count(Items.SAND) == 64 } && !job.done, ::state)
        make(64)
        check("until the order is sent", net.runUntil(100) { right.count(Items.SAND) == 4 }, ::state)
        make(4)
        check("and all of it reaches the craft", net.runUntil(4000) { job.done } && net.storage.count(Items.GLASS) == 100, ::state)
        second.setRefill(RefillMode.EMPTY)
        listOf(left, right).forEach { it.clearContent() }
    }

    private fun names() {
        for ((case, leftOut) in listOf("the same name" to "Left", "a name no input card has" to "Nobody")) {
            cards("left", "right", leftOut)
            stock(ItemStack(Items.SAND, 4))
            val older = order(Items.GLASS)
            val olderAt = fed(Items.SAND)
            val newer = order(Items.GLASS)
            check("two crafts of one recipe run in two machines ($case)", net.runUntil(4000) { left.count(Items.SAND) == 1 && right.count(Items.SAND) == 1 }) { "$older $newer ${state()}" }
            val (rightJob, leftJob) = if (olderAt === right) older to newer else newer to older
            right.make(Items.GLASS)
            check("an output goes to the craft on its line", net.runUntil(4000) { rightJob.done } && !leftJob.done, ::state)
            left.make(Items.GLASS)
            check("the other one gets its own, $case", net.runUntil(4000) { leftJob.done }, ::state)
        }
        cards("left", "right", rightOut = "left")
        stock(ItemStack(Items.SAND, 4))
        // Only one input card left, so the craft is on the right line.
        left.setItem(0, ItemStack(Items.COBBLESTONE))
        val job = order(Items.GLASS)
        net.runUntil(4000) { right.count(Items.SAND) == 1 }
        right.make(Items.GLASS)
        check("an output never goes to another line", net.runUntil(4000) { net.storage.count(Items.GLASS) == 1 } && !job.done, ::state)
        left.clearContent()
        second.push(Items.GLASS, 1)
        check("one without a name goes where it is needed", net.runUntil(4000) { job.done }, ::state)

        stock(ItemStack(Items.SAND, 4))
        left.setItem(0, ItemStack(Items.COBBLESTONE))
        val waiting = order(Items.GLASS)
        check("only the right line starts", net.runUntil(4000) { right.count(Items.SAND) == 1 }, ::state)
        left.clearContent()
        right.clearContent()
        TransferLine.during("left") { second.push(Items.GLASS, 1) }
        first.push(Items.DIRT, 64 * InterfaceHandler.ITEM_SLOTS / 2)
        check("half the slots are reserved", first.inside.items.used == InterfaceHandler.ITEM_SLOTS / 2, ::state)
        TransferLine.during("right") {
            check("surplus on the left cannot block the right line", first.push(Items.GLASS, 1) == 1, ::state)
        }
        check("the right craft finishes and the surplus is stored", net.runUntil(4000) { waiting.done && net.storage.count(Items.GLASS) == 2 }, ::state)
        cards("", "")
    }

    private fun fluids() = with(TestTanks) {
        stock()
        at(tankPos).put(0, Fluids.LAVA, 4000)
        net.run(30)
        val job = BlockCraftSubmitter.submit(level, net.nodePos, FluidRules.resource(Fluids.WATER), 250, ChannelFilter.All)
        net.runUntil(4000) { at(leftPos).count(Fluids.LAVA) + at(rightPos).count(Fluids.LAVA) == 1500 }
        val machine = listOf(leftPos, rightPos).map(::at).firstOrNull { it.count(Fluids.LAVA) == 1500 }
        check("fluid goes into a machine", machine != null) { "$job ${state()}" }
        for (pos in listOf(leftPos, rightPos)) {
            at(pos).empty()
            // Another 50 is surplus.
            if (at(pos) === machine) at(pos).put(0, Fluids.WATER, 300)
        }
        check("the fluid it makes goes to the craft and the surplus to storage", net.runUntil(4000) { job.done && at(tankPos).count(Fluids.WATER) == 300 } && machine?.count(Fluids.WATER) == 0) {
            "${job.done}, ${at(tankPos).count(Fluids.WATER)} stored, ${machine?.count(Fluids.WATER)} in the machine, ${first.inside.fluids.slots.map { it.content }}"
        }
        at(tankPos).empty()

        // Left over from before, as in a machine that ran out of power.
        at(tankPos).put(0, Fluids.LAVA, 4000)
        at(leftPos).put(1, Fluids.LAVA, 500)
        at(rightPos).put(1, Fluids.LAVA, 500)
        net.run(30)
        val waits = BlockCraftSubmitter.submit(level, net.nodePos, FluidRules.resource(Fluids.WATER), 250, ChannelFilter.All)
        net.run(2000)
        check("a machine with fluid left in it gets nothing more", at(leftPos).count(Fluids.LAVA) == 500 && at(rightPos).count(Fluids.LAVA) == 500)
        at(leftPos).empty()
        check("until it is gone", net.runUntil(4000) { at(leftPos).count(Fluids.LAVA) == 1500 })
        for (pos in listOf(leftPos, rightPos)) at(pos).empty()
        at(leftPos).put(0, Fluids.WATER, 250)
        check("and the craft ends", net.runUntil(4000) { waits.done })
        at(tankPos).empty()
    }

    private fun fullStorage() {
        stock(ItemStack(Items.SAND, 4))
        val job = order(Items.GLASS)
        val machine = fed(Items.SAND)
        for (slot in 0 until net.storage.containerSize) net.storage.setItem(slot, ItemStack(Items.BEDROCK, 64))
        val kinds = listOf(Items.DIRT, Items.GRAVEL, Items.CLAY, Items.ANDESITE, Items.DIORITE, Items.GRANITE, Items.TUFF, Items.CALCITE, Items.BASALT, Items.BLACKSTONE, Items.DEEPSLATE)
        val taken = kinds.sumOf { first.push(it, 1) }
        check("with storage full, only half of it fills up", taken == InterfaceHandler.ITEM_SLOTS / 2) { taken }
        net.run(50)
        check("and it keeps them", first.inside.items.used == taken, ::state)
        machine?.make(Items.GLASS)
        check("a craft still gets its output", net.runUntil(4000) { cpus.any { it.bufferState.contentsByItemId().keys.any { id -> "glass" in id } } || job.done }, ::state)

        net.reload(firstPos)
        check("what is inside is saved", first.inside.items.used == taken && first.interfaceHandler != null, ::state)
        net.storage.clearContent()
        check("and goes to storage once there is room", net.runUntil(100) { kinds.sumOf { net.storage.count(it) } == taken } && first.inside.isEmpty, ::state)
        net.runUntil(4000) { job.done }
    }

    private fun reloads() {
        stock(ItemStack(Items.SAND, 4))
        order(Items.GLASS)
        val machine = fed(Items.SAND)
        val at = cpus.single { it.isCrafting }.blockPos
        net.reload(at)
        net.reload(secondPos)
        net.run(6200)
        check("after a reload a craft has no time limit either", cpus.any { it.isCrafting }, ::state)
        machine?.make(Items.GLASS)
        check("and gets its output", net.runUntil(4000) { net.storage.count(Items.GLASS) == 1 && cpus.none { it.isCrafting } }, ::state)

        val older = order(Items.GLASS)
        val next = fed(Items.SAND)
        val cpu = cpus.single { it.isCrafting }
        val younger = order(Items.GLASS)
        check("both CPUs wait for glass", net.runUntil(4000) { left.count(Items.SAND) == 1 && right.count(Items.SAND) == 1 }, ::state)
        setFormed(cpu, false)
        next?.make(Items.GLASS)
        net.run(500)
        check("the older CPU keeps its place while missing a part", !younger.done && first.inside.items.used + second.inside.items.used == 1 && net.storage.count(Items.GLASS) == 1, ::state)
        setFormed(cpu, true)
        check("the older craft gets its output when the CPU is whole", net.runUntil(4000) { older.done } && !younger.done, ::state)
        for (at in listOf(left, right)) if (at.count(Items.SAND) > 0) at.make(Items.GLASS)
        check("the next output goes to the younger craft", net.runUntil(4000) { younger.done && net.storage.count(Items.GLASS) == 3 }, ::state)
    }

    private fun setFormed(cpu: CraftingCoreBlockEntity, formed: Boolean) {
        val at = if (cpu.blockPos == secondCpu) secondCpu.south() else net.origin.east(5)
        if (formed) SmokeScenarios.place(level, at, ModBlocks.CRAFTING_STORAGE.defaultBlockState()) else level.removeBlock(at, false)
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
    }

    private fun cancelled() {
        stock(ItemStack(Items.SAND, 4))
        order(Items.GLASS)
        val machine = fed(Items.SAND)
        cpus.single { it.isCrafting }.cancelJob()
        machine?.make(Items.GLASS)
        check("the output of a cancelled craft goes to storage", net.runUntil(4000) { net.storage.count(Items.GLASS) == 1 }, ::state)
        val job = order(Items.STONE)
        check("its input card is free again", job is BlockCraftSubmitter.Result.Failed || fed(Items.COBBLESTONE) != null) { "$job ${state()}" }
        stock(ItemStack(Items.SAND, 4))
        val next = order(Items.GLASS, 2)
        val done = net.runUntil(4000) {
            for (at in listOf(left, right)) at.count(Items.SAND).let { if (it > 0) at.make(Items.GLASS, it) }
            next.done
        }
        check("and the next craft runs", done, ::state)
    }

    private fun broken() {
        stock(*Array(net.storage.containerSize) { ItemStack(Items.BEDROCK, 64) })
        second.push(Items.DIRT, 20)
        net.run(5)
        level.destroyBlock(secondPos, false)
        val dropped = level.getEntitiesOfClass(ItemEntity::class.java, AABB(secondPos).inflate(3.0)).filter { it.item.item === Items.DIRT }
        check("a broken handler drops its items", dropped.sumOf { it.item.count } == 20) { dropped }
        dropped.forEach { it.discard() }
        net.storage.clearContent()
    }

    companion object {
        fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) = with(InterfaceChecks(server, level, origin)) {
            build()
            settings()
            leftovers()
            shared()
            slowMachine()
            fullMachines()
            refill()
            names()
            fluids()
            fullStorage()
            reloads()
            cancelled()
            broken()
            clear()
        }

        /** A craft that is still in its machine when the server stops. */
        fun leave(server: MinecraftServer, level: ServerLevel, origin: BlockPos) = with(InterfaceChecks(server, level, origin)) {
            build()
            cards("left", "right")
            stock(ItemStack(Items.SAND, 1))
            order(Items.GLASS)
            check("a craft is in its machine when the server stops", fed(Items.SAND) != null, ::state)
        }

        fun reloaded(server: MinecraftServer, level: ServerLevel, origin: BlockPos) = with(InterfaceChecks(server, level, origin)) {
            net.resume()
            check("reload: the handler is still an Interface Handler", first.interfaceHandler != null && first.parallelMode == ParallelMode.PER_INPUT_CARD)
            net.run(50)
            val machine = listOf(left, right).firstOrNull { it.count(Items.SAND) == 1 }
            // On a third run it is long done.
            if (machine != null) {
                check("reload: the craft goes on", cpus.count { it.isCrafting } == 1, ::state)
                machine.make(Items.GLASS)
            }
            check("reload: and gets its output", net.runUntil(4000) { net.storage.count(Items.GLASS) == 1 && cpus.none { it.isCrafting } }, ::state)
        }
    }
}
