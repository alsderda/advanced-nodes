// MC 26.1.2 marks CreativeModeTab.Output as `protected`, as Nodeworks notes in its own tab.
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
package alsderda.advancednodes.registry

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.item.AdvancedUpgradeItem
import alsderda.advancednodes.screen.AdvancedHandlerMenu
import alsderda.advancednodes.screen.AdvancedHandlerOpenData
import alsderda.advancednodes.screen.TagEditorMenu
import alsderda.advancednodes.screen.TagEditorOpenData
import damien.nodeworks.block.MultiProcessingHandlerBlock
import damien.nodeworks.block.ProcessingStorageBlock
import damien.nodeworks.block.entity.MultiProcessingHandlerBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.card.ProcessingSet
import net.minecraft.core.BlockPos
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.CreativeModeTab
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension

private fun id(path: String): Identifier = Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, path)

/**
 * The Advanced blocks are Nodeworks' own block classes registered under Advanced Nodes'
 * ids, so Nodeworks treats them as what they are (a Processing Storage, a Multi-Processing
 * Handler) everywhere. Advanced Nodes' Mixins tell them apart by these instances.
 */
object AnBlocks {
    lateinit var ADVANCED_PROCESSING_STORAGE: Block
        private set
    lateinit var ADVANCED_MULTI_PROCESSING_HANDLER: Block
        private set

    fun isAdvancedStorage(block: Block): Boolean = ::ADVANCED_PROCESSING_STORAGE.isInitialized && block === ADVANCED_PROCESSING_STORAGE
    fun isAdvancedHandler(block: Block): Boolean = ::ADVANCED_MULTI_PROCESSING_HANDLER.isInitialized && block === ADVANCED_MULTI_PROCESSING_HANDLER

    internal fun register() {
        ADVANCED_PROCESSING_STORAGE = block(
            "advanced_processing_storage", ::ProcessingStorageBlock,
            BlockBehaviour.Properties.of().strength(3.0f, 6.0f).requiresCorrectToolForDrops(),
        )
        ADVANCED_MULTI_PROCESSING_HANDLER = block(
            "advanced_multi_processing_handler", ::MultiProcessingHandlerBlock,
            BlockBehaviour.Properties.of().strength(3.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion(),
        )
    }

    private fun block(path: String, factory: (BlockBehaviour.Properties) -> Block, properties: BlockBehaviour.Properties): Block {
        val identifier = id(path)
        // 26.1: properties must know their id before the block is built.
        val block = factory(properties.setId(ResourceKey.create(Registries.BLOCK, identifier)))
        Registry.register(BuiltInRegistries.BLOCK, identifier, block)
        val item = BlockItem(block, Item.Properties().setId(ResourceKey.create(Registries.ITEM, identifier)).useBlockDescriptionPrefix())
        Registry.register(BuiltInRegistries.ITEM, identifier, item)
        return block
    }
}

object AnItems {
    /** Nodeworks' Processing Set item under Advanced Nodes' id, see
     *  [alsderda.advancednodes.item.AdvancedProcessingSet]. */
    lateinit var ADVANCED_PROCESSING_SET: Item
        private set
    lateinit var ADVANCED_UPGRADE: Item
        private set

    fun isAdvancedSet(item: Item): Boolean = ::ADVANCED_PROCESSING_SET.isInitialized && item === ADVANCED_PROCESSING_SET

    internal fun register() {
        ADVANCED_PROCESSING_SET = item("advanced_processing_set", ::ProcessingSet, Item.Properties().stacksTo(64))
        ADVANCED_UPGRADE = item("advanced_upgrade", ::AdvancedUpgradeItem, Item.Properties().stacksTo(64))
    }

    private fun item(path: String, factory: (Item.Properties) -> Item, properties: Item.Properties): Item {
        val identifier = id(path)
        val item = factory(properties.setId(ResourceKey.create(Registries.ITEM, identifier)))
        return Registry.register(BuiltInRegistries.ITEM, identifier, item)
    }
}

/**
 * Advanced Nodes' block entity types. Each builds Nodeworks' own block entity, which
 * Advanced Nodes' Mixin switches to this type when its block is the Advanced one, so the
 * block saves and reloads as Advanced and Nodeworks still sees its own class.
 */
object AnBlockEntities {
    lateinit var ADVANCED_PROCESSING_STORAGE: BlockEntityType<ProcessingStorageBlockEntity>
        private set
    lateinit var ADVANCED_MULTI_PROCESSING_HANDLER: BlockEntityType<MultiProcessingHandlerBlockEntity>
        private set

    fun isAdvancedStorage(type: BlockEntityType<*>): Boolean = ::ADVANCED_PROCESSING_STORAGE.isInitialized && type === ADVANCED_PROCESSING_STORAGE
    fun isAdvancedHandler(type: BlockEntityType<*>): Boolean = ::ADVANCED_MULTI_PROCESSING_HANDLER.isInitialized && type === ADVANCED_MULTI_PROCESSING_HANDLER

    internal fun register() {
        ADVANCED_PROCESSING_STORAGE = type("advanced_processing_storage", ::ProcessingStorageBlockEntity, AnBlocks.ADVANCED_PROCESSING_STORAGE)
        ADVANCED_MULTI_PROCESSING_HANDLER = type("advanced_multi_processing_handler", ::MultiProcessingHandlerBlockEntity, AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER)
    }

    private fun <T : net.minecraft.world.level.block.entity.BlockEntity> type(
        path: String, factory: (BlockPos, BlockState) -> T, block: Block,
    ): BlockEntityType<T> {
        val supplier = BlockEntityType.BlockEntitySupplier<T> { pos, state -> factory(pos, state) }
        return Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id(path), BlockEntityType(supplier, block))
    }
}

object AnMenus {
    lateinit var ADVANCED_MULTI_PROCESSING_HANDLER: MenuType<AdvancedHandlerMenu>
        private set
    lateinit var TAG_EDITOR: MenuType<TagEditorMenu>
        private set

    internal fun register() {
        ADVANCED_MULTI_PROCESSING_HANDLER = Registry.register(
            BuiltInRegistries.MENU, id("advanced_multi_processing_handler"),
            IMenuTypeExtension.create { syncId, inv, buf ->
                AdvancedHandlerMenu.clientFactory(syncId, inv, AdvancedHandlerOpenData.STREAM_CODEC.decode(buf))
            },
        )
        TAG_EDITOR = Registry.register(
            BuiltInRegistries.MENU, id("recipe_tag"),
            IMenuTypeExtension.create { syncId, inv, buf ->
                TagEditorMenu.clientFactory(syncId, inv, TagEditorOpenData.STREAM_CODEC.decode(buf))
            },
        )
    }
}

object AnCreativeTab {
    internal fun register() {
        Registry.register(
            BuiltInRegistries.CREATIVE_MODE_TAB, id("advanced_nodes"),
            CreativeModeTab.builder(CreativeModeTab.Row.TOP, 0)
                .title(Component.translatable("itemGroup.advanced_nodes"))
                .icon { ItemStack(AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER.asItem()) }
                .displayItems { _, output ->
                    output.accept(AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER)
                    output.accept(AnBlocks.ADVANCED_PROCESSING_STORAGE)
                    output.accept(AnItems.ADVANCED_PROCESSING_SET)
                    output.accept(AnItems.ADVANCED_UPGRADE)
                }
                .build(),
        )
    }
}
