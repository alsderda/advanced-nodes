package alsderda.advancednodes.meter

import alsderda.advancednodes.bridge.AdvancedStateHolder
import alsderda.advancednodes.card.FluidRules
import alsderda.advancednodes.craft.CraftProblems
import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.registry.AnBlockEntities
import alsderda.advancednodes.stock.Craftables
import damien.nodeworks.block.entity.StorageMeterBlockEntity
import damien.nodeworks.network.ChannelFilter
import damien.nodeworks.network.NetworkDiscovery
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.script.BlockCraftSubmitter
import damien.nodeworks.script.NetworkInventoryCache
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.material.Fluid
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput

/**
 * The fluid an Advanced Storage Meter watches, kept on a Nodeworks [StorageMeterBlockEntity]
 * whose type is Advanced Nodes' (see [AnBlockEntities.ADVANCED_STORAGE_METER]). While there is
 * one, the meter's own target is empty and its threshold and count are in millibuckets.
 */
class AdvancedMeter private constructor(val entity: StorageMeterBlockEntity) {

    /** Null while the meter watches an item, or nothing. */
    var fluid: Fluid? = null
        private set

    var settings: MeterSettings
        get() = MeterSettings(entity.target, fluid, entity.threshold, entity.channel.toNbtInt(), entity.autocraftEnabled)
        set(value) {
            val sane = value.sane()
            if (sane.fluid != null) watch(sane.fluid)
            else if (fluid != null || !ItemStack.matches(sane.item, entity.target)) entity.target = sane.item
            if (entity.threshold != sane.threshold) entity.threshold = sane.threshold
            if (entity.channel.toNbtInt() != sane.channel) entity.channel = ChannelFilter.fromNbtInt(sane.channel)
            if (entity.autocraftEnabled != sane.autocraft) entity.autocraftEnabled = sane.autocraft
        }

    /** Watches [next] from now on, with the same threshold in millibuckets if it was an item before. */
    fun watch(next: Fluid) {
        if (next === fluid) return
        val threshold = if (fluid == null) MeterSettings.convert(entity.threshold, toFluid = true) else entity.threshold
        entity.target = ItemStack.EMPTY
        fluid = next
        // They are about crafting what it watched.
        entity.errorLines.clear()
        entity.threshold = threshold
    }

    /** The meter was given an item to watch, or nothing. */
    private fun targetSet() {
        if (fluid == null) return
        fluid = null
        entity.threshold = MeterSettings.convert(entity.threshold, toFluid = false)
    }

    companion object {
        private const val KEY_FLUID = "advanced_nodes_fluid"

        /** The Advanced state of [entity], null when it is not an Advanced Storage Meter. */
        @JvmStatic
        fun of(entity: BlockEntity?): AdvancedMeter? {
            if (entity !is StorageMeterBlockEntity || !AnBlockEntities.isAdvancedMeter(entity.type)) return null
            val holder = entity as AdvancedStateHolder
            (holder.advancedNodesState as? AdvancedMeter)?.let { return it }
            return AdvancedMeter(entity).also { holder.advancedNodesState = it }
        }

        @JvmStatic
        fun fluidOf(entity: BlockEntity?): Fluid? = of(entity)?.fluid

        @JvmStatic
        fun targetSet(entity: StorageMeterBlockEntity) {
            of(entity)?.targetSet()
        }

        /** How much of its fluid the meter's channel holds, null for a meter that doesn't watch one. */
        @JvmStatic
        fun count(entity: StorageMeterBlockEntity, cache: NetworkInventoryCache, channel: ChannelFilter): Long? {
            val id = FluidRules.idOf(fluidOf(entity) ?: return null)
            if (channel is ChannelFilter.Color) return cache.channelFluidCounts(channel.color)[id] ?: 0L
            return cache.fluidAmount(id)
        }

        /** Orders the fluid the meter watches, null for a meter that doesn't watch one. */
        @JvmStatic
        fun submit(entity: StorageMeterBlockEntity, level: ServerLevel, amount: Int, channel: ChannelFilter): BlockCraftSubmitter.Result? {
            val fluid = FluidRules.resource(fluidOf(entity) ?: return null)
            // Without a recipe Nodeworks would take the fluid out of storage and put it back.
            if (!Craftables.has(level, NetworkDiscovery.discoverNetwork(level, entity.blockPos), CraftTarget(fluid)))
                return BlockCraftSubmitter.Result.Failed(CraftProblems.NO_RECIPE.title.string)
            return BlockCraftSubmitter.submit(level, entity.blockPos, fluid, amount, channel) {
                (entity.threshold - BlockCraftSubmitter.stored(level, entity.blockPos, fluid, channel)).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            }
        }

        /** Whether [stack] is the bucket of the fluid the meter watches. */
        @JvmStatic
        fun isBucketOfFluid(entity: BlockEntity?, stack: ItemStack): Boolean = fluidOf(entity)?.let { it === FluidRules.fluidIn(stack.item) } == true

        @JvmStatic
        fun save(entity: StorageMeterBlockEntity, output: ValueOutput) {
            fluidOf(entity)?.let { output.putString(KEY_FLUID, FluidRules.idOf(it)) }
        }

        /** Runs after the rest is loaded: setting the target, as that does, forgets the fluid. */
        @JvmStatic
        fun load(entity: StorageMeterBlockEntity, input: ValueInput) {
            val meter = of(entity) ?: return
            meter.fluid = Identifier.tryParse(input.getStringOr(KEY_FLUID, ""))
                ?.let { BuiltInRegistries.FLUID.getOptional(it).orElse(null) }?.takeIf { it !== Fluids.EMPTY }
        }

        /** Opens the Advanced Storage Meter's screen, false for an ordinary meter. */
        @JvmStatic
        fun openMenu(player: ServerPlayer, entity: BlockEntity?): Boolean {
            val meter = of(entity) ?: return false
            PlatformServices.menu.openExtendedMenu(
                player,
                Component.translatable("block.advanced_nodes.advanced_storage_meter"),
                MeterOpenData(meter.entity.blockPos, meter.settings),
                MeterOpenData.STREAM_CODEC,
                { syncId, inventory, _ -> AdvancedMeterMenu(syncId, inventory, MeterOpenData(meter.entity.blockPos, meter.settings)) },
            )
            return true
        }
    }
}
