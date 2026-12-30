package alsderda.advancednodes.tool

import alsderda.advancednodes.config.AnServerConfig
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.tags.TagKey
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState

/** What the config keeps the [FreeTool] from placing. */
object DeniedBlocks {
    private class Rules(val from: List<String>) {
        val tags: List<TagKey<Block>> = from.filter { it.startsWith("#") }.mapNotNull { Identifier.tryParse(it.drop(1)) }.map { TagKey.create(Registries.BLOCK, it) }
        val ids: Set<Identifier> = from.filterNot { it.startsWith("#") }.mapNotNullTo(HashSet(), Identifier::tryParse)

        fun match(block: BlockState) = BuiltInRegistries.BLOCK.getKey(block.block) in ids || tags.any { block.`is`(it) }
    }

    /** The client and the server of a singleplayer world both ask. */
    @Volatile
    private var rules = Rules(emptyList())

    fun has(item: Item): Boolean {
        val denied = AnServerConfig.buildingTools.deniedBlocks
        if (denied.isEmpty() || item !is BlockItem) return false
        val now = rules.takeIf { it.from == denied } ?: Rules(denied).also { rules = it }
        return now.match(item.block.defaultBlockState())
    }
}
