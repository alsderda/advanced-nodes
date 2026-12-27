package alsderda.advancednodes.node

import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.stock.StockRules
import com.mojang.serialization.MapCodec
import damien.nodeworks.block.NodeBlock
import damien.nodeworks.block.entity.NodeBlockEntity
import damien.nodeworks.script.cpu.CraftPlan
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.ContainerHelper
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput

/**
 * The Advanced Node: a Nodeworks Node in every way, whose cards can be configured without
 * taking them out. Right-click a card in its screen to open the card's settings, see
 * [NodeCardEdit]. It is also the only Node that runs Advanced Nodes' own cards, [AddonCard].
 */
class AdvancedNodeBlock(properties: Properties) : NodeBlock(properties) {
    companion object {
        val ADVANCED_CODEC: MapCodec<AdvancedNodeBlock> = simpleCodec(::AdvancedNodeBlock)
    }

    override fun codec(): MapCodec<out BaseEntityBlock> = ADVANCED_CODEC

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = AdvancedNodeBlockEntity(pos, state)

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? =
        if (level.isClientSide || type !== AnBlockEntities.ADVANCED_NODE) null
        else BlockEntityTicker { l, _, _, entity -> (entity as AdvancedNodeBlockEntity).tickCards(l as ServerLevel) }
}

class AdvancedNodeBlockEntity(pos: BlockPos, state: BlockState) : NodeBlockEntity(AnBlockEntities.ADVANCED_NODE, pos, state) {
    private companion object {
        const val CARDS = "advanced_nodes_cards"
        val TRANSFER_SETTINGS = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(TransferSettings.COMPONENT).toString()
    }

    /** The stack each slot held when it was last looked at. Nodeworks replaces the stack
     *  whenever a slot changes, so comparing references finds every change. */
    private val seen = arrayOfNulls<ItemStack>(TOTAL_SLOTS)
    private val runtimes = arrayOfNulls<CardRuntime>(TOTAL_SLOTS)
    private var anyRuntime = false

    /** A slot is one card, though Advanced Nodes' cards stack. */
    override fun getMaxStackSize(): Int = 1

    /** A hopper would otherwise add to a card that is there, it only looks at the item's own limit. */
    override fun canPlaceItem(slot: Int, stack: ItemStack): Boolean = getItem(slot).isEmpty && super.canPlaceItem(slot, stack)

    /** When cards may order crafts, some time after loading: chunks load one by one, and an order
     *  from before may be on a CPU that isn't there yet. */
    private var settledAt = -1L
    val settled: Boolean get() = settledAt in 0..(level?.gameTime ?: -1L)

    /** Whether a card in here waits for [plan]. */
    fun ordered(plan: CraftPlan): Boolean = runtimes.any { it?.ordered(plan) == true }

    fun delivered(plan: CraftPlan, stack: ItemStack, count: Int) {
        for (runtime in runtimes) runtime?.delivered(plan, stack, count)
    }

    fun runtime(side: Direction, slot: Int): CardRuntime? = runtimes[side.ordinal * SLOTS_PER_SIDE + slot]

    fun tickCards(level: ServerLevel) {
        if (settledAt < 0) settledAt = level.gameTime + StockRules.SETTLE_TICKS
        for (i in 0 until TOTAL_SLOTS) {
            val stack = getItem(i)
            // A hopper takes the last item out of the stack and leaves it there, empty.
            if (stack !== seen[i] || (stack.isEmpty && runtimes[i] != null)) slotChanged(i, stack)
        }
        if (!anyRuntime) return
        for (side in Direction.entries) {
            val offset = side.ordinal * SLOTS_PER_SIDE
            if ((offset until offset + SLOTS_PER_SIDE).none { runtimes[it] != null }) continue
            val works = level.isLoaded(worldPosition.relative(side)) && faceRole(side) == FaceRole.DEVICE
            for (i in offset until offset + SLOTS_PER_SIDE) {
                val runtime = runtimes[i] ?: continue
                if (works) runtime.tick(level) else runtime.suspend()
            }
        }
    }

    private fun slotChanged(index: Int, stack: ItemStack) {
        val card = stack.item as? AddonCard
        // New settings on the same card go to its runtime, which may have work under way.
        if (card == null || seen[index]?.item !== card) {
            runtimes[index]?.suspend()
            runtimes[index] = card?.createRuntime(this, Direction.entries[index / SLOTS_PER_SIDE], index % SLOTS_PER_SIDE)
        }
        seen[index] = stack
        runtimes[index]?.configure(stack)
        anyRuntime = runtimes.any { it != null }
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        val cards = output.child(CARDS)
        runtimes.forEachIndexed { i, runtime ->
            val card = cards.child("$i")
            runtime?.save(card)
            if (card.isEmpty) cards.discard("$i")
        }
        if (cards.isEmpty) output.discard(CARDS)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        val cards = input.child(CARDS).orElse(null) ?: return
        for (i in 0 until TOTAL_SLOTS) {
            val card = cards.child("$i").orElse(null) ?: continue
            slotChanged(i, getItem(i))
            runtimes[i]?.load(card)
        }
    }

    /** What the cards remember is no use to clients, nor are the rules of those that can have many: a client is
     *  disconnected by a block with more than 2 MB. Screens get the cards as a menu's items, with everything. */
    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = super.getUpdateTag(registries).also { tag ->
        tag.remove(CARDS)
        for (card in tag.getListOrEmpty(ContainerHelper.TAG_ITEMS)) {
            (card as? CompoundTag)?.getCompoundOrEmpty("components")?.remove(TRANSFER_SETTINGS)
        }
    }

    override fun setRemoved() {
        for (runtime in runtimes) runtime?.suspend()
        runtimes.fill(null)
        seen.fill(null)
        anyRuntime = false
        settledAt = -1L
        super.setRemoved()
    }
}
