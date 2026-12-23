package alsderda.advancednodes.card

import damien.nodeworks.platform.ResourceKind
import damien.nodeworks.resource.FluidResourceType
import damien.nodeworks.resource.Resource
import damien.nodeworks.script.FilterRule
import damien.nodeworks.script.matches
import java.util.regex.Pattern
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.world.level.material.Fluid
import net.minecraft.world.level.material.Fluids

/** Fluids in the rules of a card, written as Nodeworks does: `$fluid:` and then an id, tag or pattern. */
object FluidRules {
    const val PREFIX = "\$fluid:"
    const val BUCKET = 1000

    /** Every bucket and what is in it. A fluid without a bucket of its own is not listed, nor is a
     *  bucket that holds more than the fluid, such as one with a fish. */
    private val inBuckets: Map<Item, Fluid> by lazy {
        sources().filter { it.bucket !== Items.AIR }.associateBy { it.bucket }
    }

    /** All fluids but the flowing ones, which no tank holds. */
    fun sources(): List<Fluid> = BuiltInRegistries.FLUID.filter { it !== Fluids.EMPTY && it.defaultFluidState().isSource }

    fun idOf(fluid: Fluid): String = BuiltInRegistries.FLUID.getKey(fluid).toString()

    fun nameOf(fluid: Fluid) = fluid.fluidType.description

    fun isFluid(rule: String): Boolean = rule.trimStart().startsWith(PREFIX)

    /** The rule for one [fluid]. */
    fun rule(fluid: Fluid): String = PREFIX + idOf(fluid)

    fun resource(fluid: Fluid): Resource = Resource(FluidResourceType, idOf(fluid))

    /** The one fluid [rule] names, null for anything else. */
    fun fluidOf(rule: String): Fluid? = if (!isFluid(rule)) null else
        Identifier.tryParse(rule.trim().removePrefix(PREFIX))?.let { BuiltInRegistries.FLUID.getOptional(it).orElse(null) }?.takeIf { it !== Fluids.EMPTY }

    fun fluidIn(bucket: Item): Fluid? = inBuckets[bucket]

    /** Null when [fluid] has no bucket. */
    fun bucketOf(fluid: Fluid): Item? = fluid.bucket.takeIf { it !== Items.AIR }

    /** An [amount] of buckets as millibuckets of the fluid in them, or back. */
    fun convert(amount: Int, toFluid: Boolean): Long = if (toFluid) amount.toLong() * BUCKET else (amount.toLong() + BUCKET - 1) / BUCKET

    /** What [rule] matches by fluid id, nothing for a rule about items. */
    fun matcher(rule: String, registries: HolderLookup.Provider): (String) -> Boolean {
        // Only the prefix is a rule that isn't finished, it must not stand for every fluid.
        if (!isFluid(rule) || rule.trim() == PREFIX) return { false }
        val filter = FilterRule.parse(rule.trim(), registries)
        val pattern = regexOf(filter) ?: return { filter.matches(it, ResourceKind.FLUID) }
        val known = HashMap<String, Boolean>()
        return { id -> known.getOrPut(id) { PatternLimit.matches(pattern, id) } }
    }

    private fun regexOf(filter: FilterRule): Pattern? = when (filter) {
        is FilterRule.Regex -> filter.pattern
        is FilterRule.Kinded -> if (filter.kind == ResourceKind.FLUID) regexOf(filter.inner) else null
        else -> null
    }
}
