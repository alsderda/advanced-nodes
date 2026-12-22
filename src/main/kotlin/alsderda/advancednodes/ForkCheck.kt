package alsderda.advancednodes

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.FieldVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

/**
 * Advanced Nodes' Mixins target code only the alsderda Nodeworks fork has. Upstream
 * Nodeworks can share the fork's version number, so the mod version says nothing: this
 * reads the installed Nodeworks classes (without loading them) and stops the game with a
 * clear message when a member a Mixin needs is missing, rather than failing later inside
 * a Mixin error.
 */
object ForkCheck {

    /** Class -> the fields and methods Advanced Nodes' Mixins need on it. */
    internal val REQUIRED: Map<String, List<String>> = mapOf(
        "damien/nodeworks/block/entity/MultiProcessingHandlerBlockEntity" to
            listOf("legacyTagMode", "legacyRecipeTag", "legacyDistributed", "boundSetNames()", "handles()", "loadAdditional()", "saveAdditional()"),
        "damien/nodeworks/block/entity/ProcessingStorageBlockEntity" to listOf("setItem()", "loadAdditional()"),
        "damien/nodeworks/block/MultiProcessingHandlerBlock" to listOf("openMenu()"),
        "damien/nodeworks/screen/ProcessingSetScreenHandler" to listOf("saveMode", "saveRecipe()"),
        "damien/nodeworks/card/ProcessingSet" to listOf("use()", "appendHoverText()"),
        "damien/nodeworks/card/ProcessingSet\$Companion" to listOf("setRecipe()"),
        "damien/nodeworks/script/cpu/BlockHandlerRegistry" to listOf("byNetwork", "find()", "syncFromBE()", "unregisterByPos()"),
        "damien/nodeworks/script/cpu/BlockProcessingHandler" to listOf("invokeBatches\$common()", "inputCards()", "machineGroups()", "sendSteps()"),
        "damien/nodeworks/script/cpu/BlockProcessingHandler\$Machine" to listOf("slots", "topPriority"),
        "damien/nodeworks/script/cpu/BlockProcessingHandler\$StepSlot" to listOf("cards", "key", "ingredient", "perBatch"),
        "damien/nodeworks/script/cpu/StepOutcome" to listOf("getSent()", "getFull()", "getLost()", "getRetryAfter()"),
        "damien/nodeworks/script/cpu/CpuOpExecutor" to listOf("executeProcess()", "exclusiveHandlerFor()",
            "onPlanStarted()", "execute()", "executePull()", "cachedSnapshot", "insideTick", "onPlanCompleted()"),
        "damien/nodeworks/script/cpu/Operation" to listOf("saveToNBT()"),
        "damien/nodeworks/script/cpu/Operation\$Companion" to listOf("loadFromNBT()"),
        "damien/nodeworks/network/NetworkDiscovery" to listOf("discoverNetwork()"),
        "damien/nodeworks/script/CraftTreeBuilder" to listOf("buildCraftTree()", "buildInternal()"),
        "damien/nodeworks/network/NetworkSnapshot" to listOf("findInstructionSet()", "findProcessingApi()"),
        "damien/nodeworks/script/cpu/HandlerReservations" to listOf("holder()", "reserve()"),
        "damien/nodeworks/block/entity/CraftingCoreBlockEntity" to
            listOf("clearOpResume()", "clearOpState()", "saveAdditional()", "loadAdditional()", "setLevel()"),
        "damien/nodeworks/script/cpu/MachineBank" to listOf("probes", "probed", "probeEnoughFor()", "plan()", "dispatch()"),
        "damien/nodeworks/script/cpu/CpuSelection" to listOf("ORDER", "select()"),
        "damien/nodeworks/script/SchedulerImpl" to listOf("pendingJobs"),
        "damien/nodeworks/screen/ProcessingHandlerServerLogic" to listOf("claimedBy()"),
        "damien/nodeworks/item/DiagnosticToolItem" to listOf("useOn()"),
        "damien/nodeworks/item/NodeBlockItem" to listOf("useOn()"),
        "damien/nodeworks/block/entity/InstructionStorageBlockEntity" to listOf("<init>()"),
        "damien/nodeworks/block/entity/InventoryTerminalBlockEntity" to listOf("<init>()"),
        "damien/nodeworks/block/entity/BroadcastAntennaBlockEntity" to listOf("<init>()", "setItem()"),
        "damien/nodeworks/block/BroadcastAntennaBlock" to listOf("useWithoutItem()"),
        "damien/nodeworks/block/AntennaSegmentBlock" to listOf("getCloneItemStack()"),
        "damien/nodeworks/screen/InventoryTerminalMenu" to listOf("source", "crystalHolderProvider", "craftingContainer",
            "serverLevel", "snapshot", "handleCraftRequest()"),
        "damien/nodeworks/screen/CardSettingsMenu" to listOf("<init>()", "setCardName()", "removed()", "stillValid()"),
        "damien/nodeworks/screen/StorageCardMenu" to listOf("<init>()", "setCardName()", "removed()", "stillValid()"),
        "damien/nodeworks/screen/TransferCardMenu" to listOf("<init>()", "setCardName()", "removed()", "stillValid()"),
        "damien/nodeworks/screen/NodeSideScreenHandler" to listOf("getNodePos()", "getActiveSide()", "quickMoveStack()"),
        "damien/nodeworks/screen/NodeSideScreenHandler\$CardOnlySlot" to listOf("mayPlace()"),
        "damien/nodeworks/screen/NodeSideScreenHandler\$Companion" to listOf("clientFactory()"),
        "damien/nodeworks/block/entity/NodeBlockEntity" to listOf("canPlaceItem()", "canPlaceItemThroughFace()"),
        "damien/nodeworks/block/NodeBlock\$Companion" to listOf("tryQuickPlaceCard()"),
    )

    /** As [REQUIRED], for classes only a client can load: screens, and Nodeworks' JEI plugin
     *  (whose Mixins do nothing without JEI). */
    internal val CLIENT: Map<String, List<String>> = mapOf(
        "damien/nodeworks/screen/InventoryTerminalScreen" to
            listOf("craftX", "craftY", "craftingCollapsed", "computeLayout()", "init()", "extractBackground()", "extractRenderState()", "mouseClicked()", "mouseScrolled()", "keyPressed()", "charTyped()",
                "repo", "layout", "gridX", "gridY", "scrollOffset", "searchBox", "searchW", "playerMainGrid", "playerHotbarGrid", "channelPicker", "channelBtnX",
                "craftDialogueItemId", "onNetworkSynced()", "sideButtonTooltip()", "mouseDragged()", "mouseReleased()", "getCraftSlotAt()", "isCraftOutputAt()", "getMAX_PINNED()", "handleDropAtCursor()"),
        "damien/nodeworks/screen/InventoryRepo" to listOf("entries", "viewDirty", "matchesKindMode()", "matchesSearch()"),
        "damien/nodeworks/screen/widget/ScrollableCountField" to listOf("mouseScrolled()", "getCurrentValue()", "setCurrentValue()"),
        "damien/nodeworks/screen/NodeSideScreen" to listOf("mouseClicked()"),
        "damien/nodeworks/render/NodeRenderer" to listOf("CARD_COLORS"),
        "damien/nodeworks/integration/jei/InventoryTerminalCraftOutputHandler" to listOf("transferRecipe()"),
        "damien/nodeworks/integration/jei/InventoryTerminalTransferHandler" to listOf("transferRecipe()"),
        "damien/nodeworks/integration/jei/ChanceOutputs" to listOf("detect()"),
    )

    /** Null when the installed Nodeworks will do, otherwise what is wrong. */
    fun problem(loader: ClassLoader = ForkCheck::class.java.classLoader): String? {
        val missing = ArrayList<String>()
        for ((owner, members) in REQUIRED + CLIENT) {
            val found = members(loader, owner)
            if (found == null) {
                missing += owner.replace('/', '.')
                continue
            }
            for (member in members) if (member !in found) missing += "${owner.substringAfterLast('/')}.$member"
        }
        if (missing.isEmpty()) return null
        return "Advanced Nodes needs the alsderda fork of Nodeworks (${BuildInfo.FORK_VERSION}, tested at ${BuildInfo.FORK_REVISION}). " +
            "The installed Nodeworks lacks: ${missing.joinToString()}. It is probably the upstream build or a different fork revision."
    }

    /** Field names and `method()` names of [owner], null when the class isn't there. */
    private fun members(loader: ClassLoader, owner: String): Set<String>? {
        val bytes = loader.getResourceAsStream("$owner.class")?.use { it.readBytes() } ?: return null
        val out = HashSet<String>()
        ClassReader(bytes).accept(object : ClassVisitor(Opcodes.ASM9) {
            override fun visitField(access: Int, name: String, descriptor: String, signature: String?, value: Any?): FieldVisitor? {
                out += name
                return null
            }

            override fun visitMethod(access: Int, name: String, descriptor: String, signature: String?, exceptions: Array<out String>?): MethodVisitor? {
                out += "$name()"
                return null
            }
        }, ClassReader.SKIP_CODE)
        return out
    }
}
