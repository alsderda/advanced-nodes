package alsderda.advancednodes.smoke

import alsderda.advancednodes.node.AdvancedNodeBlockEntity
import alsderda.advancednodes.smoke.LiveNetwork.Companion.count
import alsderda.advancednodes.smoke.SmokeScenarios.check
import alsderda.advancednodes.upgrade.BlockUpgrade
import com.mojang.authlib.GameProfile
import damien.nodeworks.Nodeworks
import damien.nodeworks.block.BreakerBlock
import damien.nodeworks.block.PlacerBlock
import damien.nodeworks.block.UserBlock
import damien.nodeworks.block.entity.BreakerBlockEntity
import damien.nodeworks.block.entity.NetworkControllerBlockEntity
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.PlacerBlockEntity
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity
import damien.nodeworks.block.entity.TerminalBlockEntity
import damien.nodeworks.block.entity.UserBlockEntity
import damien.nodeworks.block.entity.VariableBlockEntity
import damien.nodeworks.entity.GrappleBeamHookEntity
import damien.nodeworks.item.GrappleBeamSessions
import damien.nodeworks.network.Connectable
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NetworkIds
import damien.nodeworks.network.NodeConnectionHelper
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.registry.ModItems
import damien.nodeworks.script.BreakerHandle
import damien.nodeworks.script.LuaExecGate
import damien.nodeworks.script.RecipeIngredient
import damien.nodeworks.script.ScriptEngine
import damien.nodeworks.shadow.luaj.vm2.LuaValue
import damien.nodeworks.shadow.luaj.vm2.lib.OneArgFunction
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.Difficulty
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.boss.wither.WitherBoss
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.alchemy.PotionContents
import net.minecraft.world.item.alchemy.Potions
import net.minecraft.world.item.component.ItemContainerContents
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.WitherSkullBlock
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.event.level.BlockEvent
import java.util.UUID
import java.util.function.Consumer

/** Placers and Users, which take one item out of storage and act on the world with it. */
internal object DeviceChecks {
    fun run(server: MinecraftServer, level: ServerLevel, origin: BlockPos) {
        val net = LiveNetwork(server, level, origin)
        net.build(cpu = false)
        shulkerBox(net)
        wholeBlocks(net)
        buckets(net)
        sharedHand(net)
        breakerDrops(net)
        reloadedHandler(net)
        blownUp(net)
        undonePlacement(net)
        cutOffAtTheEdge(net)
        focusUnload(net)
        settings()
        grapple(net)
        net.clear()
    }

    private fun shulkerBox(net: LiveNetwork) {
        val level = net.level
        SmokeScenarios.place(level, net.freePos, ModBlocks.PLACER.defaultBlockState().setValue(PlacerBlock.FACING, Direction.WEST))
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val placer = level.getBlockEntity(net.freePos) as PlacerBlockEntity
        val full = ItemStack(Items.SHULKER_BOX).also {
            it.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(listOf(ItemStack(Items.DIAMOND, 7))))
        }
        fun placed(how: String, place: () -> Unit) {
            level.setBlock(placer.targetPos, Blocks.AIR.defaultBlockState(), 3)
            net.storage.clearContent()
            net.storage.setItem(0, full.copy())
            place()
            val box = level.getBlockEntity(placer.targetPos) as? Container
            check("a Placer places a shulker box with what is in it $how", box?.count(Items.DIAMOND) == 7 && net.storage.isEmpty) {
                "${level.getBlockState(placer.targetPos)} with ${box?.count(Items.DIAMOND)} diamonds, ${net.storage.getItem(0)} in storage"
            }
        }
        placed("on its own") {
            placer.redstoneMode = PlacerBlockEntity.REDSTONE_LOW
            net.runUntil(60) { !level.getBlockState(placer.targetPos).isAir }
            placer.redstoneMode = PlacerBlockEntity.REDSTONE_IGNORED
        }
        placed("from a script") {
            val engine = ScriptEngine(level, net.nodePos, net.nodePos) { _, _ -> }
            engine.start(mapOf("main" to "network:get('placer_1'):place('minecraft:shulker_box')"))
            engine.stop()
        }

        level.setBlock(placer.targetPos, Blocks.AIR.defaultBlockState(), 3)

        // A sapling can't stand on air, and the storage it is in would not take a new one.
        val node = level.getBlockEntity(net.origin.east()) as NodeBlockEntity
        node.setStack(Direction.UP, 0, FluidChecks.storageCard("minecraft:dirt"))
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.OAK_SAPLING))
        val out = ArrayList<String>()
        val engine = ScriptEngine(level, net.nodePos, net.nodePos) { message, _ -> out += message }
        engine.start(mapOf("main" to "print(network:get('placer_1'):place('minecraft:oak_sapling'))"))
        engine.stop()
        check("a block that can't be placed goes back where it was", net.storage.count(Items.OAK_SAPLING) == 1 && level.getBlockState(placer.targetPos).isAir) {
            "${net.storage.count(Items.OAK_SAPLING)} saplings in storage, ${level.getBlockState(placer.targetPos)}, printed $out"
        }
        node.setStack(Direction.UP, 0, ItemStack(ModItems.STORAGE_CARD))

        level.removeBlock(net.freePos, false)
        net.storage.clearContent()
    }

    /** What a Placer makes of blocks that are more than one block, or need something to stand on. */
    private fun wholeBlocks(net: LiveNetwork) {
        val level = net.level
        SmokeScenarios.place(level, net.freePos, ModBlocks.PLACER.defaultBlockState().setValue(PlacerBlock.FACING, Direction.WEST))
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val placer = level.getBlockEntity(net.freePos) as PlacerBlockEntity
        val at = placer.targetPos
        fun clear() {
            for (pos in listOf(at.above(), at, at.below())) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2)
            net.storage.clearContent()
        }
        val ways = mapOf<String, (Item) -> Unit>(
            "on its own" to {
                placer.redstoneMode = PlacerBlockEntity.REDSTONE_LOW
                net.run(25)
                placer.redstoneMode = PlacerBlockEntity.REDSTONE_IGNORED
            },
            "from a script" to { item ->
                val engine = ScriptEngine(level, net.nodePos, net.nodePos) { _, _ -> }
                engine.start(mapOf("main" to "network:get('placer_1'):place('${BuiltInRegistries.ITEM.getKey(item)}')"))
                engine.stop()
            },
        )
        for ((how, place) in ways) {
            fun after(item: Item, ground: Block): String {
                clear()
                level.setBlock(at.below(), ground.defaultBlockState(), 3)
                net.storage.setItem(0, ItemStack(item))
                place(item)
                return "${level.getBlockState(at)}, ${level.getBlockState(at.above())} above, ${net.storage.getItem(0)} in storage"
            }
            var state = after(Items.OAK_DOOR, Blocks.STONE)
            check("a Placer places a whole door $how", level.getBlockState(at).`is`(Blocks.OAK_DOOR) && level.getBlockState(at.above()).`is`(Blocks.OAK_DOOR) && net.storage.isEmpty) { state }
            state = after(Items.POPPY, Blocks.STONE)
            check("a Placer keeps a flower without soil $how", level.getBlockState(at).isAir && net.storage.count(Items.POPPY) == 1) { state }
            state = after(Items.LILY_PAD, Blocks.WATER)
            check("a Placer places a lily pad $how", level.getBlockState(at).`is`(Blocks.LILY_PAD) && net.storage.isEmpty) { state }
            state = after(Items.POWDER_SNOW_BUCKET, Blocks.STONE)
            check("a Placer empties a powder snow bucket $how", level.getBlockState(at).`is`(Blocks.POWDER_SNOW) && net.storage.count(Items.BUCKET) == 1 && net.storage.count(Items.POWDER_SNOW_BUCKET) == 0) { state }
        }
        clear()
        level.setBlock(at.below(), Blocks.STONE.defaultBlockState(), 3)
        net.storage.setItem(0, ItemStack(Items.POPPY))
        net.storage.setItem(1, ItemStack(Items.COBBLESTONE))
        ways.getValue("on its own")(Items.COBBLESTONE)
        check("a Placer goes on past a block that can't stand there", level.getBlockState(at).`is`(Blocks.COBBLESTONE) && net.storage.count(Items.POPPY) == 1) {
            "${level.getBlockState(at)}, ${net.storage.getItem(0)} and ${net.storage.getItem(1)} in storage"
        }

        // A furnace gives its output out but takes nothing back.
        clear()
        val furnace = AbstractFurnaceBlockEntity::class.java
        SmokeScenarios.place(level, net.storagePos, Blocks.FURNACE.defaultBlockState())
        net.run(2)
        fun output() = furnace.cast(level.getBlockEntity(net.storagePos)).getItem(2)
        furnace.cast(level.getBlockEntity(net.storagePos)).setItem(2, ItemStack(Items.POPPY, 10))
        for ((how, place) in ways) {
            place(Items.POPPY)
            check("what a Placer can't place stays in a furnace $how", output().count == 10 && level.getBlockState(at).isAir) { "${output()}, ${level.getBlockState(at)}" }
        }
        level.setBlock(at.below(), Blocks.DIRT.defaultBlockState(), 3)
        ways.getValue("from a script")(Items.POPPY)
        check("what it can place is taken from there", output().count == 9 && level.getBlockState(at).`is`(Blocks.POPPY)) { "${output()}, ${level.getBlockState(at)}" }
        SmokeScenarios.place(level, net.storagePos, Blocks.BARREL.defaultBlockState())
        net.run(2)

        // A claim that forbids a bed, which is two blocks, or the last skull of a wither.
        clear()
        val near = AABB(at).inflate(4.0)
        level.getEntitiesOfClass(ItemEntity::class.java, near).forEach(ItemEntity::discard)
        val forbid = Consumer<BlockEvent.EntityPlaceEvent> { if (it.pos == at) it.isCanceled = true }
        NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent::class.java, forbid)
        for ((how, place) in ways) {
            net.storage.clearContent()
            net.storage.setItem(0, ItemStack(Items.RED_BED))
            place(Items.RED_BED)
            net.run(3)
            val dropped = level.getEntitiesOfClass(ItemEntity::class.java, near)
            check("a bed that may not be placed isn't doubled $how", net.storage.count(Items.RED_BED) == 1 && dropped.isEmpty() && level.getBlockState(at).isAir && level.getBlockState(at.south()).isAir) {
                "${net.storage.count(Items.RED_BED)} in storage, ${dropped.map { it.item }} dropped, ${level.getBlockState(at)} and ${level.getBlockState(at.south())}"
            }
            dropped.forEach(ItemEntity::discard)
        }
        val difficulty = level.difficulty
        level.server.setDifficulty(Difficulty.NORMAL, true)
        val body = listOf(at.below(), at.below(2), at.below().north(), at.below().south())
        val skulls = listOf(at.north(), at.south())
        for (pos in body) level.setBlock(pos, Blocks.SOUL_SAND.defaultBlockState(), 2)
        for (pos in skulls) level.setBlock(pos, Blocks.WITHER_SKELETON_SKULL.defaultBlockState(), 2)
        net.storage.clearContent()
        net.storage.setItem(0, ItemStack(Items.WITHER_SKELETON_SKULL))
        val ready = WitherSkullBlock.canSpawnMob(level, at, net.storage.getItem(0))
        ways.getValue("from a script")(Items.WITHER_SKELETON_SKULL)
        val withers = level.getEntitiesOfClass(WitherBoss::class.java, near)
        check("a refused skull makes no wither", ready && withers.isEmpty() && net.storage.count(Items.WITHER_SKELETON_SKULL) == 1) { "ready $ready, ${withers.size} withers, ${net.storage.getItem(0)}" }
        withers.forEach(WitherBoss::discard)
        for (pos in body + skulls) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2)
        level.server.setDifficulty(difficulty, true)
        NeoForge.EVENT_BUS.unregister(forbid)
        level.removeBlock(net.freePos, false)

        val northern = net.origin.north()
        SmokeScenarios.place(level, northern, ModBlocks.PLACER.defaultBlockState().setValue(PlacerBlock.FACING, Direction.NORTH))
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        net.storage.setItem(0, ItemStack(Items.RED_BED))
        ways.getValue("from a script")(Items.RED_BED)
        check("a Placer that faces north places a bed", level.getBlockState(northern.north()).`is`(Blocks.RED_BED) && level.getBlockState(northern.north(2)).`is`(Blocks.RED_BED) && net.storage.isEmpty) {
            "${level.getBlockState(northern.north())}, ${level.getBlockState(northern.north(2))}, ${net.storage.getItem(0)} in storage"
        }
        for (pos in listOf(northern.north(2), northern.north(), northern)) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 or 16 or 32)
        net.storage.clearContent()
        net.run(3)
    }

    /** A User that takes up and pours out what a bucket or a bottle holds. */
    private fun buckets(net: LiveNetwork) {
        val level = net.level
        SmokeScenarios.place(level, net.freePos, ModBlocks.USER.defaultBlockState().setValue(UserBlock.FACING, Direction.WEST))
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val user = level.getBlockEntity(net.freePos) as UserBlockEntity
        val front = net.freePos.west()
        val wall = front.west(2)
        // Keeps a liquid in its place, and out of the way of the ray.
        val sides = listOf(front, front.west()).flatMap { listOf(it.north(), it.south(), it.below()) }
        for (pos in sides + wall) level.setBlock(pos, Blocks.GLASS.defaultBlockState(), 3)
        fun use(from: Item, to: Item, place: BlockPos?, block: Block, left: () -> Boolean, what: String) {
            for (pos in listOf(front, front.west())) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3)
            if (place != null) level.setBlock(place, block.defaultBlockState(), 3)
            net.storage.clearContent()
            net.storage.setItem(0, ItemStack(from))
            user.filterRule = BuiltInRegistries.ITEM.getKey(from).toString()
            net.run(25)
            val used = user.tryUse(level)
            net.runUntil(60) { !user.isUsing && user.heldStack.isEmpty }
            check(what, used && left() && net.storage.count(to) == 1 && (from === to || net.storage.count(from) == 0)) {
                "used $used, ${level.getBlockState(front)} and ${level.getBlockState(front.west())} in front, ${net.storage.getItem(0)} in storage"
            }
        }
        fun lava() = listOf(front, front.west()).any { level.getFluidState(it).let { fluid -> fluid.isSource && fluid.type === Fluids.LAVA } }
        use(Items.BUCKET, Items.LAVA_BUCKET, front, Blocks.LAVA, { !lava() }, "a User fills a bucket from lava in front of it")
        use(Items.BUCKET, Items.LAVA_BUCKET, front.west(), Blocks.LAVA, { !lava() }, "a User fills a bucket from lava two blocks away")
        use(Items.BUCKET, Items.POWDER_SNOW_BUCKET, front, Blocks.POWDER_SNOW, { level.getBlockState(front).isAir }, "a User fills a bucket with powder snow")
        use(Items.BUCKET, Items.BUCKET, front, Blocks.STONE, { level.getBlockState(front).`is`(Blocks.STONE) }, "a User's bucket does nothing to stone")
        val source = { level.getFluidState(front).isSource }
        use(Items.GLASS_BOTTLE, Items.POTION, front, Blocks.WATER, source, "a User fills a bottle from water")
        for (item in listOf(Items.WATER_BUCKET, Items.LAVA_BUCKET, Items.SNOWBALL)) {
            use(item, item, front, Blocks.WATER, source, "a User in front of water keeps its $item")
        }
        // Behind flowing water, further away than a User reaches.
        level.setBlock(wall, Blocks.WATER.defaultBlockState(), 2)
        use(Items.BUCKET, Items.BUCKET, null, Blocks.AIR, { level.getFluidState(wall).isSource }, "a User's bucket leaves a source it can't reach")
        level.setBlock(wall, Blocks.GLASS.defaultBlockState(), 3)
        for (pos in sides) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3)
        level.setBlock(front.below(), Blocks.AIR.defaultBlockState(), 3)
        use(Items.LAVA_BUCKET, Items.BUCKET, null, Blocks.AIR, ::lava, "a User pours out a bucket once")
        for (pos in sides + wall + front + front.west()) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3)
        net.run(40)
        level.removeBlock(net.freePos, false)
        net.storage.clearContent()
    }

    /** Two Users of one owner holding something at the same time. */
    private fun sharedHand(net: LiveNetwork) {
        val level = net.level
        val owner = UUID(4, 2)
        val users = listOf(Direction.WEST to "minecraft:spyglass", Direction.NORTH to "minecraft:shield").map { (facing, item) ->
            val pos = net.origin.relative(facing)
            SmokeScenarios.place(level, pos, ModBlocks.USER.defaultBlockState().setValue(UserBlock.FACING, facing))
            (level.getBlockEntity(pos) as UserBlockEntity).also {
                it.ownerUuid = owner
                it.filterRule = item
            }
        }
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        net.storage.setItem(0, ItemStack(Items.SPYGLASS))
        net.storage.setItem(1, ItemStack(Items.SHIELD))
        net.run(25)
        check("a User holds an item", users[0].tryStartHold(level) && net.runUntil(20) { users[0].holdingTicks > 0 }) { users[0].heldStack }
        check("another User holds its own", users[1].tryStartHold(level) && net.runUntil(20) { users[1].holdingTicks > 0 }) { users[1].heldStack }
        net.run(5)
        for (user in users) user.stop(level)
        net.runUntil(60) { users.none { it.isUsing } }
        check("both give back their own item", net.storage.count(Items.SPYGLASS) == 1 && net.storage.count(Items.SHIELD) == 1) {
            "${net.storage.count(Items.SPYGLASS)} spyglasses, ${net.storage.count(Items.SHIELD)} shields"
        }
        for (user in users) level.removeBlock(user.blockPos, false)
        net.storage.clearContent()
    }

    /** What becomes of a Breaker's drops when a script takes them. */
    private fun breakerDrops(net: LiveNetwork) {
        val level = net.level
        SmokeScenarios.place(level, net.freePos, ModBlocks.BREAKER.defaultBlockState().setValue(BreakerBlock.FACING, Direction.WEST))
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val breaker = level.getBlockEntity(net.freePos) as BreakerBlockEntity
        net.node.setStack(Direction.UP, 0, ItemStack(ModItems.IO_CARD).also { it.set(DataComponents.CUSTOM_NAME, Component.literal("chest")) })
        fun mined(how: String, handler: String, inTarget: Int) {
            net.storage.clearContent()
            net.target.clearContent()
            level.setBlock(breaker.targetPos, Blocks.OAK_LOG.defaultBlockState(), 3)
            val out = ArrayList<String>()
            val engine = ScriptEngine(level, net.nodePos, net.nodePos) { message, _ -> out += message }
            engine.start(mapOf("main" to "network:get('breaker_1'):mine():connect(function(items) $handler end)"))
            net.runUntil(400) { level.getBlockState(breaker.targetPos).isAir && !breaker.isBreaking }
            engine.stop()
            check("a Breaker's drops with a script that $how", net.target.count(LiveNetwork.LOG) == inTarget && net.storage.count(LiveNetwork.LOG) == 1 - inTarget &&
                (how != "takes too long" || out.any { "took too long" in it })) {
                "${net.target.count(LiveNetwork.LOG)} in the target, ${net.storage.count(LiveNetwork.LOG)} in storage, printed $out"
            }
        }
        mined("inserts them", "network:get('chest'):insert(items)", 1)
        mined("ignores them", "", 0)
        mined("fails", "error('no')", 0)
        // Ends by itself, so a missing limit fails the check instead of hanging the server.
        mined("takes too long", "for i = 1, 1000000000 do end", 0)

        val out = ArrayList<String>()
        val engine = ScriptEngine(level, net.nodePos, net.nodePos) { message, _ -> out += message }
        engine.start(mapOf("main" to "network:handle('slow', function() for i = 1, 1000000000 do end end)"))
        fun stopped(name: String) = try {
            engine.handlerFor(name, null)!!.function.call()
            false
        } catch (_: LuaExecGate.TimeoutLuaError) {
            true
        }
        check("a processing handler that takes too long is stopped and let go", stopped("slow") && engine.handlerFor("slow", null) == null) { out }

        // Each ends by itself after some seconds, so a missing limit fails the check instead of hanging the server.
        engine.start(mapOf("main" to """
            local env = { count = 0, rawget = rawget }
            local chunk = load('for i = 1, 300000000 do end; count = count + 1', 'own', 't', env)
            network:handle('own table', chunk)
            network:handle('catches it', function() for i = 1, 5 do pcall(function() for j = 1, 300000000 do end end) end end)
            network:handle('replaced', function()
                network:handle('replaced', function() end)
                for i = 1, 300000000 do end
            end)
            load('count = count + 1; other = rawget(_ENV, "count")', 'short', 't', env)()
            print(env.count, env.other)
        """))
        check("a loaded chunk works on the table it is given", out.last().filter(Char::isDigit) == "11") { out }
        for ((name, what) in mapOf("own table" to "in a loaded chunk", "catches it" to "that catches the error")) {
            val from = System.nanoTime()
            check("a handler $what is stopped", stopped(name) && System.nanoTime() - from < 3_000_000_000L) { "${(System.nanoTime() - from) / 1_000_000} ms, $out" }
        }
        check("a handler that takes too long doesn't take its replacement along", stopped("replaced") && engine.handlerFor("replaced", null) != null) { out }
        engine.stop()

        net.storage.clearContent()
        var calls = 0
        BreakerHandle.dispatchDropsToHandler(level, breaker, List(5) { ItemStack(LiveNetwork.LOG) }, object : OneArgFunction() {
            override fun call(items: LuaValue): LuaValue {
                calls++
                throw LuaExecGate.TimeoutLuaError("too long")
            }
        })
        check("a felled tree calls a function that takes too long once", calls == 1 && net.storage.count(LiveNetwork.LOG) == 5) { "$calls calls, ${net.storage.count(LiveNetwork.LOG)} in storage" }
        net.node.setStack(Direction.UP, 0, ItemStack.EMPTY)
        level.removeBlock(net.freePos, false)
        net.storage.clearContent()
        net.target.clearContent()
    }

    /** A Processing Handler with two inputs that differ only in their data. */
    private fun reloadedHandler(net: LiveNetwork) {
        SmokeScenarios.place(net.level, net.freePos, ModBlocks.PROCESSING_HANDLER.defaultBlockState())
        fun handler() = net.level.getBlockEntity(net.freePos) as ProcessingHandlerBlockEntity
        val inputs = listOf(Potions.STRENGTH, Potions.HEALING).map { RecipeIngredient(PotionContents.createItemStack(Items.POTION, it), 1) }
        handler().bindToProcessingSet("smoke", inputs)
        handler().setInputChannel(inputs[0].bufferKey(), DyeColor.LIME)
        handler().setInputChannel(inputs[1].bufferKey(), DyeColor.PINK)
        net.reload(net.freePos)
        val channels = inputs.map { handler().getInputChannel(it.bufferKey()) }
        check("a Processing Handler still knows the channel of each potion after a reload", channels == listOf(DyeColor.LIME, DyeColor.PINK)) { handler().snapshotInputChannels() }
        net.level.removeBlock(net.freePos, false)
    }

    /** Blocks that go without a player breaking them, by an explosion or another mod's machine. */
    private fun blownUp(net: LiveNetwork) {
        val level = net.level
        val pos = net.freePos
        fun dropped() = level.getEntitiesOfClass(ItemEntity::class.java, AABB(pos).inflate(2.0))
        dropped().forEach(ItemEntity::discard)

        SmokeScenarios.place(level, pos, ModBlocks.TERMINAL.defaultBlockState())
        (level.getBlockEntity(pos) as TerminalBlockEntity).setScript("main", "print('kept')")
        level.removeBlock(pos, false)
        val terminals = dropped().map { it.item }.filter { it.`is`(ModBlocks.TERMINAL.asItem()) }
        check("a blown up Terminal drops with its scripts", terminals.size == 1 && "kept" in terminals.single().get(DataComponents.BLOCK_ENTITY_DATA).toString()) { terminals }
        dropped().forEach(ItemEntity::discard)

        SmokeScenarios.place(level, pos, ModBlocks.USER.defaultBlockState().setValue(UserBlock.FACING, pos.subtract(net.origin).let { Direction.getApproximateNearest(it.x.toDouble(), it.y.toDouble(), it.z.toDouble()) }))
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        net.storage.setItem(0, ItemStack(Items.SPYGLASS))
        net.run(25)
        val user = level.getBlockEntity(pos) as UserBlockEntity
        user.filterRule = "minecraft:spyglass"
        check("a User holds a spyglass", user.tryStartHold(level) && net.runUntil(20) { user.holdingTicks > 0 }) { user.heldStack }
        level.removeBlock(pos, false)
        check("a blown up User gives back what it holds", net.storage.count(Items.SPYGLASS) + dropped().sumOf { it.item.count } == 1) {
            "${net.storage.count(Items.SPYGLASS)} in storage, ${dropped().map { it.item }} dropped"
        }
        dropped().forEach(ItemEntity::discard)
        net.storage.clearContent()

        val controllerPos = net.origin.above(6)
        val variablePos = controllerPos.east()
        SmokeScenarios.place(level, variablePos, ModBlocks.VARIABLE.defaultBlockState())
        SmokeScenarios.place(level, controllerPos, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, controllerPos)
        net.run(5)
        val variable = level.getBlockEntity(variablePos) as VariableBlockEntity
        val controller = level.getBlockEntity(controllerPos) as NetworkControllerBlockEntity
        check("a Variable next to a Controller", variable.networkId == controller.permanentId) { variable.networkId }
        level.removeBlock(controllerPos, false)
        net.run(3)
        check("a blown up Controller leaves no network behind", variable.networkId == null && NetworkIds.isRetiredController(controller.permanentId)) { variable.networkId }
        level.removeBlock(variablePos, false)

        // A Variable that two ways lead to, both blown up at once.
        val ways = listOf(controllerPos.east(), controllerPos.above())
        val corner = ways[0].above()
        val far = corner.east()
        for (at in ways + corner) SmokeScenarios.place(level, at, ModBlocks.PIPE.defaultBlockState())
        SmokeScenarios.place(level, far, ModBlocks.VARIABLE.defaultBlockState())
        SmokeScenarios.place(level, controllerPos, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
        net.run(5)
        val reached = level.getBlockEntity(far) as VariableBlockEntity
        check("a Variable two Pipes lead to", reached.networkId != null)
        for (at in ways) level.removeBlock(at, false)
        net.run(3)
        check("it is cut off once both are gone in one tick", reached.networkId == null) { reached.networkId }
        for (at in listOf(controllerPos, corner, far)) level.removeBlock(at, false)
        net.run(3)

        SmokeScenarios.place(level, pos, ModBlocks.PIPE.defaultBlockState())
        NodeConnectionHelper.propagateNetworkId(level, net.origin)
        val pipe = level.getBlockEntity(pos) as Connectable
        level.setBlock(pos, ModBlocks.NODE.defaultBlockState(), 3)
        NodeConnectionHelper.propagateNetworkId(level, pos)
        check("a Node in a Pipe's place doesn't count as breaking it", !pipe.blockDestroyed)
        val node = level.getBlockEntity(pos) as Connectable
        net.run(3)
        check("the Node is on the network", node.networkId == NetworkDiscovery.discoverNetwork(level, net.origin).networkId) { node.networkId }
        BlockUpgrade.upgrade(level, pos)
        check("nor does upgrading it", level.getBlockEntity(pos) is AdvancedNodeBlockEntity && !node.blockDestroyed)
        level.removeBlock(pos, false)
    }

    /** A claim that forbids placing: the game takes the block away again and gives the item back. */
    private fun undonePlacement(net: LiveNetwork) {
        val level = net.level
        val player = FakePlayerFactory.get(level, GameProfile(UUID(4, 5), "placing"))
        val ground = net.origin.above(8)
        level.setBlock(ground, Blocks.STONE.defaultBlockState(), 3)
        val stack = ItemStack(ModBlocks.TERMINAL)
        player.setItemInHand(InteractionHand.MAIN_HAND, stack)
        val forbid = Consumer<BlockEvent.EntityPlaceEvent> { if (it.pos == ground.above()) it.isCanceled = true }
        NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent::class.java, forbid)
        stack.useOn(UseOnContext(player, InteractionHand.MAIN_HAND, BlockHitResult(Vec3.atCenterOf(ground), Direction.UP, ground, false)))
        NeoForge.EVENT_BUS.unregister(forbid)
        val dropped = level.getEntitiesOfClass(ItemEntity::class.java, AABB(ground).inflate(3.0))
        val left = player.mainHandItem.count
        check("a Terminal that may not be placed isn't doubled", level.getBlockState(ground.above()).isAir && left == 1 && dropped.isEmpty()) { "$left in the hand, ${dropped.map { it.item }} dropped" }
        dropped.forEach(ItemEntity::discard)
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY)
        level.removeBlock(ground, false)
    }

    /** Pipes next to each other blown up at once, with the block behind them at the edge of what is loaded. */
    private fun cutOffAtTheEdge(net: LiveNetwork) {
        val level = net.level
        val edge = generateSequence(net.origin.above(8)) { it.east() }.first { !level.isLoaded(it.east()) }
        val controller = edge.west(3)
        val pipes = listOf(controller.below(), edge.west(2), edge.west())
        SmokeScenarios.place(level, edge, ModBlocks.VARIABLE.defaultBlockState())
        for (at in pipes) SmokeScenarios.place(level, at, ModBlocks.PIPE.defaultBlockState())
        SmokeScenarios.place(level, controller, ModBlocks.NETWORK_CONTROLLER.defaultBlockState())
        net.run(5)
        val variable = level.getBlockEntity(edge) as VariableBlockEntity
        check("a Variable at the edge is on the network", variable.networkId != null && !level.isLoaded(edge.east()))
        for (at in pipes) level.removeBlock(at, false)
        net.run(3)
        check("it is cut off once the Pipes in between are gone", variable.networkId == null) { variable.networkId }
        for (at in listOf(edge, controller)) level.removeBlock(at, false)
        net.run(3)
    }

    private fun focusUnload(net: LiveNetwork) {
        val level = net.level
        val near = net.origin.above(8)
        val far = near.east(6)
        for (at in listOf(near, far)) SmokeScenarios.place(level, at, ModBlocks.FOCUS_NODE.defaultBlockState())
        NodeConnectionHelper.toggleConnection(level, near, far)
        fun linked() = listOf(near to far, far to near).map { (a, b) -> (level.getBlockEntity(a) as Connectable).hasConnection(b) }
        check("two Focus Nodes are linked", linked() == listOf(true, true)) { linked() }
        net.reload(far)
        check("both still are after the chunk of one was unloaded", linked() == listOf(true, true)) { linked() }
        level.removeBlock(far, false)
        check("breaking one takes the link along", !(level.getBlockEntity(near) as Connectable).hasConnection(far))
        level.removeBlock(near, false)
        net.run(3)
    }

    private fun settings() {
        val player = UUID(4, 3)
        check("two settings sent by one click both count", (1..2).all { Nodeworks.mayChangeDevice(player, 1000) })
        check("a flood of them doesn't", !(1..100).all { Nodeworks.mayChangeDevice(player, 1000) } && Nodeworks.mayChangeDevice(player, 1001))
    }

    /** A hook that lost its player, who left or went through a portal. */
    private fun grapple(net: LiveNetwork) {
        val player = FakePlayerFactory.get(net.level, GameProfile(UUID(4, 4), "grapple"))
        val hook = GrappleBeamHookEntity(net.level, player)
        val anchor = Vec3.atCenterOf(net.freePos.above(2))
        hook.attachInstantly(anchor, 0)
        net.level.addFreshEntity(hook)
        GrappleBeamSessions.start(player, hook)
        val found = net.level.getEntity(hook.id)
        hook.tick()
        check("a hook in use stays", !hook.isRemoved) { "owner ${hook.owner}, found $found, ${hook.uuid}, session ${GrappleBeamSessions.snapshot()}" }
        GrappleBeamSessions.clearForPlayer(player.uuid)
        hook.tick()
        check("a hook goes once its player is gone", hook.isRemoved)
        if (!hook.isRemoved) hook.discard()
    }
}
