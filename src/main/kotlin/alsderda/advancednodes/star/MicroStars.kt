package alsderda.advancednodes.star

import alsderda.advancednodes.AdvancedNodes
import com.mojang.serialization.Codec
import damien.nodeworks.network.NetworkDiscovery
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType

/** Every Micro Star Storage of a dimension, and which blocks each of them is in. */
class MicroStars(saved: List<MicroStar> = emptyList()) : SavedData() {
    private val stars = LinkedHashSet<MicroStar>()
    private val byBlock = HashMap<BlockPos, MicroStar>()

    init {
        saved.forEach(::add)
    }

    /** The storage the block at [pos] is part of, or was until the cube around it was taken apart. */
    fun at(pos: BlockPos): MicroStar? = byBlock[pos]

    private fun add(star: MicroStar) {
        stars += star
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
        left.forEach { byBlock.remove(it) }
        star.blocks.clear()
        star.blocks += cube(corner)
        star.corner = corner
        star.loaded(level.gameTime)
        add(star)
        setDirty()
        // Its blocks are saved within seconds, this only every few minutes. After a crash in between, nobody would
        // know what the moved cube has inside.
        if (left.isNotEmpty()) level.dataStorage.scheduleSave()
        (left + star.blocks).forEach { show(level, it) }
        changed(level, star)
    }

    /** Lets go of blocks that something put others in place of without telling, such as a world editor. */
    fun check(level: ServerLevel, pos: BlockPos) {
        at(pos)?.blocks?.filter { level.isLoaded(it) && level.getBlockState(it).block !is MicroStarBlock }?.forEach { remove(level, it) }
    }

    /** Whether the only cubes around [pos] have blocks of two storages, which can't become one. */
    fun isMixed(level: ServerLevel, pos: BlockPos): Boolean = wholeCubes(level, pos).any { (_, stars) -> stars.size > 1 }

    /** The cubes [pos] is in that have all their blocks, and the storages those are part of. */
    private fun wholeCubes(level: ServerLevel, pos: BlockPos): List<Pair<BlockPos, Set<MicroStar>>> =
        (0..7).map { pos.offset(-(it and 1), -(it shr 1 and 1), -(it shr 2)) }
            .filter { corner -> cube(corner).all { level.isLoaded(it) && level.getBlockState(it).block is MicroStarBlock } }
            .map { corner -> corner to cube(corner).mapNotNullTo(HashSet(), ::at) }

    /** The block at [pos] is gone. With the last one of a storage goes everything in it. */
    fun remove(level: ServerLevel, pos: BlockPos) {
        val star = byBlock.remove(pos) ?: return
        val wasBuilt = star.corner != null
        star.blocks -= pos
        star.corner = null
        if (star.blocks.isEmpty()) stars -= star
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
        val shown = MicroStarBlock.SOCKETS.entries.fold(MicroStarBlock.stateAt(state, pos, at(pos)?.corner)) { shown, (side, socket) ->
            // Towards what isn't loaded it stays as it is.
            if (level.isLoaded(pos.relative(side))) shown.setValue(socket, blockEntity(level, pos)?.isConnected(level, side) == true) else shown
        }
        if (shown != state) level.setBlockAndUpdate(pos, shown)
    }

    private fun blockEntity(level: ServerLevel, pos: BlockPos) = if (level.isLoaded(pos)) level.getBlockEntity(pos) as? MicroStarBlockEntity else null

    companion object {
        private val CODEC: Codec<MicroStars> = MicroStar.CODEC.listOf().fieldOf("stars").codec().xmap(::MicroStars) { it.stars.toList() }

        private val TYPE = SavedDataType(Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, "micro_stars"), { MicroStars() }, CODEC)

        fun of(level: ServerLevel): MicroStars = level.dataStorage.computeIfAbsent(TYPE)

        /** The network walks by its blocks, and remembers how it is set. */
        fun changed(level: ServerLevel, star: MicroStar) = star.blocks.forEach { NetworkDiscovery.changed(level, it) }

        /** The blocks of the cube with [corner] as its lowest. */
        fun cube(corner: BlockPos): List<BlockPos> = (0..7).map { corner.offset(it and 1, it shr 1 and 1, it shr 2) }
    }
}
