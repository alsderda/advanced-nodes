package alsderda.advancednodes.interfaces

import alsderda.advancednodes.bridge.WaitingJob
import alsderda.advancednodes.handler.AdvancedHandler
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity
import damien.nodeworks.network.CardSnapshot
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentHashMap
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerLevel
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.transfer.ResourceHandler

/** The call of an Interface Handler Nodeworks is making on this thread, and the names of the cards it goes through. */
object InterfaceDispatch {
    private class Call(val handler: InterfaceHandler) {
        val lines = LinkedHashSet<String>()
        /** Names of the step being sent, which may still be undone. */
        val step = LinkedHashSet<String>()
    }

    private val current = ThreadLocal<Call?>()
    private val logger = LoggerFactory.getLogger("advanced_nodes-handler")
    private val failing: MutableSet<BlockPos> = ConcurrentHashMap.newKeySet()

    @JvmStatic
    fun begin(handler: ProcessingHandlerBlockEntity) {
        val own = AdvancedHandler.of(handler)?.interfaceHandler
        if (own == null) current.remove() else current.set(Call(own))
    }

    @JvmStatic
    fun end() = current.remove()

    /** An Interface Handler takes the outputs itself. Any other handler has the [cards] that lead to them. */
    @JvmStatic
    fun outputCards(cards: List<CardSnapshot>): List<CardSnapshot> {
        val handler = current.get()?.handler ?: return cards
        return listOf(InterfaceHandlers.card(handler, handler.entity.outputChannel))
    }

    /** Something went in through [card]. */
    @JvmStatic
    fun delivered(card: Any?, count: Long) {
        val call = current.get() ?: return
        val name = CraftLines.normalize((card as? CardSnapshot)?.alias)
        if (count > 0L && name != CraftLines.NONE) call.step += name
    }

    @JvmStatic
    fun stepsDone(sent: Long) {
        val call = current.get() ?: return
        if (sent > 0L) call.lines += call.step
        call.step.clear()
    }

    @JvmStatic
    fun started(job: WaitingJob) {
        val call = current.get() ?: return
        WaitingCrafts.sent(call.handler, job, call.lines)
    }

    /** Whether the block at [pos] holds an ingredient of any recipe [handlers] run. */
    fun holdsIngredient(level: ServerLevel, pos: BlockPos, face: Direction, handlers: List<InterfaceHandler>): Boolean {
        val ids = handlers.map { it.ingredients() }
        // Some machines only show on a side what may be taken out there.
        return try {
            sequenceOf(face, null).any { side ->
                level.getCapability(Capabilities.Item.BLOCK, pos, side).holds { item -> BuiltInRegistries.ITEM.getKey(item.item).toString().let { id -> ids.any { id in it } } } ||
                    level.getCapability(Capabilities.Fluid.BLOCK, pos, side).holds { fluid -> InterfaceHandler.resourceOf(fluid).bare.key.let { id -> ids.any { id in it } } }
            }
        } catch (e: Exception) {
            if (failing.add(pos.immutable())) logger.warn("Could not look into the block at {}", pos, e)
            false
        }
    }

    private fun <R : net.neoforged.neoforge.transfer.resource.Resource> ResourceHandler<R>?.holds(matches: (R) -> Boolean): Boolean =
        this != null && (0 until size()).any { i -> getAmountAsLong(i) > 0L && getResource(i).let { !it.isEmpty && matches(it) } }
}
