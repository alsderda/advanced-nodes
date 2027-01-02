package alsderda.advancednodes.handler

import alsderda.advancednodes.bridge.AdvancedStateHolder
import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.interfaces.InterfaceHandler
import alsderda.advancednodes.mixin.MultiProcessingHandlerAccessor
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.tag.RecipeTags
import alsderda.advancednodes.tag.TagResolution
import alsderda.advancednodes.tr
import damien.nodeworks.block.entity.MultiProcessingHandlerBlockEntity
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.script.cpu.BlockHandlerRegistry
import java.util.UUID
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput

/**
 * The Advanced Multi-Processing Handler's own state, kept on a Nodeworks
 * [MultiProcessingHandlerBlockEntity] whose type is Advanced Nodes' (see
 * [AnBlockEntities.ADVANCED_MULTI_PROCESSING_HANDLER]). Everything else (faces,
 * micro-network, channels, Recipes mode, routing, pulling, recovery) is the
 * Nodeworks Handler's, unchanged. Advanced Nodes' Mixins ask this object wherever the
 * Handler's answer differs.
 *
 * Tags mode binds one recipe tag. The Handler resolves it to the recipe ids of every set
 * on its parent network that carries the tag (see [NetworkTags]) and registers those ids
 * as rule-picked claims in [AnTagRegistry], so Nodeworks never sees a tag. A Handler bound
 * to one of the sets by name, or a script handling it by name, still wins. The ids are
 * re-resolved whenever an Advanced Processing Storage changes, and on a timer for
 * everything else.
 *
 * Distributed off makes a call fill one machine before the next, idle machines first,
 * see [alsderda.advancednodes.policy.AnDispatch].
 *
 * Parallel has a third setting between Nodeworks' off and on, one recipe on each input
 * card, see [ParallelMode] and [alsderda.advancednodes.policy.PerCardDispatch]. Nodeworks'
 * own switch is on for it, so its one-job-per-Handler rule stands aside.
 *
 * An Advanced Interface Handler is one too, with an [interfaceHandler] for its inventory. It is never
 * limited to one recipe at a time.
 *
 * Its settings are saved as `tagMode`, `recipeTag`, `distributed`, `sharedTimeout` and `refill`.
 */
class AdvancedHandler private constructor(val entity: MultiProcessingHandlerBlockEntity) : TagHandler {

    /** Recipes mode (false) binds sets one by one, Tags mode one recipe tag. Each mode
     *  keeps its own choice, only the active one counts. */
    var tagMode: Boolean = false
        private set

    /** The one tag of Tags mode, empty for none. */
    var boundTag: String = ""
        private set

    /** On (the default) shares a craft's batches over every machine, off fills one
     *  machine at a time, idle machines first. */
    var distributed: Boolean = true
        private set

    /** See [alsderda.advancednodes.policy.SharedTimeout]. An Interface Handler's crafts never time out. */
    var sharedTimeout: Boolean = false
        private set

    /** See [alsderda.advancednodes.policy.Refill]. */
    var refill: RefillMode = RefillMode.EMPTY
        private set

    /** Set for an Advanced Interface Handler. */
    val interfaceHandler: InterfaceHandler? = if (AnBlockEntities.isInterfaceHandler(entity.type)) InterfaceHandler(this) else null
    val isInterface: Boolean get() = interfaceHandler != null

    /** Meant only while Nodeworks' switch is on, see [parallelMode]. */
    private var perInputCard: Boolean = isInterface

    /** How many recipes may run through this Handler at once. */
    val parallelMode: ParallelMode
        get() = when {
            !entity.parallel -> ParallelMode.OFF
            perInputCard -> ParallelMode.PER_INPUT_CARD
            else -> ParallelMode.ON
        }

    /** The recipe ids [boundTag] resolved to last, sorted. Server only. */
    private var derived: List<String> = emptyList()
    private var derivedSet: Set<String> = emptySet()

    val blockPos: BlockPos get() = entity.blockPos
    val networkId: UUID? get() = entity.networkId
    override val registeredAt: BlockPos get() = blockPos
    override val dimension: ResourceKey<Level>? get() = entity.level?.dimension()
    override val ownNetwork: UUID? get() = networkId
    override val gone: Boolean get() = entity.isRemoved
    override val activeTag: String get() = if (tagMode) boundTag else ""
    override fun ownerLabel(): String = tr("owner.handler", blockPos.x, blockPos.y, blockPos.z)

    fun savedSetNames(): List<String> = ticked.toList()

    private val ticked: Set<String> get() = (entity as MultiProcessingHandlerAccessor).advancedNodesBoundSets()

    fun unbindSet(name: String): Boolean = entity.unbindSet(name)

    /** What Nodeworks' `boundSetNames` answers: name bindings, none in Tags mode. */
    fun boundSetNames(): List<String> = if (tagMode) emptyList() else savedSetNames()

    /** What Nodeworks' `handles` answers. */
    fun handles(apiName: String): Boolean =
        if (tagMode) apiName.isNotEmpty() && apiName in derivedSet else apiName in ticked

    /** The rule-picked sets registered in [AnTagRegistry]. */
    override fun derivedSetNames(): Collection<String> = if (tagMode) derived else emptyList()

    /** Why this Handler holds a set by its rule, shown to players whose bind it refuses. */
    fun claimNote(): String = if (tagMode && boundTag.isNotEmpty()) tr("owner.tag", boundTag) else ""

    /** The Diagnostic Tool's binding line, null for Nodeworks' own. */
    fun diagnosticLine(): String? = when {
        !tagMode -> null
        boundTag.isEmpty() -> tr("diagnostic.no_tag")
        else -> tr("diagnostic.tag", boundTag, derived.size)
    }

    fun setTagMode(enabled: Boolean) {
        if (tagMode == enabled) return
        tagMode = enabled
        markDirtyAndSync()
        refreshDerived()
        syncRegistry()
    }

    /** Bind [tag] in place of the current one, empty to bind none. The caller checks the
     *  claim rule first. */
    fun setBoundTag(tag: String) {
        val normalized = RecipeTags.normalize(tag)
        if (boundTag == normalized) return
        boundTag = normalized
        markDirtyAndSync()
        refreshDerived()
        syncRegistry()
    }

    fun setDistributed(enabled: Boolean) {
        if (distributed == enabled) return
        distributed = enabled
        markDirtyAndSync()
    }

    fun setSharedTimeout(enabled: Boolean) {
        if (isInterface || sharedTimeout == enabled) return
        sharedTimeout = enabled
        markDirtyAndSync()
    }

    fun setRefill(mode: RefillMode) {
        if (refill == mode) return
        refill = mode
        markDirtyAndSync()
    }

    fun setParallelMode(mode: ParallelMode) {
        if (parallelMode == mode || (isInterface && mode == ParallelMode.OFF)) return
        perInputCard = mode == ParallelMode.PER_INPUT_CARD
        entity.setParallel(mode != ParallelMode.OFF)
        markDirtyAndSync()
    }

    /**
     * Re-resolve [boundTag] against the parent network. Registers the result when it changed.
     */
    override fun refreshDerived() {
        val serverLevel = entity.level as? ServerLevel ?: return
        val names = if (!tagMode || boundTag.isEmpty()) emptyList() else {
            val snapshot = NetworkDiscovery.discoverNetwork(serverLevel, blockPos.relative(entity.backFace))
            val networkId = snapshot.networkId ?: networkId
            TagResolution.resolve(NetworkTags.tagByName(serverLevel, snapshot), boundTag, AnServerConfig.advancedHandler.maxByLabel) { name -> AnTagRegistry.heldElsewhere(networkId, name, blockPos) }
        }
        if (names == derived) return
        derived = names
        derivedSet = names.toHashSet()
        syncRegistry()
    }

    /** What the tag resolved to last, for the screen and tests of the wiring. */
    fun resolvedSetNames(): List<String> = derived

    internal fun save(output: ValueOutput) {
        output.putBoolean(KEY_TAG_MODE, tagMode)
        output.putString(KEY_RECIPE_TAG, boundTag)
        output.putBoolean(KEY_DISTRIBUTED, distributed)
        output.putBoolean(KEY_SHARED_TIMEOUT, sharedTimeout)
        output.putString(KEY_REFILL, refill.key)
        // Beside Nodeworks' own "parallel", which a build without this key reads as on.
        output.putString(KEY_PARALLEL_MODE, parallelMode.key)
        interfaceHandler?.save(output)
    }

    internal fun load(input: ValueInput) {
        tagMode = input.getBooleanOr(KEY_TAG_MODE, false)
        boundTag = RecipeTags.normalize(input.getStringOr(KEY_RECIPE_TAG, ""))
        distributed = input.getBooleanOr(KEY_DISTRIBUTED, true)
        sharedTimeout = input.getBooleanOr(KEY_SHARED_TIMEOUT, false)
        refill = RefillMode.byKey(input.getStringOr(KEY_REFILL, ""))
        // Nodeworks has read "parallel" by now.
        perInputCard = ParallelMode.of(entity.parallel, input.getStringOr(KEY_PARALLEL_MODE, "")) == ParallelMode.PER_INPUT_CARD
        interfaceHandler?.load(input)
    }

    private fun markDirtyAndSync() {
        entity.setChanged()
        entity.level?.sendBlockUpdated(entity.blockPos, entity.blockState, entity.blockState, Block.UPDATE_ALL)
    }

    private fun syncRegistry() {
        if (entity.level is ServerLevel) BlockHandlerRegistry.syncFromBE(entity)
    }

    companion object {
        const val KEY_TAG_MODE = "tagMode"
        const val KEY_RECIPE_TAG = "recipeTag"
        const val KEY_DISTRIBUTED = "distributed"
        const val KEY_SHARED_TIMEOUT = "sharedTimeout"
        const val KEY_REFILL = "refill"

        /** Advanced Nodes' own, absent in saves from before Parallel had three settings. */
        const val KEY_PARALLEL_MODE = "parallelMode"

        /** The Advanced state of [entity], null when it is not an Advanced Handler. */
        @JvmStatic
        fun of(entity: BlockEntity?): AdvancedHandler? {
            if (entity !is MultiProcessingHandlerBlockEntity || !AnBlockEntities.isAdvancedHandler(entity.type)) return null
            val holder = entity as AdvancedStateHolder
            (holder.advancedNodesState as? AdvancedHandler)?.let { return it }
            return AdvancedHandler(entity).also { holder.advancedNodesState = it }
        }
    }
}
