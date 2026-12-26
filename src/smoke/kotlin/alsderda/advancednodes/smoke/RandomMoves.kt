package alsderda.advancednodes.smoke

import alsderda.advancednodes.antenna.AntennaLinks
import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.card.TransferMode
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.card.TransferType
import alsderda.advancednodes.smoke.TestTanks.count
import alsderda.advancednodes.smoke.TestTanks.put
import damien.nodeworks.block.entity.ExportChestBlockEntity
import damien.nodeworks.block.entity.ImportChestBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.card.CardChannel
import damien.nodeworks.card.StorageCard
import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.card.TransferCard
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.script.CardHandle
import damien.nodeworks.platform.ResourceKind
import damien.nodeworks.script.NetworkInventoryCache
import damien.nodeworks.script.NetworkRateLimits
import damien.nodeworks.script.NetworkStorageHelper
import damien.nodeworks.script.ScriptEngine
import damien.nodeworks.script.ServerPolicy
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.AbstractCauldronBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.ChestBlock
import net.minecraft.world.level.block.LayeredCauldronBlock
import net.minecraft.world.level.block.entity.FurnaceBlockEntity
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity
import net.minecraft.world.level.block.state.properties.ChestType
import net.minecraft.world.level.material.Fluid
import net.minecraft.world.level.material.Fluids
import kotlin.random.Random

/** Transfer Cards of both kinds and importers that move items and fluids while contents, cards and blocks change. Nothing
 *  may get lost, a stock may not go over its amount, and in the end no card may have left what it could still move. */
internal class RandomMoves(server: MinecraftServer, private val level: ServerLevel, origin: BlockPos) {
    private val net = LiveNetwork(server, level, origin).also { it.build(cpu = false) }
    private val stores = level.getBlockEntity(origin.east()) as NodeBlockEntity
    private val storeSides = listOf(Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH)
    private val targetSides = listOf(Direction.UP, Direction.DOWN, Direction.NORTH)
    private val storePlaces = storeSides.map { origin.east().relative(it) }
    private val places = storePlaces + targetSides.map { net.nodePos.relative(it) }

    /** Each can be the other half of a chest beside it. */
    private val halves = listOf(origin.east(2).below(), origin.east(2).north())
    private val importPos = origin.west()
    private val exportPos = origin.above()
    private val meNode = origin.north()
    private val me: Ae2Store? = if (AntennaLinks.available) Ae2Store(level, meNode).also { it.build(net) } else null
    private val containers = places + halves + importPos + exportPos

    init {
        level.setBlockAndUpdate(importPos, ModBlocks.IMPORT_CHEST.defaultBlockState())
        level.setBlockAndUpdate(exportPos, ModBlocks.EXPORT_CHEST.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, origin)
        net.run(3)
    }

    private val importer get() = level.getBlockEntity(importPos) as ImportChestBlockEntity
    private val exporter get() = level.getBlockEntity(exportPos) as ExportChestBlockEntity

    /** What the card on a side does, to see for itself whether anything is left to do. */
    private class Job(val moves: (ItemStack) -> Boolean, val pours: (String) -> Boolean, val out: Boolean, val stock: TransferSettings?, val channel: DyeColor?)

    private val jobs = HashMap<Direction, Job>()

    fun round(random: Random): String? {
        val before = ServerPolicy.current
        ServerPolicy.update(before.copy(
            transferCardSearchMicrosPerTick = listOf(1, 100, 100).random(random),
            maxItemsPerPresetRun = listOf(10L, 70L, 8192L, 8192L).random(random),
        ))
        try {
            return play(random)
        } finally { ServerPolicy.update(before) }
    }

    private fun play(random: Random): String? {
        val log = ArrayList<String>()
        fun wrong(what: String) = "$what\n${log.joinToString("\n")}"
        clear()
        val types = if (random.nextInt(3) == 0) 40 else 2
        for ((i, place) in places.withIndex()) place(random, place, types, log, "block $i")
        for (side in storeSides) for (slot in 0..random.nextInt(2)) stores.setStack(side, slot, storageCard(random).also { log += "store $side $slot: ${it.components.get(DataComponents.CUSTOM_DATA)}" })
        if (random.nextInt(3) == 0) net.node.setStack(Direction.UP, 1, storageCard(random).also { log += "store on a target: ${it.components.get(DataComponents.CUSTOM_DATA)}" })
        for ((i, side) in targetSides.withIndex()) {
            net.node.setStack(side, 2, ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("target $i")) })
            card(random, side, log)
        }
        if (random.nextInt(3) == 0) for (half in halves) double(random, half, log)
        fill(random, importer, types)
        importer.channel = channel(random)
        importer.roundRobin = random.nextBoolean()
        importer.tickInterval = random.nextInt(1, 8)
        exporter.channel = channel(random)
        exporter.filterRules = List(random.nextInt(3)) { RULES.random(random) }
        exporter.tickInterval = random.nextInt(1, 8)
        // Into storage, where it takes from too, so it never comes to an end.
        exporter.pushFace = if (random.nextInt(4) == 0) Direction.EAST else null
        log += "import chest on ${importer.channel}, round robin ${importer.roundRobin}; export chest on ${exporter.channel}, ${exporter.filterRules}, to ${exporter.pushFace}"
        if (me != null) {
            repeat(random.nextInt(20)) { me.put(stack(random, types)) }
            for (fluid in FLUIDS) if (random.nextBoolean()) me.put(fluid, random.nextInt(1, 3000).toLong())
            val node = level.getBlockEntity(meNode) as NodeBlockEntity
            if (random.nextInt(3) > 0) node.setStack(Direction.UP, 0, storageCard(random).also { log += "ME store: ${it.components.get(DataComponents.CUSTOM_DATA)}" })
        }
        net.run(1)
        net.recount()
        val script = if (random.nextInt(2) == 0) script(random).also { log += it } else null
        val said = ArrayList<String>()
        val engine = script?.let { ScriptEngine(level, net.nodePos, net.nodePos) { text, error -> if ("MISMATCH" in text || error && REFUSED.none { it in text }) said += text } }
        NetworkRateLimits.clearAll()
        if (engine?.start(mapOf("main" to script)) == false) return wrong("the script didn't start: $said")
        try {
            repeat(random.nextInt(5, 80)) {
                if (random.nextInt(6) == 0) {
                    change(random, types, log)?.let { off -> return wrong("tick $it: $off") }
                    net.recount()
                }
                val had = contents()
                val stocks = stocks()
                engine?.tick(PlatformServices.modState.tickCount)
                net.run(1)
                if (said.isNotEmpty()) return wrong("tick $it: ${said.first()}")
                differences(had, contents())?.let { off -> return wrong("tick $it: $off") }
                // An ME network lists what moved a little later, and not every move is told of.
                if (me == null && engine == null && exporter.pushFace == null) miscounted()?.let { off -> return wrong("tick $it: $off") }
                for ((side, held) in stocks) {
                    val job = jobs[side] ?: continue
                    val now = held(side, job)
                    if (engine == null && exporter.pushFace == null && (side != Direction.UP || net.node.getStack(side, 1).isEmpty) && now > maxOf(held, job.stock!!.entries[0].amount.toLong())) return wrong("tick $it: $side was to stock ${job.stock.entries[0]}, had $held and now $now")
                }
            }
        } finally { engine?.stop() }
        val had = contents()
        if (exporter.pushFace == null) {
            net.run(100)
            var quiet = 0
            while (left() != null) {
                // An item that was refused for long is only offered again after a while.
                if (quiet >= 1300) return wrong(left()!!)
                val before = layout()
                net.run(100)
                quiet = if (layout() == before) quiet + 100 else 0
            }
        }
        differences(had, contents())?.let { return wrong("while it settled: $it") }
        exporter.pushFace = null
        exporter.filterRules = emptyList()
        for (side in targetSides) net.node.setStack(side, 0, ItemStack.EMPTY)
        importer.clearContent()
        // Two reads at most keep a count that just changed.
        net.run(65)
        return miscounted()?.let(::wrong)
    }

    fun end() {
        clear()
        for (place in containers) level.removeBlock(place, false)
        me?.remove()
        net.clear()
    }

    private fun clear() {
        jobs.clear()
        for (side in Direction.entries) for (slot in 0 until NodeBlockEntity.SLOTS_PER_SIDE) {
            stores.setStack(side, slot, ItemStack.EMPTY)
            net.node.setStack(side, slot, ItemStack.EMPTY)
        }
        for (place in places + halves) remove(place)
        importer.clearContent()
        exporter.clearContent()
        if (me != null) {
            (level.getBlockEntity(meNode) as NodeBlockEntity).setStack(Direction.UP, 0, ItemStack.EMPTY)
            me.clear()
        }
    }

    private fun remove(place: BlockPos) {
        (level.getBlockEntity(place) as? Container)?.clearContent()
        level.removeBlock(place, false)
    }

    private fun place(random: Random, place: BlockPos, types: Int, log: MutableList<String>, name: String) {
        remove(place)
        val block: Block = BLOCKS.random(random)
        if (isTank(block)) TestTanks.set(place, TestTanks.Tank(listOf(3000, TestTanks.CAPACITY).random(random)).also {
            for ((slot, fluid) in FLUIDS.withIndex()) it.put(slot, fluid, random.nextInt(3000))
        })
        level.setBlockAndUpdate(place, if (block === Blocks.WATER_CAULDRON) block.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 3) else block.defaultBlockState())
        val full = (level.getBlockEntity(place) as? Container)?.let { fill(random, it, types) }
        log += "$name at $place: $block${if (full == true) ", full" else ""}"
    }

    private fun fill(random: Random, container: Container, types: Int): Boolean {
        val full = random.nextInt(3) == 0
        for (slot in 0 until container.containerSize) if (full || random.nextInt(4) == 0) put(container, slot, stack(random, types))
        return full
    }

    private fun double(random: Random, half: BlockPos, log: MutableList<String>) {
        val east = random.nextBoolean()
        val other = if (east) half.east() else half.west()
        remove(other)
        val chest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH)
        level.setBlockAndUpdate(half, chest.setValue(ChestBlock.TYPE, if (east) ChestType.LEFT else ChestType.RIGHT))
        level.setBlockAndUpdate(other, chest.setValue(ChestBlock.TYPE, if (east) ChestType.RIGHT else ChestType.LEFT))
        for (at in listOf(half, other)) fill(random, level.getBlockEntity(at) as Container, 2)
        log += "a double chest at $other"
    }

    private fun channel(random: Random): ChannelFilter = if (random.nextInt(3) == 0) ChannelFilter.Color(COLORS.random(random)) else ChannelFilter.All

    private fun put(container: Container, slot: Int, stack: ItemStack) {
        // Any item can be what a furnace made.
        val fits = when (container) {
            is ShulkerBoxBlockEntity -> stack.item !== Items.SHULKER_BOX
            is FurnaceBlockEntity -> slot == 2 || container.canPlaceItem(slot, stack)
            else -> container.canPlaceItem(slot, stack)
        }
        if (fits) container.setItem(slot, stack)
    }

    private fun stack(random: Random, types: Int): ItemStack {
        val stack = ItemStack(THINGS.random(random))
        stack.count = random.nextInt(1, stack.maxStackSize + 1)
        if (stack.item === Items.COBBLESTONE) random.nextInt(types).let { if (it > 0) stack.set(DataComponents.CUSTOM_NAME, Component.literal("named $it")) }
        return stack
    }

    private fun storageCard(random: Random) = ItemStack(ModItems.STORAGE_CARD).also {
        if (random.nextBoolean()) {
            StorageCard.setFilterRules(it, List(random.nextInt(1, 3)) { RULES.random(random) })
            if (random.nextBoolean()) StorageCard.setFilterMode(it, StorageCard.Companion.FilterMode.DENY)
        }
        CardChannel.set(it, COLORS.random(random))
        StorageCard.setPriority(it, random.nextInt(3))
    }

    private fun card(random: Random, side: Direction, log: MutableList<String>) {
        jobs.remove(side)
        val channel = if (random.nextInt(3) == 0) COLORS.random(random) else null
        val card = when (random.nextInt(5)) {
            0 -> ItemStack.EMPTY
            1 -> ItemStack(ModItems.TRANSFER_CARD).also {
                val export = random.nextBoolean()
                val rules = List(random.nextInt(if (export) 1 else 0, 3)) { RULES.random(random) }
                TransferCard.setMode(it, if (export) TransferCard.Companion.Mode.EXPORT else TransferCard.Companion.Mode.IMPORT)
                TransferCard.setFilterRules(it, rules)
                TransferCard.setRoundRobin(it, random.nextBoolean())
                TransferCard.setTickInterval(it, random.nextInt(1, 8))
                val registries = level.registryAccess()
                jobs[side] = Job(
                    { stack -> rules.isEmpty() || rules.any { rule -> CardHandle.matchesFilter(stack, rule, registries) } },
                    { fluid -> rules.isEmpty() || rules.any { rule -> CardHandle.matchesFilter(fluid, ResourceKind.FLUID, rule) } },
                    !export, null, channel,
                )
            }
            else -> {
                val mode = TransferMode.entries.random(random)
                val entries = List(random.nextInt(if (mode == TransferMode.EXTRACT) 0 else 1, if (mode == TransferMode.STOCK) 2 else 4)) {
                    val amount = random.nextInt(1, 300)
                    if (random.nextBoolean()) TransferSettings.Entry(ItemStackTemplate(THINGS.random(random)), amount)
                    else RULES.random(random).let { rule -> TransferSettings.Entry(rule, if (TransferType.of(rule) == TransferType.FLUID) amount * 20 else amount) }
                }
                val settings = TransferSettings(
                    mode, interval = random.nextInt(1, 8), roundRobin = random.nextBoolean(), entries = entries,
                    types = if (random.nextBoolean()) TransferType.entries.toSet() else TransferSettings.DEFAULT_TYPES,
                )
                val registries = level.registryAccess()
                val items = entries.map { it.matcher(registries) }
                val fluids = entries.filter { it.isFluid }.map { it.fluidMatcher(registries) }
                val all = entries.isEmpty() && mode == TransferMode.EXTRACT
                jobs[side] = Job(
                    { stack -> TransferType.ITEM in settings.types && (all || items.any { it(stack) }) },
                    { fluid -> TransferType.FLUID in settings.types && (all || fluids.any { it(fluid) }) },
                    mode == TransferMode.EXTRACT, settings.takeIf { mode == TransferMode.STOCK && entries.isNotEmpty() }, channel,
                )
                TransferChecks.card(settings)
            }
        }
        if (channel != null && !card.isEmpty) CardChannel.set(card, channel, storeWhite = true)
        log += "card at $side on $channel: ${TransferSettings.of(card)} ${card.components.get(DataComponents.CUSTOM_DATA)} ${card.item}"
        net.node.setStack(side, 0, card)
    }

    private fun script(random: Random) = List(random.nextInt(1, 4)) {
        val every = random.nextInt(1, 5)
        when (random.nextInt(4)) {
            0 -> stocker(random) + ":every($every):start()"
            1 -> byHand(random)
            else -> importer(random) + ":every($every):start()"
        }
    }.joinToString("\n")

    private fun stocker(random: Random): String {
        val from = listOf("network", "'target 0', network:channel('blue')", "'target 1', 'target 0'").random(random)
        val what = if (random.nextBoolean()) "" else ":filter('${RULES.random(random)}')"
        return "stocker:from($from):to('target 2')$what:keep(${random.nextInt(1, 300)})"
    }

    /** Every move has to be as big as it says. */
    private fun byHand(random: Random): String {
        val (source, target) = (0..2).shuffled(random)
        fun block(number: Int) = "network:get('target $number')" + listOf("", "", ":face('${listOf("top", "bottom", "north").random(random)}')", ":slots(1, 2, 3)").random(random)
        val from = listOf("network", "network:channel('red')", block(source)).random(random)
        val to = if (random.nextInt(4) == 0) "network" else block(target)
        // What moves from one part of a block to another doesn't add to it.
        val tells = if (to == "network") "target" in from && source != 0 else "target" in from || target != 0
        val how = if (random.nextBoolean()) "insert" else "tryInsert"
        val most = random.nextInt(1, 200)
        return """
            scheduler:tick(function()
              local from, to = $from, $to
              for _, items in from:findEach('${RULES.random(random)}') do
                local asked, before = math.min(items.count, $most), to:count(items.id)
                local ok, moved = pcall(function() return to:$how(items, $most) end)
                if not ok then
                  if not string.find(tostring(moved), 'same network storage', 1, true) then print('MISMATCH ' .. tostring(moved)) end
                else
                  if moved == true then moved = asked elseif moved == false then moved = 0 end
                  local went = to:count(items.id) - before
                  if went ~= moved and $tells then print('MISMATCH ' .. items.id .. ' said ' .. moved .. ', went ' .. went .. ' of ' .. asked) end
                end
              end
            end)
        """.trimIndent()
    }

    private fun importer(random: Random): String {
        fun end() = listOf("network", "'target ${random.nextInt(3)}'", "network:channel('red')").random(random)
        val from = end()
        val to = List(random.nextInt(1, 4)) { if (from == "network") "'target ${random.nextInt(3)}'" else end() }.joinToString()
        val how = listOf("", ":roundrobin(${random.nextInt(1, 20)})", ":roundrobin(${random.nextInt(1, 20)}, 'lazy')", ":roundrobin(${random.nextInt(1, 20)}, 'forced')").random(random)
        val what = if (random.nextBoolean()) "" else ":filter('${RULES.random(random)}')"
        return "importer:from($from):to($to)$how$what"
    }

    /** What went missing meanwhile. */
    private fun change(random: Random, types: Int, log: MutableList<String>): String? {
        val place = places.random(random)
        when (random.nextInt(9)) {
            0, 1, 2 -> (level.getBlockEntity(place) as? Container)?.let {
                log += "other contents at $place"
                repeat(random.nextInt(1, 9)) { _ -> put(it, random.nextInt(it.containerSize), if (random.nextBoolean()) stack(random, types) else ItemStack.EMPTY) }
                it.setChanged()
            }
            3 -> if (isTank(level.getBlockState(place).block)) {
                log += "other fluids at $place"
                val slot = random.nextInt(2)
                TestTanks.at(place).put(slot, FLUIDS[slot], random.nextInt(3000))
            }
            4 -> place(random, place, types, log, "new block")
            5 -> card(random, targetSides.random(random), log)
            6 -> {
                val side = storeSides.random(random)
                log += "other card at $side"
                stores.setStack(side, 0, if (random.nextBoolean()) storageCard(random) else ItemStack.EMPTY)
            }
            7 -> { log += "the node loads anew"; net.reload(net.nodePos) }
            8 -> {
                log += "a pause"
                val had = contents()
                net.run(random.nextInt(50))
                return differences(had, contents())
            }
        }
        return null
    }

    private fun isTank(block: Block) = block === Blocks.SPONGE || block === TestTanks.MACHINE

    /** A cauldron only moves whole buckets. */
    private fun fluids(place: BlockPos): Map<Fluid, Long>? {
        val block = level.getBlockState(place).block
        return when {
            isTank(block) -> FLUIDS.associateWith { TestTanks.at(place).count(it).toLong() }
            block === Blocks.LAVA_CAULDRON -> mapOf(Fluids.LAVA to 1000L)
            block === Blocks.WATER_CAULDRON -> mapOf(Fluids.WATER to 1000L)
            else -> null
        }
    }

    private fun contents(): Map<Any, Long> {
        val all = HashMap<Any, Long>()
        me?.each({ stack, count -> all.merge(stack.item to stack.componentsPatch, count, Long::plus) }, { fluid, count -> all.merge(fluid, count, Long::plus) })
        for (place in containers) {
            (level.getBlockEntity(place) as? Container)?.let {
                for (slot in 0 until it.containerSize) it.getItem(slot).let { stack -> if (!stack.isEmpty) all.merge(stack.item to stack.componentsPatch, stack.count.toLong(), Long::plus) }
            }
            for ((fluid, amount) in fluids(place).orEmpty()) all.merge(fluid, amount, Long::plus)
        }
        return all
    }

    private fun layout(): List<Any> = containers.map { place ->
        val items = (level.getBlockEntity(place) as? Container)?.let { box -> List(box.containerSize) { box.getItem(it).let { stack -> Triple(stack.item, stack.componentsPatch, stack.count) } } }
        items to fluids(place)
    }

    private fun differences(before: Map<Any, Long>, after: Map<Any, Long>): String? =
        (before.keys + after.keys).filter { (before[it] ?: 0L) != (after[it] ?: 0L) }.takeIf { it.isNotEmpty() }?.joinToString { "$it ${before[it]} -> ${after[it]}" }

    private fun stocks() = jobs.filterValues { it.stock != null }.mapValues { (side, job) -> held(side, job) }

    private fun held(side: Direction, job: Job): Long {
        val pos = net.nodePos.relative(side)
        val entry = job.stock!!.entries[0]
        val storage = PlatformServices.storage
        return if (entry.isFluid) storage.getFluidStorage(level, pos, side.opposite)?.let { storage.countFluid(it, entry.fluidMatcher(level.registryAccess())) } ?: 0L
            else storage.getItemStorage(level, pos, side.opposite)?.let { storage.countStacksByPredicate(it, entry.matcher(level.registryAccess())) } ?: 0L
    }

    /** Something a card could still move. */
    private fun left(): String? {
        val storage = PlatformServices.storage
        val network = NetworkDiscovery.discoverNetwork(level, net.nodePos)
        for ((side, job) in jobs) {
            val pos = net.nodePos.relative(side)
            val items = storage.getItemStorage(level, pos, side.opposite)
            val tank = storage.getFluidStorage(level, pos, side.opposite)
            if (job.stock != null && held(side, job) >= job.stock.entries[0].amount) continue
            for (card in network.storageCards) {
                val cap = card.capability as StorageSideCapability
                if (cap.adjacentPos == pos || (job.channel != null && card.channel != job.channel)) continue
                val stored = NetworkStorageHelper.getStorage(level, card)
                if (items != null && stored != null) {
                    val (from, to) = if (job.out) items to stored else stored to items
                    val found = storage.peekStack(from, { stack ->
                        job.moves(stack) && (!job.out || cap.acceptsItem(stack, level.registryAccess())) && storage.simulateInsertStack(to, stack.copyWithCount(1)) > 0L
                    }, null)
                    if (found != null) return "the card at $side left $found, ${if (job.out) "which ${cap.adjacentPos} would take" else "which is at ${cap.adjacentPos}"}"
                }
                val storedFluid = NetworkStorageHelper.getFluidStorage(level, card)
                if (tank != null && storedFluid != null) {
                    val (from, to) = if (job.out) tank to storedFluid else storedFluid to tank
                    for (fluid in storage.findAllFluidInfo(from, job.pours)) {
                        if (job.out && !NetworkStorageHelper.acceptsFluid(card, fluid.fluidId)) continue
                        // A cauldron only moves whole buckets, which not every split of the fluid leaves.
                        if (listOf(pos, cap.adjacentPos).any { level.getBlockState(it).block is AbstractCauldronBlock }) continue
                        if (storage.simulateInsertFluid(to, fluid.fluidId, 1L) > 0L) return "the card at $side left $fluid, storage is at ${cap.adjacentPos}"
                    }
                }
            }
        }
        for (card in network.storageCards) {
            val cap = card.capability as StorageSideCapability
            val stored = NetworkStorageHelper.getStorage(level, card) ?: continue
            if (importer.channel.matches(card.channel)) for (slot in 0 until importer.containerSize) {
                val stack = importer.getItem(slot)
                if (!stack.isEmpty && cap.acceptsItem(stack, level.registryAccess()) && storage.simulateInsertStack(stored, stack.copyWithCount(1)) > 0L) return "the import chest kept $stack, which ${cap.adjacentPos} would take"
            }
            if (exporter.channel.matches(card.channel)) {
                val found = storage.peekStack(stored, { stack ->
                    exporter.filterRules.any { CardHandle.matchesFilter(stack, it, level.registryAccess()) } &&
                        (0 until exporter.containerSize).map(exporter::getItem).any { it.isEmpty || (it.count < it.maxStackSize && ItemStack.isSameItemSameComponents(it, stack)) }
                }, null)
                if (found != null) return "the export chest left $found at ${cap.adjacentPos}"
            }
        }
        return null
    }

    /** What the moves reported has to add up, without reading storage again. */
    private fun miscounted(): String? {
        // Its sides show different slots.
        if (places.any { level.getBlockState(it).`is`(Blocks.FURNACE) }) return null
        val network = NetworkDiscovery.discoverNetwork(level, net.nodePos)
        val cache = NetworkInventoryCache.getOrCreate(level, net.origin)
        for (item in THINGS.distinct()) {
            val id = BuiltInRegistries.ITEM.getKey(item).toString()
            for (color in COLORS + null) {
                val real = NetworkStorageHelper.countItems(level, network, { it.`is`(item) }, color?.let(ChannelFilter::Color) ?: ChannelFilter.All)
                val counted = if (color == null) cache.count(id) else cache.channelCount(color, id)
                if (counted != real) return "$real $id on ${color ?: "all channels"}, but $counted counted"
            }
        }
        for (fluid in FLUIDS) {
            val id = FluidRules.resource(fluid).id
            val real = NetworkStorageHelper.countFluid(level, network, { it == id })
            if (cache.fluidAmount(id) != real) return "$real $id, but ${cache.fluidAmount(id)} counted"
        }
        return null
    }

    private companion object {
        val COLORS = listOf(DyeColor.WHITE, DyeColor.RED, DyeColor.BLUE)
        val FLUIDS: List<Fluid> = listOf(Fluids.WATER, Fluids.LAVA)

        /** Nothing a furnace burns, or it would use it up. */
        val THINGS: List<Item> = listOf(Items.COBBLESTONE, Items.COBBLESTONE, Items.DIRT, Items.ENDER_PEARL, Items.IRON_SWORD, Items.SHULKER_BOX)
        val BLOCKS = listOf(Blocks.BARREL, Blocks.BARREL, Blocks.CHEST, Blocks.FURNACE, Blocks.SHULKER_BOX, Blocks.SPONGE, TestTanks.MACHINE, TestTanks.MACHINE,
            Blocks.CAULDRON, Blocks.LAVA_CAULDRON, Blocks.WATER_CAULDRON)
        /** What a script is told of when a move or a block isn't to be had. */
        val REFUSED = listOf("moved nothing", "back into the same network storage", "error log rate-limited")
        val RULES = listOf(
            "*", "\$item:*", "\$fluid:*", "\$fluid:minecraft:water", "\$fluid:minecraft:lava", "#minecraft:swords", "/.*e.*/",
            "minecraft:cobblestone", "minecraft:dirt", "minecraft:ender_pearl", "minecraft:*",
        )
    }
}
