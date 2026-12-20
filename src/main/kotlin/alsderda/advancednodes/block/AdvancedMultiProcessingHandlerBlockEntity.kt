package alsderda.advancednodes.block

import alsderda.advancednodes.handler.AdvancedHandlerTracker
import alsderda.advancednodes.handler.NetworkTags
import alsderda.advancednodes.policy.DispatchPolicy
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.tag.RecipeTags
import alsderda.advancednodes.tag.TagResolution
import damien.nodeworks.block.entity.MultiProcessingHandlerBlockEntity
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.script.cpu.BlockHandlerRegistry
import damien.nodeworks.script.cpu.MachineDispatch
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput

/**
 * A Multi-Processing Handler with two more choices: Tags mode and the Distributed toggle.
 * Everything else (faces, micro-network, channels, Recipes mode, Parallel, routing,
 * pulling, recovery) is the Nodeworks Handler's, inherited unchanged.
 *
 * Tags mode binds one recipe tag. The Handler resolves it to the recipe ids of every set
 * on its parent network that carries the tag (see [NetworkTags]) and hands Nodeworks those
 * ids as rule-picked sets, so Nodeworks never sees a tag. A Handler bound to one of the
 * sets by name, or a script handling it by name, still wins. The ids are re-resolved
 * whenever an Advanced Processing Storage changes, and on a timer for everything else.
 *
 * Its settings live under the keys earlier fork builds used on the Multi-Processing
 * Handler (`tagMode`, `recipeTag`, `distributed`), so an upgraded block keeps them.
 */
class AdvancedMultiProcessingHandlerBlockEntity(
    pos: BlockPos,
    state: BlockState,
) : MultiProcessingHandlerBlockEntity(AnBlockEntities.ADVANCED_MULTI_PROCESSING_HANDLER, pos, state) {

    /** Recipes mode (false) binds sets one by one, Tags mode one recipe tag. Each mode
     *  keeps its own choice, only the active one counts. */
    var tagMode: Boolean = false
        private set

    /** The one tag of Tags mode, empty for none. */
    var boundTag: String = ""
        private set

    /** On (the default) shares a craft's batches over every machine, off fills one
     *  machine at a time, idle machines first, see [DispatchPolicy]. */
    var distributed: Boolean = true
        private set

    /** The recipe ids [boundTag] resolved to last, sorted. Server only. */
    private var derived: List<String> = emptyList()
    private var derivedSet: Set<String> = emptySet()

    override val machineDispatch: MachineDispatch get() = DispatchPolicy.of(distributed)

    override fun boundSetNames(): List<String> = if (tagMode) emptyList() else savedSetNames()

    override fun handles(apiName: String): Boolean =
        if (tagMode) apiName.isNotEmpty() && apiName in derivedSet else apiName in savedSetNames()

    override fun derivedSetNames(): Collection<String> = if (tagMode) derived else emptyList()

    override fun derivedClaimNote(apiName: String): String = if (tagMode && boundTag.isNotEmpty()) "tag $boundTag" else ""

    override fun diagnosticBindingLine(): String? = when {
        !tagMode -> null
        boundTag.isEmpty() -> "Tags mode, no tag"
        else -> "Tag: $boundTag (${derived.size} sets)"
    }

    fun setTagMode(enabled: Boolean) {
        if (tagMode == enabled) return
        tagMode = enabled
        markDirtyAndSync()
        refreshDerived(fresh = true)
        syncRegistry()
    }

    /** Bind [tag] in place of the current one, empty to bind none. The caller checks the
     *  claim rule first. */
    fun setBoundTag(tag: String) {
        val normalized = RecipeTags.normalize(tag)
        if (boundTag == normalized) return
        boundTag = normalized
        markDirtyAndSync()
        refreshDerived(fresh = true)
        syncRegistry()
    }

    fun setDistributed(enabled: Boolean) {
        if (distributed == enabled) return
        distributed = enabled
        markDirtyAndSync()
    }

    /**
     * Re-resolve [boundTag] against the parent network. [fresh] walks the network now,
     * otherwise a walk up to a second old will do. Registers the result with Nodeworks
     * when it changed.
     */
    fun refreshDerived(fresh: Boolean) {
        val serverLevel = level as? ServerLevel ?: return
        val names = if (!tagMode || boundTag.isEmpty()) emptyList() else {
            val snapshot = NetworkDiscovery.discoverNetwork(serverLevel, blockPos.relative(backFace), if (fresh) 0L else 20L)
            val networkId = snapshot.networkId ?: networkId
            TagResolution.resolve(NetworkTags.tagByName(serverLevel, snapshot), boundTag) { name ->
                val owner = BlockHandlerRegistry.findBound(networkId, name)
                owner != null && owner != blockPos
            }
        }
        if (names == derived) return
        derived = names
        derivedSet = names.toHashSet()
        syncRegistry()
    }

    /** What the tag resolved to last, for the screen and tests of the wiring. */
    fun resolvedSetNames(): List<String> = derived

    override fun setLevel(level: Level) {
        super.setLevel(level)
        if (level is ServerLevel) AdvancedHandlerTracker.add(this)
    }

    override fun setRemoved() {
        AdvancedHandlerTracker.remove(this)
        super.setRemoved()
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        output.putBoolean(KEY_TAG_MODE, tagMode)
        output.putString(KEY_RECIPE_TAG, boundTag)
        output.putBoolean(KEY_DISTRIBUTED, distributed)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        // The same keys the fork keeps as legacy settings: they are ours now.
        legacyTagMode = null
        legacyRecipeTag = null
        legacyDistributed = null
        tagMode = input.getBooleanOr(KEY_TAG_MODE, false)
        boundTag = RecipeTags.normalize(input.getStringOr(KEY_RECIPE_TAG, ""))
        distributed = input.getBooleanOr(KEY_DISTRIBUTED, true)
    }
}
