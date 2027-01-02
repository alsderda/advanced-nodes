package alsderda.advancednodes.interfaces

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.bridge.WaitingJob
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import damien.nodeworks.block.entity.CraftingCoreBlockEntity
import damien.nodeworks.platform.ItemStorageHandle
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.resource.ResourceContainer
import damien.nodeworks.script.BufferKey
import java.util.Optional
import java.util.UUID
import net.minecraft.core.GlobalPos
import net.minecraft.core.UUIDUtil
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.SimpleContainer
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType
import net.neoforged.neoforge.transfer.fluid.FluidResource
import net.neoforged.neoforge.transfer.item.ItemResource

/**
 * The crafts that wait for an output to arrive in an Interface Handler, oldest first. Kept with the world and not with a
 * block: what arrives while the Crafting CPU or another handler is unloaded has to be held for it, or it would wait forever.
 */
class WaitingCrafts private constructor(saved: List<Craft>) : SavedData() {

    /** One job a handler sent out. */
    class Craft(
        val cpu: GlobalPos,
        val opId: Int,
        val handler: GlobalPos,
        var subnet: UUID?,
        /** The names of the input cards it went through. */
        var lines: Set<String>,
        /** What is still to come. */
        var left: Map<BufferKey.Key, Long>,
    ) {
        /** Null while the CPU is unloaded. */
        var job: WaitingJob? = null

        fun readLeft() {
            val job = job ?: return
            left = job.advancedNodesOutputs().associateWith(job::advancedNodesRequiredLeft).filterValues { it > 0L }
        }
    }

    private val crafts = ArrayList(saved)

    /** Those [handler] may get the outputs of. */
    private fun sharedWith(handler: InterfaceHandler): List<Craft> {
        val subnet = handler.subnet
        val pos = handler.globalPos
        return crafts.filter { if (subnet != null) it.subnet == subnet else it.handler == pos }
    }

    fun wants(handler: InterfaceHandler, key: BufferKey.Key, name: String): Boolean {
        val waiting = sharedWith(handler).filter { key in it.left }
        if (waiting.isEmpty()) return false
        val eligible = CraftLines.order(handler.lineOf(name), waiting, Craft::lines)
        if (eligible.isEmpty()) return false
        // A stack on another line may be surplus even when it is the very same item.
        val owed = waiting.associateWith { it.left.getValue(key) }.toMutableMap()
        for (other in InterfaceHandlers.sharing(handler)) {
            for (slot in other.items.slots + other.fluids.slots) {
                if (slot.key != key) continue
                var available = slot.amount.toLong()
                for (craft in CraftLines.order(other.lineOf(slot.line), waiting, Craft::lines)) {
                    val needed = owed.getValue(craft)
                    val assigned = minOf(available, needed)
                    owed[craft] = needed - assigned
                    available -= assigned
                    if (available == 0L) break
                }
            }
        }
        return eligible.any { owed.getValue(it) > 0L }
    }

    private fun add(craft: Craft) {
        crafts.removeAll { it.cpu == craft.cpu && it.opId == craft.opId }
        crafts += craft
        setDirty()
    }

    fun update(server: MinecraftServer) {
        if (crafts.isEmpty()) return
        val before = crafts.size
        crafts.removeIf { craft ->
            InterfaceHandlers.at(craft.handler)?.subnet?.let {
                if (craft.subnet != it) {
                    craft.subnet = it
                    setDirty()
                }
            }
            isOver(server, craft)
        }
        if (crafts.size != before) setDirty()
    }

    private fun isOver(server: MinecraftServer, craft: Craft): Boolean {
        val job = craft.job
        if (job != null && !job.advancedNodesCpu().isRemoved) return when (job.advancedNodesState()) {
            WaitingJob.State.LIVE, WaitingJob.State.PAUSED -> false
            WaitingJob.State.OVER -> true
            // It would keep its machine reserved until outputs came that may never do.
            WaitingJob.State.CANCELLED -> true.also { job.advancedNodesEnd() }
        }
        craft.job = null
        val level = server.getLevel(craft.cpu.dimension()) ?: return true
        if (!level.isLoaded(craft.cpu.pos())) return false
        // Its job goes on once the CPU had its first tick.
        val cpu = level.getBlockEntity(craft.cpu.pos()) as? CraftingCoreBlockEntity ?: return true
        return cpu.opResumeInfo[craft.opId]?.pullTargets?.none { it.first == craft.handler.pos() } != false
    }

    /** Gives what is in these [handlers], which share their crafts, to the crafts that wait for it, and the rest to storage. */
    fun deliver(handlers: List<InterfaceHandler>) {
        val waiting = sharedWith(handlers.first())
        /** What is kept for crafts that can't take it now. */
        val kept = HashMap<Pair<Craft, BufferKey.Key>, Long>()
        for (handler in handlers.sortedBy { it.entity.blockPos }) {
            val surplus = LinkedHashMap<InterfaceBuffer<*>.Slot, Int>()
            for (slot in handler.items.slots + handler.fluids.slots) {
                val key = slot.key ?: continue
                val wanting = waiting.filter { key in it.left }
                val order = if (wanting.isEmpty()) wanting else CraftLines.order(handler.lineOf(slot.line), wanting, Craft::lines)
                var left = slot.amount
                for (craft in order) {
                    if (left <= 0) break
                    val job = craft.job
                    if (job != null && job.advancedNodesState() == WaitingJob.State.LIVE) {
                        val given = minOf(left.toLong(), job.advancedNodesRequiredLeft(key)).toInt()
                        if (given <= 0) continue
                        give(job, slot, given)
                        left -= given
                        craft.readLeft()
                        setDirty()
                    } else {
                        // Reserve in queue order before a younger craft can claim the same output.
                        val owed = kept.getOrPut(craft to key) { craft.left[key] ?: 0L }
                        val keeps = minOf(left.toLong(), owed).toInt()
                        kept[craft to key] = owed - keeps
                        left -= keeps
                    }
                }
                if (left > 0) surplus[slot] = left
            }
            handler.storeAll(surplus)
        }
    }

    private fun give(job: WaitingJob, slot: InterfaceBuffer<*>.Slot, count: Int) {
        val resource = slot.resource
        slot.take(count)
        when (resource) {
            is ItemResource -> job.advancedNodesTake(resource.toStack(count), NO_ITEMS)
            is FluidResource -> job.advancedNodesTake(InterfaceHandler.resourceOf(resource), count.toLong(), NoContainer)
        }
    }

    /** A live job has its outputs handed over here, so there is nothing to put back into. */
    private object NoContainer : ResourceContainer {
        override fun amount(id: String): Long = 0L
        override fun insert(id: String, amount: Long): Long = 0L
        override fun extract(id: String, amount: Long): Long = 0L
        override fun simulateInsert(parts: List<Pair<String, Long>>): List<Long> = parts.map { 0L }
    }

    companion object {
        private val NO_ITEMS: ItemStorageHandle by lazy { PlatformServices.storage.containerStorage(SimpleContainer(0)) }

        private val LEFT: Codec<Map<BufferKey.Key, Long>> = RecordCodecBuilder.create<Pair<BufferKey.Key, Long>> { i ->
            i.group(
                Codec.STRING.fieldOf("id").forGetter { it.first.itemId },
                Codec.STRING.optionalFieldOf("data", "").forGetter { it.first.componentsHash },
                Codec.LONG.fieldOf("count").forGetter { it.second },
            ).apply(i) { id, data, count -> BufferKey.Key(id, data) to count }
        }.listOf().xmap({ it.toMap() }, { it.toList() })

        private val CRAFT: Codec<Craft> = RecordCodecBuilder.create { i ->
            i.group(
                GlobalPos.CODEC.fieldOf("cpu").forGetter { it.cpu },
                Codec.INT.fieldOf("op").forGetter { it.opId },
                GlobalPos.CODEC.fieldOf("handler").forGetter { it.handler },
                UUIDUtil.STRING_CODEC.optionalFieldOf("network").forGetter { Optional.ofNullable(it.subnet) },
                Codec.STRING.listOf().optionalFieldOf("names", emptyList()).forGetter { it.lines.toList() },
                LEFT.fieldOf("left").forGetter { it.left },
            ).apply(i) { cpu, op, handler, network, names, left -> Craft(cpu, op, handler, network.orElse(null), names.toSet(), left) }
        }

        private val TYPE = SavedDataType<WaitingCrafts>(
            Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, "waiting_crafts"),
            { _ -> WaitingCrafts(emptyList()) },
            { _ -> CRAFT.listOf().fieldOf("crafts").codec().xmap(::WaitingCrafts) { it.crafts.toList() } },
        )

        fun of(server: MinecraftServer): WaitingCrafts = server.overworld().dataStorage.computeIfAbsent(TYPE)

        /** [handler] sent a job out through input cards with these names, or more for a job that already runs. */
        fun sent(handler: InterfaceHandler, job: WaitingJob, lines: Set<String>) {
            val server = handler.level?.server ?: return
            val cpu = posOf(job) ?: return
            val waiting = of(server)
            val running = waiting.crafts.firstOrNull { it.job === job }
            if (running != null) {
                // Stays where it is in the queue.
                running.lines += lines
                running.readLeft()
                waiting.setDirty()
                return
            }
            val craft = Craft(cpu, job.advancedNodesOpId(), handler.globalPos ?: return, handler.subnet, lines, emptyMap())
            attach(craft, job)
            waiting.add(craft)
        }

        /** [job] goes on after a restart and waits at [places]. */
        @JvmStatic
        fun resumed(job: WaitingJob, places: Set<GlobalPos>) {
            val server = (job.advancedNodesCpu().level as? ServerLevel)?.server ?: return
            val cpu = posOf(job) ?: return
            val known = of(server).crafts.firstOrNull { it.cpu == cpu && it.opId == job.advancedNodesOpId() && it.handler in places }
            if (known != null) attach(known, job)
            else places.firstNotNullOfOrNull(InterfaceHandlers::at)?.let { sent(it, job, emptySet()) }
        }

        private fun attach(craft: Craft, job: WaitingJob) {
            craft.job = job
            craft.readLeft()
            job.advancedNodesDropTimeLimit()
        }

        private fun posOf(job: WaitingJob): GlobalPos? = job.advancedNodesCpu().let { cpu -> cpu.level?.let { GlobalPos.of(it.dimension(), cpu.blockPos) } }
    }
}
