package alsderda.advancednodes.card

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.config.AnServerConfig
import alsderda.advancednodes.handler.RefillMode
import alsderda.advancednodes.tag.RecipeTags
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import damien.nodeworks.screen.ProcessingHandlerOpenData
import damien.nodeworks.screen.widget.RelDir
import net.minecraft.core.Registry
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack

/** What a Crafting Card handles. Everything but [recipes] is the Advanced card's. */
data class CraftingCardSettings(
    /** Recipe ids of Processing Sets. */
    val recipes: List<String> = emptyList(),
    /** Handle every recipe with [tag] instead of [recipes]. Each mode keeps its own choice. */
    val tagMode: Boolean = false,
    val tag: String = "",
    /** The sides of the block inputs go in and outputs come out, null for the one the card touches. */
    val insertFace: RelDir? = null,
    val extractFace: RelDir? = null,
    /** Let several recipes run in the machine at once, as Nodeworks' Multi-Processing Handler can. */
    val parallel: Boolean = false,
    /** See [alsderda.advancednodes.policy.SharedTimeout]. */
    val sharedTimeout: Boolean = false,
    /** See [alsderda.advancednodes.policy.Refill]. */
    val refill: RefillMode = RefillMode.EMPTY,
) {
    /** Brought into range, and without what the plain card can't do. */
    fun sane(advanced: Boolean): CraftingCardSettings {
        val kept = recipes.filter { it.isNotEmpty() && it.length <= ProcessingHandlerOpenData.MAX_API_NAME }.distinct().take(MAX_RECIPES)
        return if (advanced) copy(recipes = kept, tag = RecipeTags.normalize(tag)) else CraftingCardSettings(kept)
    }

    companion object {
        /** The most the config can allow. */
        const val MAX_RECIPES = 256

        /** How many recipes a card works with. */
        fun maxRecipes(advanced: Boolean) = if (advanced) AnServerConfig.advancedCraftingCard.maxRecipes else AnServerConfig.craftingCard.maxRecipes

        private val FACES = RelDir.entries

        val CODEC: Codec<CraftingCardSettings> = RecordCodecBuilder.create { i ->
            i.group(
                Codec.STRING.listOf().optionalFieldOf("recipes", emptyList()).forGetter(CraftingCardSettings::recipes),
                Codec.BOOL.optionalFieldOf("tag_mode", false).forGetter(CraftingCardSettings::tagMode),
                Codec.STRING.optionalFieldOf("tag", "").forGetter(CraftingCardSettings::tag),
                Codec.STRING.optionalFieldOf("insert_face", "").forGetter { it.insertFace?.name.orEmpty() },
                Codec.STRING.optionalFieldOf("extract_face", "").forGetter { it.extractFace?.name.orEmpty() },
                Codec.BOOL.optionalFieldOf("parallel", false).forGetter(CraftingCardSettings::parallel),
                Codec.BOOL.optionalFieldOf("shared_timeout", false).forGetter(CraftingCardSettings::sharedTimeout),
                Codec.STRING.optionalFieldOf("refill", RefillMode.EMPTY.key).forGetter { it.refill.key },
            ).apply(i) { recipes, tagMode, tag, insert, extract, parallel, sharedTimeout, refill ->
                CraftingCardSettings(recipes, tagMode, tag, FACES.firstOrNull { it.name == insert }, FACES.firstOrNull { it.name == extract }, parallel, sharedTimeout, RefillMode.byKey(refill)).sane(true)
            }
        }

        val STREAM_CODEC: StreamCodec<FriendlyByteBuf, CraftingCardSettings> = StreamCodec.of(
            { buf, s ->
                buf.writeVarInt(s.recipes.size)
                for (name in s.recipes) buf.writeUtf(name, ProcessingHandlerOpenData.MAX_API_NAME)
                buf.writeBoolean(s.tagMode)
                buf.writeUtf(s.tag, RecipeTags.MAX_LENGTH)
                buf.writeVarInt((s.insertFace?.ordinal ?: -1) + 1)
                buf.writeVarInt((s.extractFace?.ordinal ?: -1) + 1)
                buf.writeBoolean(s.parallel)
                buf.writeBoolean(s.sharedTimeout)
                buf.writeVarInt(s.refill.id)
            },
            { buf ->
                val n = buf.readVarInt()
                require(n in 0..MAX_RECIPES) { "too many recipes: $n" }
                CraftingCardSettings(
                    List(n) { buf.readUtf(ProcessingHandlerOpenData.MAX_API_NAME) }, buf.readBoolean(), buf.readUtf(RecipeTags.MAX_LENGTH),
                    FACES.getOrNull(buf.readVarInt() - 1), FACES.getOrNull(buf.readVarInt() - 1), buf.readBoolean(), buf.readBoolean(),
                    RefillMode.byId(buf.readVarInt()) ?: RefillMode.EMPTY,
                )
            },
        )

        private val DEFAULT = CraftingCardSettings()

        lateinit var COMPONENT: DataComponentType<CraftingCardSettings>
            private set

        internal fun register() {
            COMPONENT = Registry.register(
                BuiltInRegistries.DATA_COMPONENT_TYPE, Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, "crafting_card_settings"),
                DataComponentType.builder<CraftingCardSettings>().persistent(CODEC).networkSynchronized(STREAM_CODEC).build(),
            )
        }

        fun of(stack: ItemStack): CraftingCardSettings = stack.get(COMPONENT) ?: DEFAULT

        fun set(stack: ItemStack, settings: CraftingCardSettings) {
            if (settings == DEFAULT) stack.remove(COMPONENT) else stack.set(COMPONENT, settings)
        }
    }
}
