// MC 26.1.2 marks CreativeModeTab.Output as `protected`, as Nodeworks notes in its own tab.
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
package alsderda.advancednodes.registry

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.block.AdvancedMultiProcessingHandlerBlock
import alsderda.advancednodes.block.AdvancedMultiProcessingHandlerBlockEntity
import alsderda.advancednodes.block.AdvancedProcessingStorageBlock
import alsderda.advancednodes.block.AdvancedProcessingStorageBlockEntity
import alsderda.advancednodes.item.AdvancedProcessingSet
import alsderda.advancednodes.item.AdvancedUpgradeItem
import alsderda.advancednodes.screen.AdvancedHandlerMenu
import alsderda.advancednodes.screen.AdvancedHandlerOpenData
import alsderda.advancednodes.screen.TagEditorMenu
import alsderda.advancednodes.screen.TagEditorOpenData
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

object AnBlocks {
    lateinit var ADVANCED_PROCESSING_STORAGE: Block
        private set
    lateinit var ADVANCED_MULTI_PROCESSING_HANDLER: Block
        private set

    internal fun register() {
        ADVANCED_PROCESSING_STORAGE = block(
            "advanced_processing_storage", ::AdvancedProcessingStorageBlock,
            BlockBehaviour.Properties.of().strength(3.0f, 6.0f).requiresCorrectToolForDrops(),
        )
        ADVANCED_MULTI_PROCESSING_HANDLER = block(
            "advanced_multi_processing_handler", ::AdvancedMultiProcessingHandlerBlock,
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
    lateinit var ADVANCED_PROCESSING_SET: Item
        private set
    lateinit var ADVANCED_UPGRADE: Item
        private set

    internal fun register() {
        ADVANCED_PROCESSING_SET = item("advanced_processing_set", ::AdvancedProcessingSet, Item.Properties().stacksTo(64))
        ADVANCED_UPGRADE = item("advanced_upgrade", ::AdvancedUpgradeItem, Item.Properties().stacksTo(64))
    }

    private fun item(path: String, factory: (Item.Properties) -> Item, properties: Item.Properties): Item {
        val identifier = id(path)
        val item = factory(properties.setId(ResourceKey.create(Registries.ITEM, identifier)))
        return Registry.register(BuiltInRegistries.ITEM, identifier, item)
    }
}

object AnBlockEntities {
    lateinit var ADVANCED_PROCESSING_STORAGE: BlockEntityType<AdvancedProcessingStorageBlockEntity>
        private set
    lateinit var ADVANCED_MULTI_PROCESSING_HANDLER: BlockEntityType<AdvancedMultiProcessingHandlerBlockEntity>
        private set

    internal fun register() {
        ADVANCED_PROCESSING_STORAGE = type("advanced_processing_storage", ::AdvancedProcessingStorageBlockEntity, AnBlocks.ADVANCED_PROCESSING_STORAGE)
        ADVANCED_MULTI_PROCESSING_HANDLER = type("advanced_multi_processing_handler", ::AdvancedMultiProcessingHandlerBlockEntity, AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER)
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
