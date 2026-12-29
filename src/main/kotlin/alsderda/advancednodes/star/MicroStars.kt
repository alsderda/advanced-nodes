package alsderda.advancednodes.star

import alsderda.advancednodes.AdvancedNodes
import com.mojang.serialization.Codec
import damien.nodeworks.network.NetworkDiscovery
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType
import org.slf4j.LoggerFactory
import java.util.UUID

/** Every Micro Star Storage of a dimension, and which blocks each of them is in. */
class MicroStars(saved: List<MicroStar> = emptyList()) : SavedData() {
    private val stars = LinkedHashMap<UUID, MicroStar>()
    private val byBlock = HashMap<BlockPos, MicroStar>()

    /** Blocks that may be gone, see [recheck]. */
    private val unsure = HashSet<BlockPos>()
    private var isMining = false

    init {
        saved.forEach {
            add(it)
            logger.info("Loaded Micro Star Storage {}, last at {}, {} blocks", it, it.lastCorner?.toShortString(), it.blocks.size)
        }
    }

    /** The storage the block at [pos] is part of, or was until the cube around it was taken apart. */
    fun at(pos: BlockPos): MicroStar? = byBlock[pos]

    private fun add(star: MicroStar) {
        stars[star.id] = star
        star.onChange = ::setDirty
        for (block in star.blocks) byBlock[block] = star
    }

    /** Builds a storage from the cube around [pos], if there is a whole one that no other storage is in. */
    fun build(level: ServerLevel, pos: BlockPos) {
        if (at(pos)?.corner != null) return
        // One that already holds something comes first.
        val (corner, star) = wholeCubes(level, pos).filter { (_, stars) -> stars.size <= 1 && stars.all { it.corner == null } }
            .maxByOrNull { (_, stars) -> stars.size }
            ?.let { (corner, stars) -> corner to (stars.firstOrNull() ?: MicroStar()) } ?: return
        val left = star.blocks.toSet()
        if (left.isEmpty() || star.isScattered) logger.info("Micro Star Storage {} is {} at {} {}", star, if (left.isEmpty()) "new" else "whole again", level.dimension().identifier(), corner.toShortString())
        left.forEach { byBlock.remove(it) }
        star.blocks.clear()
        star.blocks += cube(corner)
        star.corner = corner
        star.isScattered = false
        star.loaded(level.gameTime)
        add(star)
        setDirty()
        // Blocks left behind are free for another one.
        for (block in left + star.blocks) blockEntity(level, block)?.starId = star.id.takeIf { block in star.blocks }
        // Its blocks are saved within seconds, this only every few minutes. After a crash in between, nobody would
        // know what the moved cube has inside.
        if (left.isNotEmpty()) level.dataStorage.scheduleSave()
        (left + star.blocks).forEach { show(level, it) }
        changed(level, star)
    }

    /** Lets go of blocks that something put others in place of without telling, such as a world editor. */
    fun check(level: ServerLevel, pos: BlockPos) {
        at(pos)?.let { check(level, it, load = false) }
    }

    /** With [load] it also looks in chunks that aren't loaded. */
    private fun check(level: ServerLevel, star: MicroStar, load: Boolean) {
        star.blocks.filter { (load || level.isLoaded(it)) && level.getBlockState(it).block !is MicroStarBlock }.forEach { remove(level, it) }
    }

    /** Looks at [pos] again at the end of the tick. Some mods take away the block entity first and the block after it. */
    fun recheck(pos: BlockPos) {
        unsure += pos
    }

    private fun settle(level: ServerLevel) {
        if (unsure.isEmpty()) return
        val blocks = unsure.toList()
        unsure.clear()
        blocks.forEach { check(level, it) }
    }

    /**
     * Has the block at [pos] join the storage it has the id of, after another mod moved it here. Only one that isn't
     * whole anywhere: the blocks can be a copy, and what is inside must not be there twice.
     */
    fun claim(level: ServerLevel, pos: BlockPos) {
        val block = blockEntity(level, pos) ?: return
        val id = block.starId
        if (id != null && id != at(pos)?.id) find(level, id)?.let { (home, star) ->
            val from = of(home)
            from.check(home, star, load = true)
            // It can't be in two dimensions. The block keeps the id until the rest of it is gone there.
            if (star.corner == null && from !== this && star.blocks.isNotEmpty()) return
            // Checking it may have dropped it, when nothing was in it.
            if (star.corner == null && from.stars.remove(id, star)) {
                remove(level, pos)
                star.blocks += pos
                star.goneSince = null
                add(star)
                setDirty()
                if (from !== this) {
                    from.setDirty()
                    // As in build. This one first, a crash in between must not lose it.
                    level.dataStorage.scheduleSave()
                    home.dataStorage.scheduleSave()
                }
            }
        } ?: logger.warn("A Micro Star Storage block at {} {} is from {}, which doesn't exist", level.dimension().identifier(), pos.toShortString(), id)
        val own = at(pos)?.id
        if (block.starId == own) return
        block.starId = own
        // The id may be one that this has only had since it was loaded.
        setDirty()
    }

    /** The storages without any block left in the world. Loads the chunks where they should be. */
    fun abandoned(level: ServerLevel): List<MicroStar> {
        stars.values.toList().forEach { check(level, it, load = true) }
        return knownAbandoned
    }

    /** As [abandoned], without looking. */
    val knownAbandoned: List<MicroStar> get() = stars.values.filter { it.blocks.isEmpty() }

    val all: Collection<MicroStar> get() = stars.values

    /** Deletes [star] with everything in it, if it has no blocks. */
    fun delete(star: MicroStar): Boolean = (star.blocks.isEmpty() && stars.remove(star.id, star)).also { if (it) setDirty() }

    /** What [take] takes away is mined by a player, who wants it gone. */
    fun <T> mining(take: () -> T): T {
        isMining = true
        try {
            return take()
        } finally {
            isMining = false
        }
    }

    /** Whether the only cubes around [pos] have blocks of two storages, which can't become one. */
    fun isMixed(level: ServerLevel, pos: BlockPos): Boolean = wholeCubes(level, pos).any { (_, stars) -> stars.size > 1 }

    /** The cubes [pos] is in that have all their blocks, and the storages those are part of. */
    private fun wholeCubes(level: ServerLevel, pos: BlockPos): List<Pair<BlockPos, Set<MicroStar>>> =
        cube(pos.offset(1 - SIZE, 1 - SIZE, 1 - SIZE))
            // Most fail at the opposite corner already.
            .filter { corner -> isBlock(level, corner.offset(SIZE - 1, SIZE - 1, SIZE - 1)) && cube(corner).all { isBlock(level, it) } }
            .map { corner ->
                val cube = cube(corner)
                cube.forEach { claim(level, it) }
                corner to cube.mapNotNullTo(HashSet(), ::at)
            }

    private fun isBlock(level: ServerLevel, pos: BlockPos) = level.isLoaded(pos) && level.getBlockState(pos).block is MicroStarBlock

    /** The block at [pos] is gone. When a player mined the last one, everything in the storage goes with it. After any
     *  other end its blocks may turn up elsewhere, so it is kept for them, see [claim]. */
    fun remove(level: ServerLevel, pos: BlockPos) {
        val star = byBlock.remove(pos) ?: return
        val wasBuilt = star.corner != null
        val at = "${level.dimension().identifier()} ${pos.toShortString()}"
        star.blocks -= pos
        star.corner = null
        if (!isMining) star.isScattered = true
        if (star.blocks.isEmpty()) {
            if (star.isUntouched || !star.isScattered) {
                stars.remove(star.id)
                logger.info("Deleted Micro Star Storage {}, {} at {}", star, if (star.isUntouched) "never used" else "mined by a player", at)
            } else {
                star.goneSince = System.currentTimeMillis()
                logger.info("Micro Star Storage {} has no blocks left, the last one was at {}. Kept in case they turn up elsewhere", star, at)
            }
        }
        setDirty()
        if (wasBuilt) changed(level, star)
        // Its other blocks can be a cube with ones on their other side.
        for (block in star.blocks) blockEntity(level, block)?.look()
    }

    /** Has the block at [pos] look like the part of a storage it is. */
    fun show(level: ServerLevel, pos: BlockPos) {
        if (!level.isLoaded(pos)) return
        val state = level.getBlockState(pos)
        if (state.block !is MicroStarBlock) return
        val entity = blockEntity(level, pos) ?: return
        val shown = MicroStarBlock.stateAt(state, pos, at(pos)?.corner) { side ->
            // Towards what isn't loaded it stays as it is.
            if (level.isLoaded(pos.relative(side))) entity.isConnected(level, side) else state.getValue(MicroStarBlock.SIDES.getValue(side)) == StarSide.SOCKET
        }
        if (shown == state) return
        level.setBlockAndUpdate(pos, shown)
        if (MicroStarBlock.isEdge(shown) != MicroStarBlock.isEdge(state)) entity.edgeChanged(level)
    }

    private fun blockEntity(level: ServerLevel, pos: BlockPos) = if (level.isLoaded(pos)) level.getBlockEntity(pos) as? MicroStarBlockEntity else null

    companion object {
        /** How many blocks long, wide and high the cube is. */
        const val SIZE = 4
        private val logger = LoggerFactory.getLogger(AdvancedNodes.MOD_ID)
        const val BLOCKS = SIZE * SIZE * SIZE

        private val CODEC: Codec<MicroStars> = MicroStar.CODEC.listOf().fieldOf("stars").codec().xmap(::MicroStars) { it.stars.values.toList() }

        private val TYPE = SavedDataType(Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, "micro_stars"), { MicroStars() }, CODEC)

        fun of(level: ServerLevel): MicroStars = level.dataStorage.computeIfAbsent(TYPE)

        fun tick(server: MinecraftServer) = server.allLevels.forEach { of(it).settle(it) }

        /** The storage with [id] and the dimension that has it, [level] before others. */
        private fun find(level: ServerLevel, id: UUID): Pair<ServerLevel, MicroStar>? =
            (sequenceOf(level) + level.server.allLevels).firstNotNullOfOrNull { home -> of(home).stars[id]?.let { home to it } }

        /** The network walks by its blocks, and remembers how it is set. */
        fun changed(level: ServerLevel, star: MicroStar) = star.blocks.forEach { NetworkDiscovery.changed(level, it) }

        /** The blocks of the cube with [corner] as its lowest. */
        fun cube(corner: BlockPos): List<BlockPos> = List(BLOCKS) { corner.offset(it % SIZE, it / SIZE % SIZE, it / (SIZE * SIZE)) }

        fun isIn(pos: BlockPos, corner: BlockPos): Boolean =
            pos.x - corner.x in 0 until SIZE && pos.y - corner.y in 0 until SIZE && pos.z - corner.z in 0 until SIZE
    }
}
