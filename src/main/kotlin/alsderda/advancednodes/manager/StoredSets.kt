package alsderda.advancednodes.manager

import alsderda.advancednodes.network.NetworkWalk
import damien.nodeworks.block.entity.InstructionStorageBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.card.InstructionSet
import damien.nodeworks.card.ProcessingSet
import net.minecraft.core.BlockPos
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.entity.BlockEntity

/** One slot of an Instruction Storage or a Processing Storage. */
data class SetPlace(val pos: BlockPos, val slot: Int) {
    companion object {
        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, SetPlace> = StreamCodec.of(
            { buf, p -> buf.writeBlockPos(p.pos); buf.writeVarInt(p.slot) },
            { buf -> SetPlace(buf.readBlockPos(), buf.readVarInt()) },
        )
    }
}

/** The Instruction Sets and Processing Sets in the storages of a network. */
object StoredSets {
    fun isSet(stack: ItemStack): Boolean = stack.item is InstructionSet || stack.item is ProcessingSet

    private fun storage(entity: BlockEntity?): Container? = when (entity) {
        is InstructionStorageBlockEntity -> entity
        is ProcessingStorageBlockEntity -> entity
        else -> null
    }

    /** What is stored, not copies of it. Also sets without a finished recipe, which the network itself doesn't know. */
    fun find(network: List<BlockEntity>): Map<SetPlace, ItemStack> {
        val found = LinkedHashMap<SetPlace, ItemStack>()
        for (entity in network) {
            val storage = storage(entity) ?: continue
            for (slot in 0 until storage.containerSize) {
                val stack = storage.getItem(slot)
                if (isSet(stack)) found[SetPlace(entity.blockPos, slot)] = stack
            }
        }
        return found
    }

    fun find(level: ServerLevel, start: BlockPos): Map<SetPlace, ItemStack> = find(NetworkWalk.members(level, start))

    fun connectedStorage(level: ServerLevel, manager: BlockPos, place: SetPlace, expected: ItemStack): Container? {
        val storage = storageWith(level, place, expected) ?: return null
        return storage.takeIf { NetworkWalk.members(level, manager).any { it === storage } }
    }

    /** The storage at [place], while its slot holds exactly [expected]. */
    fun storageWith(level: ServerLevel, place: SetPlace, expected: ItemStack): Container? {
        if (!level.isLoaded(place.pos)) return null
        return storage(level.getBlockEntity(place.pos))?.takeIf { place.slot in 0 until it.containerSize && ItemStack.matches(it.getItem(place.slot), expected) }
    }
}
