package alsderda.advancednodes.card

import damien.nodeworks.platform.ResourceKind
import damien.nodeworks.platform.PlatformServices
import damien.nodeworks.resource.FluidIds
import damien.nodeworks.resource.FluidResourceType
import damien.nodeworks.resource.Resource
import damien.nodeworks.script.FilterRule
import damien.nodeworks.script.matches
import java.util.regex.Pattern
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.material.Fluid
import net.minecraft.world.level.material.Fluids

/** Fluids in the rules of a card, written as Nodeworks does: `$fluid:` and then an id, tag or pattern.
 *  Fluids go by their ids, which have the data of those that carry some, see [FluidIds]. */
object FluidRules {
    const val PREFIX = "\$fluid:"
    const val BUCKET = 1000

    /** All fluids but the flowing ones, which no tank holds. */
    fun sources(): List<Fluid> = BuiltInRegistries.FLUID.filter { it !== Fluids.EMPTY && it.defaultFluidState().isSource }

    fun idOf(fluid: Fluid): String = BuiltInRegistries.FLUID.getKey(fluid).toString()

    fun nameOf(id: String): Component = FluidResourceType.name(id)

    fun isFluid(rule: String): Boolean = rule.trimStart().startsWith(PREFIX)

    /** The rule for the one fluid with this [id]. */
    fun rule(id: String): String = PREFIX + id

    fun rule(fluid: Fluid): String = rule(idOf(fluid))

    fun resource(id: String): Resource = Resource(FluidResourceType, id)

    fun resource(fluid: Fluid): Resource = resource(idOf(fluid))

    /** The id of the one fluid [rule] names, with its data. Null for anything else. */
    fun fluidOf(rule: String): String? {
        if (!isFluid(rule)) return null
        val id = rule.trim().removePrefix(PREFIX)
        if (FluidIds.fluid(id) == null) return null
        // Typed by hand, the same data can be written in other ways.
        return FluidIds.of(FluidIds.bare(id), FluidIds.data(id) ?: return null)
    }

    /** The fluid a [bucket] is full of, null for anything that isn't its bucket. */
    fun fluidIn(bucket: ItemStack): String? =
        PlatformServices.storage.fluidHeldBy(bucket)?.fluidId?.takeIf { bucketOf(it)?.item === bucket.item }

    /** Null when no bucket holds the fluid with this [id]. */
    fun bucketOf(id: String): ItemStack? = PlatformServices.storage.bucketOf(id)

    /** An [amount] of buckets as millibuckets of the fluid in them, or back. */
    fun convert(amount: Int, toFluid: Boolean): Long = if (toFluid) amount.toLong() * BUCKET else (amount.toLong() + BUCKET - 1) / BUCKET

    /** What [rule] matches by fluid id, nothing for a rule about items. */
    fun matcher(rule: String, registries: HolderLookup.Provider): (String) -> Boolean {
        // Only the prefix is a rule that isn't finished, it must not stand for every fluid.
        if (!isFluid(rule) || rule.trim() == PREFIX) return { false }
        val filter = FilterRule.parse(rule.trim(), registries)
        val pattern = regexOf(filter) ?: return { filter.matches(it, ResourceKind.FLUID) }
        val known = HashMap<String, Boolean>()
        return { id -> known.getOrPut(id) { PatternLimit.matches(pattern, FluidIds.bare(id)) } }
    }

    private fun regexOf(filter: FilterRule): Pattern? = when (filter) {
        is FilterRule.Regex -> filter.pattern
        is FilterRule.Kinded -> if (filter.kind == ResourceKind.FLUID) regexOf(filter.inner) else null
        else -> null
    }
}
