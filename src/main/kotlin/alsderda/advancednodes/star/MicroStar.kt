package alsderda.advancednodes.star

import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.config.AnServerConfig
import com.mojang.datafixers.util.Either
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import damien.nodeworks.platform.FluidStacks
import damien.nodeworks.platform.FluidStorageHandle
import damien.nodeworks.platform.ItemStorageHandle
import damien.nodeworks.platform.NeoForgeFluidStorageHandle
import damien.nodeworks.platform.NeoForgeItemStorageHandle
import damien.nodeworks.platform.NeoForgeSlottedStorageHandle
import damien.nodeworks.platform.SlottedItemStorageHandle
import net.minecraft.core.BlockPos
import net.minecraft.core.UUIDUtil
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.neoforged.neoforge.fluids.capability.IFluidHandler
import net.neoforged.neoforge.items.IItemHandler
import net.neoforged.neoforge.transfer.TransferPreconditions
import net.neoforged.neoforge.transfer.energy.EnergyHandler
import net.neoforged.neoforge.transfer.fluid.FluidResource
import net.neoforged.neoforge.transfer.item.ItemResource
import net.neoforged.neoforge.transfer.transaction.SnapshotJournal
import net.neoforged.neoforge.transfer.transaction.TransactionContext
import java.util.Optional
import java.util.UUID

/**
 * What one Micro Star Storage holds and how it is set. It belongs to no single block: [MicroStars] keeps it until
 * a player mines the last of its [blocks]. Each of them has its [id], so it can be moved a few blocks at a time by
 * building it again, or all at once by another mod.
 */
class MicroStar(
    blocks: Collection<BlockPos> = emptyList(),
    corner: BlockPos? = null,
    stars: Int = 0,
    items: List<Either<StarSlots.Saved<ItemResource>, CompoundTag>> = emptyList(),
    fluids: List<Either<StarSlots.Saved<FluidResource>, CompoundTag>> = emptyList(),
    energy: Long = 0L,
    running: Boolean = false,
    settings: StarSettings = StarSettings(),
    rules: List<String> = emptyList(),
    val id: UUID = UUID.randomUUID(),
    lastCorner: BlockPos? = null,
    /** Since when none of its blocks are left, in ms since 1970. They can be on the move with another mod. */
    var goneSince: Long? = null,
    /** Whether a block went without a player mining it since the cube was last whole. It may turn up elsewhere. */
    var isScattered: Boolean = false,
    /** Absent in older saves, where the storage is always in the dimension that saved it. */
    var dimension: ResourceKey<Level>? = null,
) {
    val blocks: MutableSet<BlockPos> = blocks.toHashSet()

    /** The lowest block of the finished cube, null while it isn't one. Neither is one saved when the cube was smaller. */
    var corner: BlockPos? = corner.takeIf { blocks.size == MicroStars.BLOCKS }
        set(value) {
            field = value
            puller = null
            if (value != null) lastCorner = value
        }

    /** Where the cube is, or last was. */
    var lastCorner: BlockPos? = lastCorner ?: corner ?: blocks.firstOrNull()
        private set

    internal lateinit var savedIn: MicroStars

    internal fun onChange() {
        if (::savedIn.isInitialized) savedIn.setDirty()
    }

    /** The Nether Stars it was given, also those that a lower limit in the config leaves without a slot. */
    var stars: Int = stars.coerceAtLeast(0)
        private set

    /** Between items and fluids it only changes while no slot is for anything, and to another limit only while everything fits in it. */
    var settings: StarSettings = settings
        set(value) {
            val used = contents.used
            val fluids = if (used > 0) field.fluids else value.fluids
            field = value.copy(
                fluids = fluids,
                limit = if (StarRules.canLimit(value.limit, contents.most, used, stars, fluids)) value.limit else field.limit,
            )
            fitSlots()
            onChange()
        }

    val items = StarSlots(ItemResource.EMPTY, { it.maxStackSize > 1 }, { this.settings.limit }, { this.settings.autoAccept }, { onChange() })
    val fluids = StarSlots(FluidResource.EMPTY, { true }, { this.settings.limit }, { this.settings.autoAccept }, { onChange() })

    /** The [items] or the [fluids], the other has no slots. */
    val contents: StarSlots<*> get() = if (settings.fluids) fluids else items

    val energy = Energy(energy)

    /** False while it is out of FE. Its contents are locked then. */
    var running: Boolean = running
        private set

    /** For the log. */
    override fun toString() = "$id ($stars Nether Stars, ${contents.used} kinds, ${contents.slots.sumOf { it.held.toBigInteger() }} in all, ${energy.stored} FE)"

    /** Whether nobody put anything in it or set it up, so nothing is lost with it. */
    val isUntouched get() = stars == 0 && items.used == 0 && fluids.used == 0 && energy.stored == 0L && settings == StarSettings()

    private var configRevision = AnServerConfig.revision
    private var tickedAt = Long.MIN_VALUE

    init {
        fitSlots()
        this.items.load(items)
        this.fluids.load(fluids)
        if (settings.fluids) rules.mapNotNull(FluidRules::fluidOf).mapNotNull { FluidStacks.of(it, 1) }.forEach { this.fluids.list(FluidResource.of(it)) }
        else rules.mapNotNull(Identifier::tryParse).mapNotNull { BuiltInRegistries.ITEM.getOptional(it).orElse(null) }.forEach { this.items.list(ItemResource.of(it)) }
    }

    fun accepts(stack: ItemStack): Boolean = !settings.fluids && items.takes(ItemResource.of(stack))

    /** Nodeworks also uses this overload for a known empty component patch, which must match exactly. */
    fun accepts(id: String, hasData: Boolean): Boolean {
        val item = Identifier.tryParse(id)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) } ?: return false
        return !settings.fluids && (items.takes(ItemResource.of(item)) || hasData && items.slots.any { it.resource.item === item })
    }

    fun acceptsFluid(id: String): Boolean = settings.fluids && FluidStacks.of(id, 1)?.let { fluids.takes(FluidResource.of(it)) } == true

    private fun fitSlots() {
        val room = StarRules.room(stars, settings.fluids, settings.limit)
        items.resize(if (settings.fluids) 0 else room)
        fluids.resize(if (settings.fluids) room else 0)
    }

    /** Turns [offered] Nether Stars into slots. Gives back how many it used, which is all until it has the most. */
    fun addStars(offered: Int): Int {
        val used = minOf(offered, StarRules.starsLeft(stars))
        if (used == 0) return 0
        stars += used
        fitSlots()
        onChange()
        return used
    }

    val cost: Long get() = StarRules.cost(contents.largest?.count ?: 0L)
    val capacity: Long get() = StarRules.capacity(cost, energy.stored)

    /** Only there while it pulls, it remembers a lot about a big network. */
    private var puller: StarPuller? = null

    /** Pays for one tick. Several chunks can tick the same cube. */
    fun tick(now: Long) {
        if (tickedAt == now) return
        tickedAt = now
        if (configRevision != AnServerConfig.revision) {
            configRevision = AnServerConfig.revision
            fitSlots()
        }
        val cost = cost
        if (!running && energy.stored >= StarRules.restartAt(cost)) running = true
        if (running) {
            if (energy.stored >= cost) energy.stored -= cost else running = false
            onChange()
        }
    }

    /** Only its lowest block calls this. A wrench can split the cube between two networks, which would take turns. */
    fun pull(level: ServerLevel, from: MicroStarBlockEntity) {
        if (!settings.pull || !AnServerConfig.microStar.allowPull) puller = null
        else from.networkId?.let { (puller ?: StarPuller(this).also { new -> puller = new }).tick(level, from.blockPos, it) }
    }

    /** One of its blocks was loaded. The network looks at it before the first tick. */
    fun loaded(now: Long) {
        tickedAt = maxOf(tickedAt, now - 1)
    }

    /** Whether the network can use it at [now]. Not while it isn't built or out of FE, and not in chunks that
     *  don't tick, where nobody would pay for it. */
    fun isOpen(now: Long) = corner != null && running && now - tickedAt in 0L..MISSED_TICKS

    fun itemStorage(now: Long): ItemStorageHandle? = if (!settings.fluids && isOpen(now)) itemHandle else null
    fun fluidStorage(now: Long): FluidStorageHandle? = if (settings.fluids && isOpen(now)) fluidHandle else null

    /** Its items for a script that only wants some of the slots. */
    fun slottedStorage(now: Long): SlottedItemStorageHandle? = if (!settings.fluids && isOpen(now)) NeoForgeSlottedStorageHandle(items) else null

    private val itemHandle by lazy(LazyThreadSafetyMode.NONE) { NeoForgeItemStorageHandle(IItemHandler.of(this.items), this.items) }
    private val fluidHandle by lazy(LazyThreadSafetyMode.NONE) { NeoForgeFluidStorageHandle(IFluidHandler.of(this.fluids), this.fluids) }

    /** Its FE, filled by any mod's cables. Nothing can be taken out again. */
    inner class Energy(internal var stored: Long) : SnapshotJournal<Long>(), EnergyHandler {
        override fun getAmountAsLong(): Long = stored
        override fun getCapacityAsLong(): Long = capacity

        override fun insert(amount: Int, transaction: TransactionContext): Int {
            TransferPreconditions.checkNonNegative(amount)
            val taken = minOf(amount.toLong(), capacity - stored).toInt()
            if (taken <= 0) return 0
            updateSnapshots(transaction)
            stored += taken
            return taken
        }

        override fun extract(amount: Int, transaction: TransactionContext): Int = 0

        override fun createSnapshot(): Long = stored
        override fun revertToSnapshot(snapshot: Long) {
            stored = snapshot
        }
        override fun onRootCommit(originalState: Long) = onChange()
    }

    companion object {
        /** A tick can start before or after its blocks had their turn. */
        private const val MISSED_TICKS = 2L

        val CODEC: Codec<MicroStar> = RecordCodecBuilder.create { i ->
            i.group(
                BlockPos.CODEC.listOf().fieldOf("blocks").forGetter { it.blocks.toList() },
                BlockPos.CODEC.optionalFieldOf("corner").forGetter { Optional.ofNullable(it.corner) },
                Codec.INT.fieldOf("slots").forGetter(MicroStar::stars),
                StarSlots.codec("item", ItemResource.CODEC).optionalFieldOf("items", emptyList()).forGetter { it.items.save() },
                StarSlots.codec("fluid", FluidResource.CODEC).optionalFieldOf("fluids", emptyList()).forGetter { it.fluids.save() },
                Codec.LONG.fieldOf("energy").forGetter { it.energy.stored },
                Codec.BOOL.fieldOf("running").forGetter(MicroStar::running),
                StarSettings.Saved.CODEC.optionalFieldOf("settings").forGetter { Optional.of(StarSettings.Saved(it.settings)) },
                // One from an older version gets a new id, which its blocks learn as they load.
                UUIDUtil.CODEC.optionalFieldOf("id").forGetter { Optional.of(it.id) },
                BlockPos.CODEC.optionalFieldOf("lastCorner").forGetter { Optional.ofNullable(it.lastCorner) },
                Codec.LONG.optionalFieldOf("goneSince").forGetter { Optional.ofNullable(it.goneSince) },
                Codec.BOOL.optionalFieldOf("scattered", false).forGetter(MicroStar::isScattered),
                Level.RESOURCE_KEY_CODEC.optionalFieldOf("dimension").forGetter { Optional.ofNullable(it.dimension) },
            ).apply(i) { blocks, corner, stars, items, fluids, energy, running, saved, id, lastCorner, goneSince, scattered, dimension ->
                MicroStar(
                    blocks, corner.orElse(null), stars, items, fluids, energy, running,
                    saved.map { it.settings }.orElseGet(::StarSettings), saved.map { it.rules }.orElse(emptyList()),
                    id.orElseGet(UUID::randomUUID), lastCorner.orElse(null), goneSince.orElse(null), scattered, dimension.orElse(null),
                )
            }
        }
    }
}
