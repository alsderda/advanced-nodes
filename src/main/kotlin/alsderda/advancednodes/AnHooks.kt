package alsderda.advancednodes

import alsderda.advancednodes.antenna.AdvancedAntenna
import alsderda.advancednodes.antenna.AntennaLinks
import alsderda.advancednodes.card.CardHandlerPos
import alsderda.advancednodes.card.CraftingCardHandler
import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.handler.AdvancedHandler
import alsderda.advancednodes.handler.AdvancedHandlerServerLogic
import alsderda.advancednodes.handler.AdvancedHandlerTracker
import alsderda.advancednodes.interfaces.InterfaceHandlers
import alsderda.advancednodes.handler.AnTagRegistry
import alsderda.advancednodes.handler.TagHandler
import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.meter.AdvancedMeter
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.registry.AnBlocks
import alsderda.advancednodes.screen.AdvancedHandlerMenu
import alsderda.advancednodes.screen.AdvancedHandlerOpenData
import alsderda.advancednodes.star.MicroStar
import alsderda.advancednodes.star.MicroStarBlockEntity
import alsderda.advancednodes.star.MicroStars
import alsderda.advancednodes.star.StarPos
import alsderda.advancednodes.star.StarSettings
import damien.nodeworks.block.entity.BroadcastAntennaBlockEntity
import damien.nodeworks.block.entity.MultiProcessingHandlerBlockEntity
import damien.nodeworks.block.entity.ProcessingHandlerBlockEntity
import damien.nodeworks.card.StorageSideCapability
import damien.nodeworks.network.CardSnapshot
import damien.nodeworks.network.Connectable
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.network.NodeSnapshot
import damien.nodeworks.platform.FluidStorageHandle
import damien.nodeworks.platform.ItemStorageHandle
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.platform.SlottedItemStorageHandle
import damien.nodeworks.resource.FluidResourceType
import damien.nodeworks.resource.Resource
import damien.nodeworks.screen.MultiProcessingHandlerOpenData
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.GlobalPos
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import java.util.UUID
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput

/**
 * What Advanced Nodes' Mixins (Java, `alsderda.advancednodes.mixin`) call into. Each hook
 * leaves Nodeworks' own behaviour alone for every block entity, item and call that isn't
 * Advanced Nodes'.
 */
object AnHooks {

    // ---- Block entity types --------------------------------------------------

    /** The type a Nodeworks Multi-Processing Handler block entity is built with: Advanced
     *  Nodes' for the Advanced Handler block, Nodeworks' [type] otherwise. */
    @JvmStatic
    fun handlerType(type: BlockEntityType<*>, state: BlockState): BlockEntityType<*> =
        when {
            AnBlocks.isAdvancedHandler(state.block) -> AnBlockEntities.ADVANCED_MULTI_PROCESSING_HANDLER
            AnBlocks.isInterfaceHandler(state.block) -> AnBlockEntities.ADVANCED_INTERFACE_HANDLER
            else -> type
        }

    /** As [handlerType], for the Processing Storage block entity. */
    @JvmStatic
    fun storageType(type: BlockEntityType<*>, state: BlockState): BlockEntityType<*> =
        if (AnBlocks.isAdvancedStorage(state.block)) AnBlockEntities.ADVANCED_PROCESSING_STORAGE else type

    /** As [handlerType], for the Instruction Storage block entity. */
    @JvmStatic
    fun instructionStorageType(type: BlockEntityType<*>, state: BlockState): BlockEntityType<*> =
        if (AnBlocks.isAdvancedInstructionStorage(state.block)) AnBlockEntities.ADVANCED_INSTRUCTION_STORAGE else type

    /** As [handlerType], for the Inventory Terminal block entity. */
    @JvmStatic
    fun terminalType(type: BlockEntityType<*>, state: BlockState): BlockEntityType<*> =
        if (AnBlocks.isAdvancedTerminal(state.block)) AnBlockEntities.ADVANCED_TERMINAL else type

    /** As [handlerType], for the Broadcast Antenna block entity. */
    @JvmStatic
    fun antennaType(type: BlockEntityType<*>, state: BlockState): BlockEntityType<*> =
        if (AnBlocks.isAdvancedAntenna(state.block)) AnBlockEntities.ADVANCED_BROADCAST_ANTENNA else type

    /** As [handlerType], for the Storage Meter block entity. */
    @JvmStatic
    fun meterType(type: BlockEntityType<*>, state: BlockState): BlockEntityType<*> =
        if (AnBlocks.isAdvancedMeter(state.block)) AnBlockEntities.ADVANCED_STORAGE_METER else type

    /** As [handlerType], for the Crafting Buffer block entity. */
    @JvmStatic
    fun bufferType(type: BlockEntityType<*>, state: BlockState): BlockEntityType<*> =
        if (AnBlocks.bufferTier(state.block) != null) AnBlockEntities.CRAFTING_BUFFER else type

    /** An item put into an Advanced Broadcast Antenna's crystal slot is linked to it, if it can be. */
    @JvmStatic
    fun linkToAntenna(antenna: BroadcastAntennaBlockEntity, slot: Int, stack: ItemStack) {
        val level = antenna.level as? ServerLevel ?: return
        if (slot == BroadcastAntennaBlockEntity.SLOT_CHIP && AdvancedAntenna.isAdvanced(antenna))
            AntennaLinks.link(stack, GlobalPos.of(level.dimension(), antenna.blockPos))
    }

    /** Opens the Advanced Broadcast Antenna's screen, false for an ordinary antenna. */
    @JvmStatic
    fun openAntennaMenu(level: Level, pos: BlockPos, player: Player): Boolean {
        val antenna = level.getBlockEntity(pos) as? BroadcastAntennaBlockEntity ?: return false
        if (player !is ServerPlayer || !AdvancedAntenna.isAdvanced(antenna)) return false
        AdvancedAntenna.openMenu(player, antenna)
        return true
    }

    // ---- Handler block entity ------------------------------------------------

    /** A new one, before it loads anything. */
    @JvmStatic
    fun handlerBuilt(entity: MultiProcessingHandlerBlockEntity) {
        if (AnBlockEntities.isInterfaceHandler(entity.type)) entity.setParallel(true)
    }

    @JvmStatic
    fun handlerBroken(entity: ProcessingHandlerBlockEntity) {
        AdvancedHandler.of(entity)?.interfaceHandler?.drop()
    }

    @JvmStatic
    fun boundSetNames(entity: MultiProcessingHandlerBlockEntity): List<String>? = AdvancedHandler.of(entity)?.boundSetNames()

    @JvmStatic
    fun handles(entity: MultiProcessingHandlerBlockEntity, apiName: String): Boolean? = AdvancedHandler.of(entity)?.handles(apiName)

    @JvmStatic
    fun saveHandler(entity: MultiProcessingHandlerBlockEntity, output: ValueOutput) {
        AdvancedHandler.of(entity)?.save(output)
    }

    @JvmStatic
    fun loadHandler(entity: MultiProcessingHandlerBlockEntity, input: ValueInput) {
        AdvancedHandler.of(entity)?.load(input)
    }

    /** Nodeworks' Multi-Processing Handler block opens its menu. True when Advanced Nodes
     *  opened its own instead. */
    @JvmStatic
    fun openHandlerMenu(block: Block, level: ServerLevel, player: ServerPlayer, entity: ProcessingHandlerBlockEntity): Boolean {
        if (!AnBlocks.isAdvancedHandler(block) && !AnBlocks.isInterfaceHandler(block)) return false
        val advanced = AdvancedHandler.of(entity) ?: return true
        val openData = AdvancedHandlerServerLogic.buildOpenData(level, advanced)
        PlatformServices.menu.openExtendedMenu(
            player,
            Component.translatable("container.advanced_nodes." + if (advanced.isInterface) "advanced_interface_handler" else "advanced_multi_processing_handler"),
            openData,
            AdvancedHandlerOpenData.STREAM_CODEC,
            { syncId, inv, _ -> AdvancedHandlerMenu.createServer(syncId, inv, advanced) },
        )
        return true
    }

    // ---- Handler registry ----------------------------------------------------

    /** Nodeworks re-registered [handler]'s name bindings. */
    @JvmStatic
    fun afterRegistrySync(handler: ProcessingHandlerBlockEntity) {
        val advanced: TagHandler = AdvancedHandler.of(handler) ?: handler as? CraftingCardHandler ?: return
        AnTagRegistry.sync(advanced)
        if (handler.level is ServerLevel && !advanced.gone) {
            AdvancedHandlerTracker.add(advanced)
            (advanced as? AdvancedHandler)?.interfaceHandler?.let(InterfaceHandlers::add)
        }
    }

    @JvmStatic
    fun afterUnregister(pos: GlobalPos) = AnTagRegistry.unregisterByPos(pos)

    @JvmStatic
    fun afterRegistryReset() = AnTagRegistry.reset()

    /** Nodeworks found no name binding for [apiName]: a tag claim, or null. */
    @JvmStatic
    fun findDerived(networkId: UUID?, apiName: String): BlockPos? = AnTagRegistry.findDerived(networkId, apiName)

    @JvmStatic
    fun handlersOnNetwork(networkId: UUID?, bound: Map<String, BlockPos>): Map<String, BlockPos> = AnTagRegistry.merged(networkId, bound)

    /** Nodeworks' claim label for [apiName], with the tag added when a tag holds the set. */
    @JvmStatic
    fun claimLabel(level: ServerLevel, networkId: UUID?, apiName: String, label: String?): String? {
        if (label == null) return null
        val bound = AnTagRegistry.findBound(networkId, apiName)
        val owner = bound ?: AnTagRegistry.findDerived(networkId, apiName) ?: return label
        // Nodeworks names a card by the made-up position it is registered under.
        if (owner is CardHandlerPos && label.startsWith(NodeworksTexts.HANDLER)) {
            val tag = owner.handler.activeTag.takeIf { bound == null }.orEmpty()
            return noted(owner.handler.ownerLabel(), if (tag.isEmpty()) "" else tr("owner.tag", tag))
        }
        if (bound != null) return label
        val note = AdvancedHandler.of(level.getBlockEntity(owner))?.claimNote().orEmpty()
        return noted(label, note)
    }

    /** Cut to what Nodeworks' packets take, a longer one would disconnect the player. */
    private fun noted(label: String, note: String) =
        (if (note.isEmpty()) label else tr("owner.noted", label, note)).take(MultiProcessingHandlerOpenData.MAX_CLAIM)

    // ---- Crafting Cards ------------------------------------------------------

    /** What handles recipes at [pos]: a Crafting Card isn't a block, its handler comes with its position. */
    @JvmStatic
    fun handlerAt(pos: BlockPos): BlockEntity? = (pos as? CardHandlerPos)?.handler

    /** The one-block network a Crafting Card works on, null for every other position. */
    @JvmStatic
    fun cardNetwork(pos: BlockPos): NetworkSnapshot? = (pos as? CardHandlerPos)?.handler?.cardNetwork()

    /** Cards on one machine share its reservation, which is saved under the machine's position. */
    @JvmStatic
    fun reservationPos(pos: BlockPos): BlockPos = (pos as? CardHandlerPos)?.machine ?: pos

    // ---- Diagnostic Tool -----------------------------------------------------

    private val pendingDiagnosticLine = ThreadLocal<String?>()
    private val diagnosticOutputs = ThreadLocal<String?>()

    /** The Diagnostic Tool lists a Multi-Processing Handler's sets: a Tags-mode Handler
     *  lists what its tag resolved to, and its binding line names the tag. */
    @JvmStatic
    fun diagnosticNames(entity: MultiProcessingHandlerBlockEntity, names: List<String>): List<String> {
        val advanced = AdvancedHandler.of(entity)
        diagnosticOutputs.set(if (advanced?.isInterface == true) tr("diagnostic.interface_outputs") else null)
        val line = advanced?.diagnosticLine()
        pendingDiagnosticLine.set(line)
        if (advanced == null || line == null) return names
        return (names + advanced.derivedSetNames()).distinct()
    }

    /** Swaps Nodeworks' binding line for the one
     *  [diagnosticNames] prepared, once. */
    @JvmStatic
    fun diagnosticDetail(detail: Any?): Any? {
        diagnosticFluid.get()?.let { fluid -> return if (detail is String) fluidDetail(detail, fluid) else detail }
        // An Interface Handler has no output channel.
        if (detail is String && detail.startsWith(NodeworksTexts.CHANNEL + NodeworksTexts.OUTPUTS)) diagnosticOutputs.get()?.let { return it }
        val line = pendingDiagnosticLine.get() ?: return detail
        if (detail !is String || !(detail.startsWith(NodeworksTexts.RECIPES) || detail == NodeworksTexts.NOT_BOUND)) return detail
        pendingDiagnosticLine.remove()
        return line
    }

    @JvmStatic
    fun diagnosticReset() {
        pendingDiagnosticLine.remove()
        diagnosticOutputs.remove()
        diagnosticFluid.remove()
    }

    private val diagnosticFluid = ThreadLocal<String?>()

    /** The Diagnostic Tool is about to describe [block]. */
    @JvmStatic
    fun diagnosticMeter(block: Connectable?) = diagnosticFluid.set(AdvancedMeter.fluidOf(block as? BlockEntity))

    /** Nodeworks' lines about a Storage Meter, for one that watches [fluid]. */
    private fun fluidDetail(detail: String, fluid: String): String = when {
        detail.startsWith(NodeworksTexts.TARGET) -> NodeworksTexts.TARGET + FluidRules.nameOf(fluid).string
        detail.startsWith(NodeworksTexts.STORED) -> "$detail mB"
        detail.startsWith(NodeworksTexts.THRESHOLD) && detail.last().isDigit() -> "$detail mB"
        else -> detail
    }

    // ---- Processing Sets -----------------------------------------------------

    private val heldTag = ThreadLocal<String?>()

    /** Nodeworks is about to write a recipe into [stack]: remember its tag. */
    @JvmStatic
    fun beforeSetRecipe(stack: ItemStack) = heldTag.set(AdvancedProcessingSet.getRecipeTag(stack))

    /** Put the tag back should the recipe write have dropped it. */
    @JvmStatic
    fun afterSetRecipe(stack: ItemStack) {
        val tag = heldTag.get()
        heldTag.remove()
        if (!tag.isNullOrEmpty() && AdvancedProcessingSet.getRecipeTag(stack).isEmpty()) AdvancedProcessingSet.setRecipeTag(stack, tag)
    }

    // ---- Micro Star Storage --------------------------------------------------

    /** What scripts call it, with a number behind it when there are several. */
    private const val STAR_ALIAS = "micro_star"

    /** A walk of the network came by [connectable]. Nodeworks only knows storage behind a Storage Card in a
     *  Node, so a Micro Star Storage goes on the list as one that has its own card. */
    @JvmStatic
    fun foundStar(connectable: Connectable?, nodes: MutableList<NodeSnapshot>) {
        val entity = connectable as? MicroStarBlockEntity ?: return
        val level = entity.level as? ServerLevel ?: return
        val stars = MicroStars.of(level)
        val star = stars.at(entity.blockPos) ?: return
        val corner = star.corner ?: return
        if (!level.isLoaded(corner) || nodes.any { it.pos == corner }) return
        val storage = StorageSideCapability(StarPos(corner, stars), StarSettings.FACE, star.settings.priority)
        val card = CardSnapshot(storage, STAR_ALIAS, 0, star.settings.channel)
        nodes += NodeSnapshot(corner, mapOf(StarSettings.FACE to listOf(card)))
    }

    /** The network has all its [nodes]. A Storage Card in a Node that faces a Micro Star Storage finds nothing there,
     *  but Nodeworks reads each block for one card only, which could be that one. */
    @JvmStatic
    fun foundAll(nodes: MutableList<NodeSnapshot>) {
        val stars = HashSet<BlockPos>()
        for (node in nodes) for (cards in node.sides.values) for (card in cards) (card.capability.adjacentPos as? StarPos)?.let(stars::add)
        if (stars.isEmpty()) return
        fun hides(card: CardSnapshot) = card.capability is StorageSideCapability && card.capability.adjacentPos.let { it !is StarPos && it in stars }
        nodes.replaceAll { node ->
            if (node.sides.values.none { it.any(::hides) }) node else node.copy(sides = node.sides.mapValues { (_, cards) -> cards.filterNot(::hides) })
        }
    }

    /** The [targets] of a job, which name the position and side of what the network had there. */
    @JvmStatic
    fun starTargets(level: ServerLevel, dimension: ResourceKey<Level>?, targets: List<Pair<BlockPos, Direction>>): List<Pair<BlockPos, Direction>> {
        val stars = MicroStars.of((if (dimension == null) level else level.server.getLevel(dimension)) ?: return targets)
        return targets.map { (pos, face) -> (if (face == StarSettings.FACE && stars.at(pos)?.corner == pos) StarPos(pos) else pos) to face }
    }

    /** What is in the Micro Star Storage at [pos]. */
    @JvmStatic
    fun starItems(level: ServerLevel, pos: StarPos): ItemStorageHandle? = starAt(level, pos)?.itemStorage(level.gameTime)

    @JvmStatic
    fun starSlots(level: ServerLevel, pos: StarPos): SlottedItemStorageHandle? = starAt(level, pos)?.slottedStorage(level.gameTime)

    @JvmStatic
    fun starFluids(level: ServerLevel, pos: StarPos): FluidStorageHandle? = starAt(level, pos)?.fluidStorage(level.gameTime)

    /** Whether the Micro Star Storage behind [card] takes [stack]. Null for any other storage, whose rules say so. */
    @JvmStatic
    fun starAccepts(card: StorageSideCapability, stack: ItemStack): Boolean? = starOf(card)?.accepts(stack)

    @JvmStatic
    fun starAccepts(card: StorageSideCapability, itemId: String, hasData: Boolean): Boolean? = starOf(card)?.accepts(itemId, hasData)

    @JvmStatic
    fun starAccepts(card: StorageSideCapability, resource: Resource): Boolean? = starOf(card)?.let { resource.type === FluidResourceType && it.acceptsFluid(resource.id) }

    private fun starOf(card: StorageSideCapability): MicroStar? = (card.adjacentPos as? StarPos)?.star

    private fun starAt(level: ServerLevel, pos: StarPos) = MicroStars.of(level).at(pos)?.takeIf { it.corner == pos }
}
