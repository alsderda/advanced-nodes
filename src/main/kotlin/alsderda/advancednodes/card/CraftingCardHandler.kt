package alsderda.advancednodes.card

import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.craft.CraftOrder
import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.handler.AdvancedHandlerServerLogic
import alsderda.advancednodes.handler.AdvancedHandlerTracker
import alsderda.advancednodes.handler.AnTagRegistry
import alsderda.advancednodes.handler.NetworkTags
import alsderda.advancednodes.handler.RefillMode
import alsderda.advancednodes.handler.TagHandler
import alsderda.advancednodes.node.AdvancedNodeBlockEntity
import alsderda.advancednodes.node.CardRuntime
import alsderda.advancednodes.tag.TagResolution
import alsderda.advancednodes.text
import alsderda.advancednodes.tr
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity
import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.network.CardSnapshot
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.network.NodeSnapshot
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.registry.ModBlockEntities
import damien.nodeworks.registry.ModBlocks
import damien.nodeworks.resource.ResourceTypes
import damien.nodeworks.screen.ProcessingHandlerServerLogic
import damien.nodeworks.screen.widget.RelDir
import damien.nodeworks.script.BufferKey
import damien.nodeworks.script.RecipeIngredient
import damien.nodeworks.script.cpu.BlockHandlerRegistry
import java.util.UUID
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentUtils
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level

/**
 * The position Nodeworks' registries know a Crafting Card's handler by. No block can be
 * there: it lies whole multiples of 4096 above the machine the card faces. Saved as Nodeworks saves
 * positions, in twelve bits of height, it becomes the machine's own position, the one
 * handler reservations use (see [alsderda.advancednodes.AnHooks.reservationPos]).
 *
 * Every step from it leads back to it, so Nodeworks looking for the network in front of the
 * handler asks for this position, and gets [CraftingCardHandler.cardNetwork].
 */
class CardHandlerPos(val machine: BlockPos, index: Int) : BlockPos(machine.x, machine.y + HEIGHTS * (index + 1), machine.z) {
    lateinit var handler: CraftingCardHandler
        internal set

    /** Only itself: the same machine position in another dimension is another card's. */
    override fun equals(other: Any?): Boolean = if (other is CardHandlerPos) other === this else super.equals(other)
    override fun hashCode(): Int = super.hashCode()

    override fun relative(direction: Direction): BlockPos = this

    private companion object {
        const val HEIGHTS = 4096
    }
}

/**
 * A Crafting Card as Nodeworks sees it: a Processing Handler with one machine. It is never
 * placed in the world, and never saved. The card's node owns it, Nodeworks finds it through
 * the handler registry and [CardHandlerPos], and does all the crafting work as it does for
 * its own Handlers. One job runs through the card at a time, unless it is set to parallel.
 */
class CraftingCardHandler(private val node: AdvancedNodeBlockEntity, private val side: Direction, slot: Int, private val advanced: Boolean) :
    ProcessingHandlerBlockEntity(
        ModBlockEntities.PROCESSING_HANDLER,
        CardHandlerPos(node.blockPos.relative(side), side.ordinal * NodeBlockEntity.SLOTS_PER_SIDE + slot),
        ModBlocks.PROCESSING_HANDLER.defaultBlockState(),
    ), TagHandler {

    init {
        (worldPosition as CardHandlerPos).handler = this
    }

    var settings: CraftingCardSettings = CraftingCardSettings()
        private set
    /** The recipes it handles right now: those listed or tagged, less any another handler has. */
    private var names: Set<String> = emptySet()

    override val singleBinding: Boolean get() = false
    internal val sharesTimeout get() = advanced && settings.parallel && settings.sharedTimeout
    internal val refill get() = if (advanced) settings.refill else RefillMode.EMPTY
    override val exclusiveUse: Boolean get() = !settings.parallel
    override fun boundSetNames(): List<String> = if (settings.tagMode) emptyList() else names.toList()
    override fun derivedSetNames(): Collection<String> = if (settings.tagMode) names else emptyList()
    override fun handles(apiName: String): Boolean = apiName in names
    override fun channelKeyFor(ingr: RecipeIngredient): BufferKey.Key = ingr.bufferKey()
    override val activeTag: String get() = if (settings.tagMode) settings.tag else ""

    override fun ownerLabel(): String =
        tr(if (advanced) "owner.advanced_crafting_card" else "owner.crafting_card", node.blockPos.x, node.blockPos.y, node.blockPos.z)

    /** Its own position only stands for the machine, so the node and the side the card is in. */
    override fun describe(): String =
        tr(if (advanced) "described.advanced_crafting_card" else "described.crafting_card", node.blockPos.x, node.blockPos.y, node.blockPos.z, side.serializedName)

    fun configure(settings: CraftingCardSettings) {
        this.settings = settings
        names = emptySet()
        if (networkId == null) return
        BlockHandlerRegistry.syncFromBE(this)
        refreshDerived()
    }

    /** Start or go on working on the node's network, or stop when [works] is false. */
    fun update(level: ServerLevel?, works: Boolean) {
        if (level != null) this.level = level
        val id = if (works) node.networkId else null
        if (id == networkId) return
        // What it handled before may be another handler's by now.
        names = emptySet()
        // Taken out of the registries under the old id and put in under the new one.
        networkId = id
        if (id != null) refreshDerived() else AdvancedHandlerTracker.remove(this)
    }

    override val registeredAt: BlockPos get() = blockPos
    override val dimension: ResourceKey<Level>? get() = level?.dimension()
    override val ownNetwork: UUID? get() = networkId
    override val gone: Boolean get() = networkId == null

    /** Asks the node: the card itself has no level until it first faces a machine, but can be set up before. */
    fun network(): NetworkSnapshot? =
        (node.level as? ServerLevel)?.let { NetworkDiscovery.discoverNetwork(it, node.blockPos) }

    /** Its own position only stands for the machine. */
    override fun isPaused(level: ServerLevel): Boolean = NetworkDiscovery.isCutOff(level, node.blockPos)

    private val activeRecipes get() = settings.recipes.take(CraftingCardSettings.maxRecipes(advanced))

    override fun refreshDerived() {
        val level = level as? ServerLevel ?: return
        val network = networkId ?: return
        val elsewhere = { name: String -> AnTagRegistry.heldElsewhere(network, name, blockPos) }
        val now = when {
            !settings.tagMode -> activeRecipes.filterNotTo(LinkedHashSet(), elsewhere)
            settings.tag.isEmpty() -> emptySet()
            else -> TagResolution.resolve(NetworkTags.tagByName(level, network() ?: return), settings.tag, AnServerConfig.advancedCraftingCard.maxByLabel, elsewhere).toSet()
        }
        if (now == names) return
        names = now
        BlockHandlerRegistry.syncFromBE(this)
    }

    private fun face(chosen: RelDir?): Direction = chosen?.resolve(side) ?: side.opposite

    /** What stands in for the network in front of a Handler: the machine, with one Storage
     *  Card for inputs and one for outputs, on the channels every Handler starts with. */
    fun cardNetwork(): NetworkSnapshot {
        val machine = (worldPosition as CardHandlerPos).machine
        val cards = listOf(
            CardSnapshot(StorageSideCapability(machine, face(settings.insertFace)), null, 0, DyeColor.BLUE),
            CardSnapshot(StorageSideCapability(machine, face(settings.extractFace)), null, 1, outputChannel),
        )
        return NetworkSnapshot(nodes = listOf(NodeSnapshot(node.blockPos, mapOf(side to cards))))
    }

    /** What keeps the card from handling something it is set to. */
    fun problem(): Problem? = setupProblem()?.let { Problem(it) } ?: takenRecipes()

    private fun setupProblem(): Component? {
        val level = level as? ServerLevel
        if (level == null || networkId == null) return text(if (node.networkId == null) "crafting_card.no_network" else "crafting_card.no_machine")
        val machine = (worldPosition as CardHandlerPos).machine
        for (chosen in listOf(settings.insertFace, settings.extractFace)) {
            val holds = PlatformServices.storage.getItemStorage(level, machine, face(chosen)) != null ||
                ResourceTypes.all.any { it.open(level, machine, face(chosen)) != null }
            if (!holds) return text("crafting_card.no_inventory.${face(chosen).serializedName}")
        }
        val snapshot = network() ?: return null
        if (settings.tagMode) {
            if (settings.tag.isEmpty()) return null
            AdvancedHandlerServerLogic.tagClaimedBy(this, settings.tag, snapshot)?.let { return text("crafting_card.tag_taken", it) }
            return if (names.isEmpty()) text("crafting_card.no_tagged_recipe") else null
        }
        val known = snapshot.processingApis.filter(NetworkTags::isLocal).flatMapTo(HashSet()) { s -> s.apis.map { it.name } }
        return if (known.containsAll(activeRecipes)) null else text("crafting_card.recipe_missing")
    }

    /** The recipes it is set to that something else on the network handles. */
    private fun takenRecipes(): Problem? {
        val level = level as? ServerLevel ?: return null
        if (settings.tagMode) return null
        val snapshot = network() ?: return null
        val owners = LinkedHashMap<String, String>()
        for (name in activeRecipes) ProcessingHandlerServerLogic.claimedBy(level, this, name, snapshot)?.let { owners[name] = it }
        if (owners.isEmpty()) return null
        val apis = snapshot.processingApis.flatMap { it.apis }.filter { it.name in owners }.distinctBy { it.name }
        val made = apis.take(MAX_NAMED).map { api -> api.outputs.firstOrNull()?.let { CraftOrder.nameOf(it.itemId) } ?: Component.literal(api.name) }
        val more = if (apis.size > MAX_NAMED) listOf(Component.literal("...")) else emptyList()
        return Problem(
            text("crafting_card.recipe_not_working", ComponentUtils.formatList(made + more, Component.literal(", ")) { it }),
            ComponentUtils.formatList(owners.values.distinct().take(MAX_NAMED), Component.literal("\n")) { text("crafting_card.recipe_taken", it) },
        )
    }

    private companion object {
        /** Recipes and their owners listed in a problem. */
        const val MAX_NAMED = 3
    }
}

/** Keeps a card's handler in step with its node. */
internal class CraftingCardRuntime(node: AdvancedNodeBlockEntity, side: Direction, slot: Int, advanced: Boolean) : CardRuntime {
    val handler = CraftingCardHandler(node, side, slot, advanced)

    override fun configure(stack: ItemStack) {
        val settings = CraftingCardSettings.of(stack)
        if (settings != handler.settings) handler.configure(settings)
    }

    override fun tick(level: ServerLevel) = handler.update(level, works = true)

    override fun suspend() = handler.update(null, works = false)

    override fun problem(): Problem? = handler.problem()

    override fun warning(): Problem? = problem()
}
