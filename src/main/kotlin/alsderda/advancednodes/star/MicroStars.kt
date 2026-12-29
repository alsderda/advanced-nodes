package alsderda.advancednodes.star

import alsderda.advancednodes.AdvancedNodes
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
class MicroStars private constructor(private val level: ServerLevel, saved: List<MicroStar> = emptyList()) : SavedData() {
    // Two dimensions save asynchronously and in either order. Moving a record between their files could leave
    // two copies or none after a crash. Keep it in one file and only change its dimension and block positions.
    private val records = saved.toMutableSet()
    private var indexed = false
    private val stars = LinkedHashMap<UUID, MicroStar>()
    private val byBlock = HashMap<BlockPos, MicroStar>()

    /** Blocks that may be gone, see [recheck]. */
    private val unsure = HashSet<BlockPos>()
    private var mining: BlockPos? = null

    init {
        saved.forEach {
            it.savedIn = this
            if (it.dimension == null) it.dimension = level.dimension()
            logger.info("Loaded Micro Star Storage {}, last at {} {}, {} blocks", it, it.dimension?.identifier(), it.lastCorner?.toShortString(), it.blocks.size)
        }
    }

    private fun index() {
        if (indexed) return
        for (home in level.server.allLevels) {
            val data = home.dataStorage.get(TYPE) ?: continue
            for (star in data.records) if (star.dimension == level.dimension()) add(star)
        }
        indexed = true
    }

    private fun create(): MicroStar {
        val star = MicroStar(dimension = level.dimension())
        star.savedIn = of(level.server.overworld())
        star.savedIn.records += star
        return star
    }

    /** The storage the block at [pos] is part of, or was until the cube around it was taken apart. */
    fun at(pos: BlockPos): MicroStar? = byBlock[pos]

    private fun add(star: MicroStar) {
        stars[star.id] = star
        for (block in star.blocks) byBlock[block] = star
    }

    /** Builds a storage from the cube around [pos], if there is a whole one that no other storage is in. */
    fun build(pos: BlockPos) {
        if (at(pos)?.corner != null) return
        // One that already holds something comes first.
        val (corner, star) = wholeCubes(pos).filter { (_, stars) -> stars.size <= 1 && stars.all { it.corner == null } }
            .maxByOrNull { (_, stars) -> stars.size }
            ?.let { (corner, stars) -> corner to (stars.firstOrNull() ?: create()) } ?: return
        val left = star.blocks.toSet()
        if (left.isEmpty() || star.isScattered) logger.info("Micro Star Storage {} is {} at {} {}", star, if (left.isEmpty()) "new" else "whole again", level.dimension().identifier(), corner.toShortString())
        left.forEach { byBlock.remove(it) }
        star.blocks.clear()
        star.blocks += cube(corner)
        star.corner = corner
        star.isScattered = false
        star.loaded(level.gameTime)
        add(star)
        star.onChange()
        // Blocks left behind are free for another one.
        for (block in left + star.blocks) blockEntity(block)?.starId = star.id.takeIf { block in star.blocks }
        // Its blocks are saved within seconds, this only every few minutes. After a crash in between, nobody would
        // know what the moved cube has inside.
        if (left.isNotEmpty()) star.savedIn.level.dataStorage.scheduleSave()
        (left + star.blocks).forEach { show(it) }
        changed(level, star)
    }

    /** Lets go of blocks that something put others in place of without telling, such as a world editor. */
    fun check(pos: BlockPos, discardUnused: Boolean = false) {
        at(pos)?.let { check(it, load = false, discardUnused) }
    }

    /** With [load] it also looks in chunks that aren't loaded. */
    private fun check(star: MicroStar, load: Boolean, discardUnused: Boolean = false) {
        star.blocks.filter { pos ->
            if (!load && !level.isLoaded(pos)) return@filter false
            if (level.getBlockState(pos).block !is MicroStarBlock) return@filter true
            // A swap can change only the id. During an upgrade chunks may also have an id that hasn't been
            // saved in the storage file yet, so only another known storage displaces this one.
            val id = (level.getBlockEntity(pos) as? MicroStarBlockEntity)?.starId
            id != null && id != star.id && find(id) != null
        }.forEach { remove(it, discardUnused) }
    }

    /** Some mods take the block entity first and the block later, or put it in a chunk that won't tick. */
    fun recheck(pos: BlockPos) {
        unsure += pos
    }

    private fun settle(discardUnused: Boolean) {
        if (unsure.isEmpty()) return
        val blocks = unsure.toList()
        unsure.clear()
        for (pos in blocks) {
            check(pos, discardUnused)
            val id = blockEntity(pos)?.starId ?: continue
            if (at(pos)?.id == id) continue
            claim(pos)
            if (at(pos)?.id == id) build(pos)
        }
    }

    /**
     * Has the block at [pos] join the storage it has the id of, after another mod moved it here. Only one that isn't
     * whole anywhere: the blocks can be a copy, and what is inside must not be there twice.
     */
    fun claim(pos: BlockPos) {
        val block = blockEntity(pos) ?: return
        val id = block.starId
        if (id != null && id != at(pos)?.id) tryClaim(pos, id)
        val own = at(pos)?.id
        if (block.starId == own) return
        block.starId = own
        // The id may be one that this has only had since it was loaded.
        at(pos)?.onChange()
    }

    private fun find(id: UUID): MicroStars? {
        if (id in stars) return this
        return level.server.allLevels.asSequence().map(::of).firstOrNull { id in it.stars }
    }

    private fun tryClaim(pos: BlockPos, id: UUID) {
        val from = find(id) ?: return
        val star = from.stars.getValue(id)
        from.check(star, load = true)
        if (star.corner != null) return
        // Even a broken storage belongs to its remaining blocks. A distant copy can't take it from them.
        if (star.blocks.isNotEmpty() && (from !== this || star.blocks.any { it.distChessboard(pos) >= SIZE })) return
        remove(pos, discardUnused = false)
        if (from !== this) {
            from.stars.remove(id)
            star.dimension = level.dimension()
        }
        star.blocks += pos
        star.goneSince = null
        stars[id] = star
        byBlock[pos] = star
        star.onChange()
    }

    /** The storages without any block left in the world. Loads the chunks where they should be. */
    fun abandoned(): List<MicroStar> {
        stars.values.toList().forEach { check(it, load = true) }
        return knownAbandoned
    }

    /** As [abandoned], without looking. */
    val knownAbandoned: List<MicroStar> get() = stars.values.filter { it.blocks.isEmpty() }

    val all: Collection<MicroStar> get() = stars.values

    /** Deletes [star] with everything in it, if it has no blocks. */
    fun delete(star: MicroStar): Boolean {
        check(star, load = true)
        return forget(star)
    }

    private fun forget(star: MicroStar): Boolean {
        if (star.blocks.isNotEmpty() || !stars.remove(star.id, star)) return false
        star.savedIn.records.remove(star)
        star.onChange()
        return true
    }

    /** What [take] takes away is mined by a player, who wants it gone. */
    fun <T> mining(pos: BlockPos, take: () -> T): T {
        val previous = mining
        mining = pos
        try {
            return take()
        } finally {
            mining = previous
        }
    }

    /** Whether the only cubes around [pos] have blocks of two storages, which can't become one. */
    fun isMixed(pos: BlockPos): Boolean = wholeCubes(pos).any { (_, stars) -> stars.size > 1 }

    /** The cubes [pos] is in that have all their blocks, and the storages those are part of. */
    private fun wholeCubes(pos: BlockPos): List<Pair<BlockPos, Set<MicroStar>>> =
        cube(pos.offset(1 - SIZE, 1 - SIZE, 1 - SIZE))
            // Most fail at the opposite corner already.
            .filter { corner -> isBlock(corner.offset(SIZE - 1, SIZE - 1, SIZE - 1)) && cube(corner).all { isBlock(it) } }
            .map { corner ->
                val cube = cube(corner)
                cube.forEach { claim(it) }
                corner to cube.mapNotNullTo(HashSet(), ::at)
            }

    private fun isBlock(pos: BlockPos) = level.isLoaded(pos) && level.getBlockState(pos).block is MicroStarBlock

    /** The block at [pos] is gone. When a player mined the last one, everything in the storage goes with it. After any
     *  other end its blocks may turn up elsewhere, so it is kept for them, see [claim]. */
    fun remove(pos: BlockPos, discardUnused: Boolean = true) {
        val star = byBlock.remove(pos) ?: return
        val wasBuilt = star.corner != null
        val at = "${level.dimension().identifier()} ${pos.toShortString()}"
        star.blocks -= pos
        star.corner = null
        if (pos != mining) star.isScattered = true
        if (star.blocks.isEmpty()) {
            if (!star.isScattered || (discardUnused && star.isUntouched)) {
                forget(star)
                logger.info("Deleted Micro Star Storage {}, {} at {}", star, if (star.isUntouched) "never used" else "mined by a player", at)
            } else {
                star.goneSince = System.currentTimeMillis()
                logger.info("Micro Star Storage {} has no blocks left, the last one was at {}. Kept in case they turn up elsewhere", star, at)
            }
        }
        star.onChange()
        if (wasBuilt) changed(level, star)
        // Its other blocks can be a cube with ones on their other side.
        for (block in star.blocks) blockEntity(block)?.look()
    }

    /** Has the block at [pos] look like the part of a storage it is. */
    fun show(pos: BlockPos) {
        if (!level.isLoaded(pos)) return
        val state = level.getBlockState(pos)
        if (state.block !is MicroStarBlock) return
        val entity = blockEntity(pos) ?: return
        val shown = MicroStarBlock.stateAt(state, pos, at(pos)?.corner) { side ->
            // Towards what isn't loaded it stays as it is.
            if (level.isLoaded(pos.relative(side))) entity.isConnected(level, side) else state.getValue(MicroStarBlock.SIDES.getValue(side)) == StarSide.SOCKET
        }
        if (shown == state) return
        level.setBlockAndUpdate(pos, shown)
        if (MicroStarBlock.isEdge(shown) != MicroStarBlock.isEdge(state)) entity.edgeChanged(level)
    }

    private fun blockEntity(pos: BlockPos) = if (level.isLoaded(pos)) level.getBlockEntity(pos) as? MicroStarBlockEntity else null

    companion object {
        /** How many blocks long, wide and high the cube is. */
        const val SIZE = 4
        private val logger = LoggerFactory.getLogger(AdvancedNodes.MOD_ID)
        const val BLOCKS = SIZE * SIZE * SIZE

        private val TYPE = SavedDataType<MicroStars>(
            Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, "micro_stars"),
            { level -> MicroStars(requireNotNull(level)) },
            { level -> MicroStar.CODEC.listOf().fieldOf("stars").codec().xmap({ MicroStars(requireNotNull(level), it) }, { it.records.toList() }) },
        )

        fun of(level: ServerLevel): MicroStars = level.dataStorage.computeIfAbsent(TYPE).also { it.index() }

        /** Apply pending moves before an admin checks or deletes a record, even between ticks. */
        fun settle(server: MinecraftServer, discardUnused: Boolean = false) =
            server.allLevels.forEach { it.dataStorage.get(TYPE)?.settle(discardUnused) }

        /** The network walks by its blocks, and remembers how it is set. */
        fun changed(level: ServerLevel, star: MicroStar) = star.blocks.forEach { NetworkDiscovery.changed(level, it) }

        /** The blocks of the cube with [corner] as its lowest. */
        fun cube(corner: BlockPos): List<BlockPos> = List(BLOCKS) { corner.offset(it % SIZE, it / SIZE % SIZE, it / (SIZE * SIZE)) }

        fun isIn(pos: BlockPos, corner: BlockPos): Boolean =
            pos.x - corner.x in 0 until SIZE && pos.y - corner.y in 0 until SIZE && pos.z - corner.z in 0 until SIZE
    }
}
