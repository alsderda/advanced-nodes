package alsderda.advancednodes.craft

import com.mojang.datafixers.util.Either
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import damien.nodeworks.resource.Resource
import damien.nodeworks.resource.ResourceTypes
import damien.nodeworks.script.RecipeIngredient
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.ItemStackTemplate

/** One thing a network can be asked to craft: an [item] with its data or a [resource], which is
 *  a fluid. Never both. */
data class CraftTarget(val item: ItemStackTemplate?, val resource: Resource?) {
    constructor(item: ItemStackTemplate) : this(item.withCount(1), null)
    constructor(resource: Resource) : this(null, resource)

    /** What recipes and the CPU call it. */
    val id: String get() = resource?.key ?: BuiltInRegistries.ITEM.getKey(item!!.item().value()).toString()

    /** Empty for a resource. */
    fun stack(): ItemStack = item?.create() ?: ItemStack.EMPTY

    fun ingredient(): RecipeIngredient = resource?.let { RecipeIngredient.of(it, 1) } ?: RecipeIngredient(stack(), 1)

    fun name(): Component = resource?.name ?: stack().hoverName

    /** [count] items, or that many buckets in the unit storage counts in. */
    fun amountOf(count: Int): Long = count * (resource?.type?.amountPerPoint ?: 1L)

    companion object {
        /** Null for an empty stack. */
        fun of(stack: ItemStack): CraftTarget? = if (stack.isEmpty) null else CraftTarget(ItemStackTemplate.fromNonEmptyStack(stack.copyWithCount(1)))

        fun of(ingredient: RecipeIngredient): CraftTarget? = ingredient.resource?.let { CraftTarget(it) } ?: of(ingredient.stack)

        private val RESOURCE_CODEC: Codec<Resource> = Codec.STRING.comapFlatMap(
            { key -> ResourceTypes.of(key)?.let { DataResult.success(it) } ?: DataResult.error { "Not a resource: $key" } }, Resource::key,
        )

        /** An item is written as it always was, a resource is its key. */
        val CODEC: Codec<CraftTarget> = Codec.either(RESOURCE_CODEC, ItemStackTemplate.CODEC).xmap(
            { either -> either.map({ CraftTarget(it) }, { CraftTarget(it) }) },
            { target -> if (target.resource != null) Either.left(target.resource) else Either.right(target.item!!) },
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, CraftTarget> = StreamCodec.of(
            { buf, target ->
                buf.writeBoolean(target.resource != null)
                if (target.resource != null) ByteBufCodecs.STRING_UTF8.encode(buf, target.resource.key)
                else ItemStackTemplate.STREAM_CODEC.encode(buf, target.item!!)
            },
            { buf ->
                if (buf.readBoolean()) ByteBufCodecs.STRING_UTF8.decode(buf).let { key -> CraftTarget(requireNotNull(ResourceTypes.of(key)) { "Not a resource: $key" }) }
                else CraftTarget(ItemStackTemplate.STREAM_CODEC.decode(buf))
            },
        )
    }
}
