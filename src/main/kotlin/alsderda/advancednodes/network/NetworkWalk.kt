package alsderda.advancednodes.network

import damien.nodeworks.network.Connectable
import damien.nodeworks.network.NodeConnectionHelper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.entity.BlockEntity

/**
 * Every loaded block of a network, walked the way Nodeworks' own discovery walks it (laser
 * links, then face-adjacent Connectables that both accept the pair). Nodeworks' snapshot
 * only lists storage that already holds recipes, so finding an empty Advanced storage to
 * write into needs this walk.
 */
object NetworkWalk {
    /** A walk stops after this many blocks, a bound no real network reaches. */
    const val MAX_BLOCKS = 8192

    fun members(level: ServerLevel, start: BlockPos): List<BlockEntity> {
        val out = ArrayList<BlockEntity>()
        val visited = HashSet<BlockPos>()
        val queue = ArrayDeque<Pair<BlockPos, Direction?>>()
        queue.add(start to null)
        visited.add(start)
        while (queue.isNotEmpty() && out.size < MAX_BLOCKS) {
            val (pos, entryFace) = queue.removeFirst()
            val connectable = NodeConnectionHelper.getConnectable(level, pos) ?: continue
            (connectable as? BlockEntity)?.let(out::add)
            for (connection in connectable.connectionsFromFace(entryFace)) {
                if (connection in visited || !level.isLoaded(connection)) continue
                if (NodeConnectionHelper.isPairBlocked(level, pos, connection)) continue
                visited.add(connection)
                queue.add(connection to faceFromTo(connection, pos))
            }
            if (!connectable.usesAdjacency()) continue
            for (dir in Direction.entries) {
                if (!connectable.adjacencyFaceAllowed(dir, entryFace)) continue
                val adjPos = pos.relative(dir)
                if (adjPos in visited || !level.isLoaded(adjPos)) continue
                val neighbor = level.getBlockEntity(adjPos) as? Connectable ?: continue
                if (!neighbor.usesAdjacency()) continue
                if (!neighbor.adjacencyFaceAllowed(dir.opposite, dir.opposite)) continue
                if (!connectable.canConnectAdjacentTo(neighbor) || !neighbor.canConnectAdjacentTo(connectable)) continue
                if (connectable.forcedPipeBlocked(dir) || neighbor.forcedPipeBlocked(dir.opposite)) continue
                visited.add(adjPos)
                queue.add(adjPos to dir.opposite)
            }
        }
        return out
    }

    private fun faceFromTo(from: BlockPos, to: BlockPos): Direction? {
        val d = to.subtract(from)
        return Direction.entries.firstOrNull { it.stepX == d.x && it.stepY == d.y && it.stepZ == d.z }
    }
}
