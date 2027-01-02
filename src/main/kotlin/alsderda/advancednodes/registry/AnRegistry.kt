// MC 26.1.2 marks CreativeModeTab.Output as `protected`, as Nodeworks notes in its own tab.
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")
package alsderda.advancednodes.registry

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.antenna.AdvancedAntennaMenu
import alsderda.advancednodes.card.AdvancedTransferCard
import alsderda.advancednodes.card.AdvancedTransferCardMenu
import alsderda.advancednodes.card.CraftingCard
import alsderda.advancednodes.card.CraftingCardMenu
import alsderda.advancednodes.card.CraftingCardOpenData
import alsderda.advancednodes.card.CraftingCardSettings
import alsderda.advancednodes.card.TransferCardOpenData
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.craft.BufferItem
import alsderda.advancednodes.craft.BufferTier
import alsderda.advancednodes.item.AdvancedUpgradeItem
import alsderda.advancednodes.manager.RecipeManagerBlock
import alsderda.advancednodes.manager.RecipeManagerBlockEntity
import alsderda.advancednodes.manager.RecipeManagerMenu
import alsderda.advancednodes.manager.RecipeManagerOpenData
import alsderda.advancednodes.meter.AdvancedMeterMenu
import alsderda.advancednodes.meter.MeterOpenData
import alsderda.advancednodes.node.AdvancedNodeBlock
import alsderda.advancednodes.node.AdvancedNodeBlockEntity
import alsderda.advancednodes.screen.AdvancedHandlerMenu
import alsderda.advancednodes.screen.AdvancedHandlerOpenData
import alsderda.advancednodes.star.MicroStarBlock
import alsderda.advancednodes.star.MicroStarBlockEntity
import alsderda.advancednodes.star.MicroStarItem
import alsderda.advancednodes.star.MicroStarMenu
import alsderda.advancednodes.star.StarOpenData
import alsderda.advancednodes.stock.StockManagerBlock
import alsderda.advancednodes.stock.StockManagerBlockEntity
import alsderda.advancednodes.terminal.FailedCraftReports
import alsderda.advancednodes.tool.FreeTool
import alsderda.advancednodes.tool.NetworkTool
import alsderda.advancednodes.tool.ToolMenu
import alsderda.advancednodes.tool.ToolOpenData
import alsderda.advancednodes.tool.ToolSettings
import damien.nodeworks.block.BroadcastAntennaBlock
import damien.nodeworks.block.CraftingStorageBlock
import damien.nodeworks.block.InstructionStorageBlock
import damien.nodeworks.block.InventoryTerminalBlock
import damien.nodeworks.block.MultiProcessingHandlerBlock
import damien.nodeworks.block.ProcessingStorageBlock
import damien.nodeworks.block.StorageMeterBlock
import damien.nodeworks.block.entity.BroadcastAntennaBlockEntity
import damien.nodeworks.block.entity.CraftingStorageBlockEntity
import damien.nodeworks.block.entity.InstructionStorageBlockEntity
import damien.nodeworks.block.entity.InventoryTerminalBlockEntity
import damien.nodeworks.block.entity.MultiProcessingHandlerBlockEntity
import damien.nodeworks.block.entity.ProcessingStorageBlockEntity
import damien.nodeworks.block.entity.StorageMeterBlockEntity
import damien.nodeworks.card.ProcessingSet
import damien.nodeworks.item.NodeBlockItem
import damien.nodeworks.item.PortableInventoryTerminalItem
import damien.nodeworks.screen.BroadcastAntennaOpenData
import net.minecraft.core.BlockPos
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.world.InteractionHand
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.CreativeModeTab
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Rarity
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.entity.BlockEntity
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
    lateinit var ADVANCED_INTERFACE_HANDLER: Block
        private set
    lateinit var ADVANCED_INSTRUCTION_STORAGE: Block
        private set
    lateinit var ADVANCED_TERMINAL: Block
        private set
    lateinit var ADVANCED_NODE: Block
        private set
    lateinit var STOCK_MANAGER: Block
        private set
    lateinit var RECIPE_MANAGER: Block
        private set
    lateinit var ADVANCED_BROADCAST_ANTENNA: Block
        private set
    lateinit var ADVANCED_STORAGE_METER: Block
        private set
    lateinit var MICRO_STAR_STORAGE: Block
        private set
    lateinit var CRAFTING_BUFFERS: Map<BufferTier, Block>
        private set

    fun isAdvancedStorage(block: Block): Boolean = ::ADVANCED_PROCESSING_STORAGE.isInitialized && block === ADVANCED_PROCESSING_STORAGE
    fun isAdvancedHandler(block: Block): Boolean = ::ADVANCED_MULTI_PROCESSING_HANDLER.isInitialized && block === ADVANCED_MULTI_PROCESSING_HANDLER
    fun isInterfaceHandler(block: Block): Boolean = ::ADVANCED_INTERFACE_HANDLER.isInitialized && block === ADVANCED_INTERFACE_HANDLER
    fun isAdvancedInstructionStorage(block: Block): Boolean = ::ADVANCED_INSTRUCTION_STORAGE.isInitialized && block === ADVANCED_INSTRUCTION_STORAGE
    fun isAdvancedTerminal(block: Block): Boolean = ::ADVANCED_TERMINAL.isInitialized && block === ADVANCED_TERMINAL
    fun isAdvancedAntenna(block: Block): Boolean = ::ADVANCED_BROADCAST_ANTENNA.isInitialized && block === ADVANCED_BROADCAST_ANTENNA
    fun isAdvancedMeter(block: Block): Boolean = ::ADVANCED_STORAGE_METER.isInitialized && block === ADVANCED_STORAGE_METER
    fun bufferTier(block: Block): BufferTier? = if (::CRAFTING_BUFFERS.isInitialized) CRAFTING_BUFFERS.entries.firstOrNull { it.value === block }?.key else null

    internal fun register() {
        ADVANCED_PROCESSING_STORAGE = block(
            "advanced_processing_storage", ::ProcessingStorageBlock,
            BlockBehaviour.Properties.of().strength(3.0f, 6.0f).requiresCorrectToolForDrops(),
        )
        ADVANCED_MULTI_PROCESSING_HANDLER = block(
            "advanced_multi_processing_handler", ::MultiProcessingHandlerBlock,
            BlockBehaviour.Properties.of().strength(3.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion(),
        )
        ADVANCED_INTERFACE_HANDLER = block(
            "advanced_interface_handler", ::MultiProcessingHandlerBlock,
            BlockBehaviour.Properties.of().strength(3.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion(),
        )
        ADVANCED_INSTRUCTION_STORAGE = block(
            "advanced_instruction_storage", ::InstructionStorageBlock,
            BlockBehaviour.Properties.of().strength(3.0f, 6.0f).requiresCorrectToolForDrops(),
        )
        ADVANCED_TERMINAL = block(
            "advanced_terminal", ::InventoryTerminalBlock,
            BlockBehaviour.Properties.of().strength(3.0f, 6.0f).requiresCorrectToolForDrops(),
        )
        ADVANCED_NODE = block(
            "advanced_node", ::AdvancedNodeBlock,
            BlockBehaviour.Properties.of().strength(2.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion(),
            ::NodeBlockItem,
        )
        STOCK_MANAGER = block(
            "stock_manager", ::StockManagerBlock,
            BlockBehaviour.Properties.of().strength(3.0f, 6.0f).requiresCorrectToolForDrops(),
        )
        RECIPE_MANAGER = block(
            "recipe_manager", ::RecipeManagerBlock,
            BlockBehaviour.Properties.of().strength(3.0f, 6.0f).requiresCorrectToolForDrops(),
        )
        ADVANCED_BROADCAST_ANTENNA = block(
            "advanced_broadcast_antenna", ::BroadcastAntennaBlock,
            BlockBehaviour.Properties.of().strength(3.0f, 6.0f).requiresCorrectToolForDrops().noOcclusion(),
        )
        ADVANCED_STORAGE_METER = block(
            "advanced_storage_meter", ::StorageMeterBlock,
            BlockBehaviour.Properties.of().strength(2.0f, 4.0f).requiresCorrectToolForDrops().noOcclusion(),
        )
        MICRO_STAR_STORAGE = block(
            "micro_star_storage", ::MicroStarBlock,
            BlockBehaviour.Properties.of().strength(3.0f, UNBREAKABLE).requiresCorrectToolForDrops().sound(SoundType.METAL).noOcclusion()
                .isValidSpawn { _, _, _, _ -> false }.isRedstoneConductor { _, _, _ -> false }
                .isSuffocating { _, _, _ -> false }.isViewBlocking { _, _, _ -> false },
            ::MicroStarItem,
        )
        CRAFTING_BUFFERS = BufferTier.entries.associateWith { tier ->
            block(tier.id, ::CraftingStorageBlock, BlockBehaviour.Properties.of().strength(3.0f, 6.0f).requiresCorrectToolForDrops(), ::BufferItem)
        }
    }

    /** As Bedrock, against explosions. */
    private const val UNBREAKABLE = 3_600_000.0f

    private fun block(
        path: String, factory: (BlockBehaviour.Properties) -> Block, properties: BlockBehaviour.Properties,
        itemFactory: (Block, Item.Properties) -> BlockItem = ::BlockItem,
    ): Block {
        val identifier = id(path)
        // 26.1: properties must know their id before the block is built.
        val block = factory(properties.setId(ResourceKey.create(Registries.BLOCK, identifier)))
        Registry.register(BuiltInRegistries.BLOCK, identifier, block)
        val item = itemFactory(block, Item.Properties().setId(ResourceKey.create(Registries.ITEM, identifier)).useBlockDescriptionPrefix())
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
    /** Nodeworks' Handheld Inventory Terminal under Advanced Nodes' id, see
     *  [alsderda.advancednodes.terminal.AdvancedTerminal]. */
    lateinit var ADVANCED_WIRELESS_TERMINAL: Item
        private set

    lateinit var ADVANCED_TRANSFER_CARD: Item
        private set
    lateinit var CRAFTING_CARD: Item
        private set
    lateinit var ADVANCED_CRAFTING_CARD: Item
        private set
    lateinit var ADVANCED_NETWORK_TOOL: Item
        private set
    lateinit var ADVANCED_BUILDING_TOOL: Item
        private set

    fun isAdvancedSet(item: Item): Boolean = ::ADVANCED_PROCESSING_SET.isInitialized && item === ADVANCED_PROCESSING_SET
    fun isAdvancedWirelessTerminal(item: Item): Boolean = ::ADVANCED_WIRELESS_TERMINAL.isInitialized && item === ADVANCED_WIRELESS_TERMINAL

    internal fun register() {
        TransferSettings.register()
        CraftingCardSettings.register()
        ToolSettings.register()
        FailedCraftReports.register()
        ADVANCED_PROCESSING_SET = item("advanced_processing_set", ::ProcessingSet, Item.Properties().stacksTo(64))
        ADVANCED_UPGRADE = item("advanced_upgrade", ::AdvancedUpgradeItem, Item.Properties().stacksTo(64))
        ADVANCED_WIRELESS_TERMINAL = item(
            "advanced_wireless_terminal", ::PortableInventoryTerminalItem,
            Item.Properties().stacksTo(1).rarity(Rarity.EPIC),
        )
        ADVANCED_TRANSFER_CARD = item("advanced_transfer_card", ::AdvancedTransferCard, Item.Properties().stacksTo(64))
        CRAFTING_CARD = item("crafting_card", { CraftingCard(it, advanced = false) }, Item.Properties().stacksTo(64))
        ADVANCED_CRAFTING_CARD = item("advanced_crafting_card", { CraftingCard(it, advanced = true) }, Item.Properties().stacksTo(64))
        ADVANCED_NETWORK_TOOL = item("advanced_network_tool", ::NetworkTool, Item.Properties().stacksTo(1).enchantable(TOOL_ENCHANTABILITY).rarity(Rarity.EPIC))
        ADVANCED_BUILDING_TOOL = item("advanced_building_tool", ::FreeTool, Item.Properties().stacksTo(1).enchantable(TOOL_ENCHANTABILITY).rarity(Rarity.EPIC))
    }

    /** As high as Netherite. */
    private const val TOOL_ENCHANTABILITY = 15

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
    lateinit var ADVANCED_INTERFACE_HANDLER: BlockEntityType<MultiProcessingHandlerBlockEntity>
        private set
    lateinit var ADVANCED_INSTRUCTION_STORAGE: BlockEntityType<InstructionStorageBlockEntity>
        private set
    lateinit var ADVANCED_TERMINAL: BlockEntityType<InventoryTerminalBlockEntity>
        private set
    lateinit var ADVANCED_NODE: BlockEntityType<AdvancedNodeBlockEntity>
        private set
    lateinit var STOCK_MANAGER: BlockEntityType<StockManagerBlockEntity>
        private set
    lateinit var RECIPE_MANAGER: BlockEntityType<RecipeManagerBlockEntity>
        private set
    lateinit var ADVANCED_BROADCAST_ANTENNA: BlockEntityType<BroadcastAntennaBlockEntity>
        private set
    lateinit var ADVANCED_STORAGE_METER: BlockEntityType<StorageMeterBlockEntity>
        private set
    lateinit var MICRO_STAR_STORAGE: BlockEntityType<MicroStarBlockEntity>
        private set
    /** Of every [BufferTier]. */
    lateinit var CRAFTING_BUFFER: BlockEntityType<CraftingStorageBlockEntity>
        private set

    fun isAdvancedStorage(type: BlockEntityType<*>): Boolean = ::ADVANCED_PROCESSING_STORAGE.isInitialized && type === ADVANCED_PROCESSING_STORAGE
    /** Also an Interface Handler, which is an Advanced Handler with more to it. */
    fun isAdvancedHandler(type: BlockEntityType<*>): Boolean =
        ::ADVANCED_MULTI_PROCESSING_HANDLER.isInitialized && type === ADVANCED_MULTI_PROCESSING_HANDLER || isInterfaceHandler(type)
    fun isInterfaceHandler(type: BlockEntityType<*>): Boolean = ::ADVANCED_INTERFACE_HANDLER.isInitialized && type === ADVANCED_INTERFACE_HANDLER
    fun isAdvancedInstructionStorage(type: BlockEntityType<*>): Boolean = ::ADVANCED_INSTRUCTION_STORAGE.isInitialized && type === ADVANCED_INSTRUCTION_STORAGE
    fun isAdvancedMeter(type: BlockEntityType<*>): Boolean = ::ADVANCED_STORAGE_METER.isInitialized && type === ADVANCED_STORAGE_METER

    internal fun register() {
        ADVANCED_PROCESSING_STORAGE = type("advanced_processing_storage", ::ProcessingStorageBlockEntity, AnBlocks.ADVANCED_PROCESSING_STORAGE)
        ADVANCED_MULTI_PROCESSING_HANDLER = type("advanced_multi_processing_handler", ::MultiProcessingHandlerBlockEntity, AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER)
        ADVANCED_INTERFACE_HANDLER = type("advanced_interface_handler", ::MultiProcessingHandlerBlockEntity, AnBlocks.ADVANCED_INTERFACE_HANDLER)
        ADVANCED_INSTRUCTION_STORAGE = type("advanced_instruction_storage", ::InstructionStorageBlockEntity, AnBlocks.ADVANCED_INSTRUCTION_STORAGE)
        ADVANCED_TERMINAL = type("advanced_terminal", ::InventoryTerminalBlockEntity, AnBlocks.ADVANCED_TERMINAL)
        ADVANCED_NODE = type("advanced_node", ::AdvancedNodeBlockEntity, AnBlocks.ADVANCED_NODE)
        STOCK_MANAGER = type("stock_manager", ::StockManagerBlockEntity, AnBlocks.STOCK_MANAGER)
        RECIPE_MANAGER = type("recipe_manager", ::RecipeManagerBlockEntity, AnBlocks.RECIPE_MANAGER)
        ADVANCED_BROADCAST_ANTENNA = type("advanced_broadcast_antenna", ::BroadcastAntennaBlockEntity, AnBlocks.ADVANCED_BROADCAST_ANTENNA)
        ADVANCED_STORAGE_METER = type("advanced_storage_meter", ::StorageMeterBlockEntity, AnBlocks.ADVANCED_STORAGE_METER)
        MICRO_STAR_STORAGE = type("micro_star_storage", ::MicroStarBlockEntity, AnBlocks.MICRO_STAR_STORAGE)
        CRAFTING_BUFFER = type("crafting_buffer", ::CraftingStorageBlockEntity, *AnBlocks.CRAFTING_BUFFERS.values.toTypedArray())
    }

    private fun <T : BlockEntity> type(
        path: String, factory: (BlockPos, BlockState) -> T, vararg blocks: Block,
    ): BlockEntityType<T> {
        val supplier = BlockEntityType.BlockEntitySupplier<T> { pos, state -> factory(pos, state) }
        return Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id(path), BlockEntityType(supplier, *blocks))
    }
}

object AnMenus {
    lateinit var ADVANCED_MULTI_PROCESSING_HANDLER: MenuType<AdvancedHandlerMenu>
        private set
    lateinit var ADVANCED_TRANSFER_CARD: MenuType<AdvancedTransferCardMenu>
        private set
    lateinit var CRAFTING_CARD: MenuType<CraftingCardMenu>
        private set
    lateinit var ADVANCED_BROADCAST_ANTENNA: MenuType<AdvancedAntennaMenu>
        private set
    lateinit var ADVANCED_STORAGE_METER: MenuType<AdvancedMeterMenu>
        private set
    lateinit var TOOL: MenuType<ToolMenu>
        private set
    lateinit var MICRO_STAR_STORAGE: MenuType<MicroStarMenu>
        private set
    lateinit var RECIPE_MANAGER: MenuType<RecipeManagerMenu>
        private set

    internal fun register() {
        ADVANCED_MULTI_PROCESSING_HANDLER = Registry.register(
            BuiltInRegistries.MENU, id("advanced_multi_processing_handler"),
            IMenuTypeExtension.create { syncId, inv, buf ->
                AdvancedHandlerMenu.clientFactory(syncId, inv, AdvancedHandlerOpenData.STREAM_CODEC.decode(buf))
            },
        )
        CRAFTING_CARD = Registry.register(
            BuiltInRegistries.MENU, id("crafting_card"),
            IMenuTypeExtension.create { syncId, inv, buf ->
                CraftingCardMenu(CRAFTING_CARD, syncId, inv, InteractionHand.MAIN_HAND, CraftingCardOpenData.STREAM_CODEC.decode(buf))
            },
        )
        ADVANCED_BROADCAST_ANTENNA = Registry.register(
            BuiltInRegistries.MENU, id("advanced_broadcast_antenna"),
            IMenuTypeExtension.create { syncId, inv, buf -> AdvancedAntennaMenu.clientFactory(syncId, inv, BroadcastAntennaOpenData.STREAM_CODEC.decode(buf)) },
        )
        ADVANCED_STORAGE_METER = Registry.register(
            BuiltInRegistries.MENU, id("advanced_storage_meter"),
            IMenuTypeExtension.create { syncId, inv, buf -> AdvancedMeterMenu(syncId, inv, MeterOpenData.STREAM_CODEC.decode(buf)) },
        )
        TOOL = Registry.register(
            BuiltInRegistries.MENU, id("tool"),
            IMenuTypeExtension.create { syncId, inv, buf -> ToolMenu(syncId, inv, ToolOpenData.STREAM_CODEC.decode(buf)) },
        )
        MICRO_STAR_STORAGE = Registry.register(
            BuiltInRegistries.MENU, id("micro_star_storage"),
            IMenuTypeExtension.create { syncId, inv, buf -> MicroStarMenu(syncId, inv, StarOpenData.STREAM_CODEC.decode(buf)) },
        )
        RECIPE_MANAGER = Registry.register(
            BuiltInRegistries.MENU, id("recipe_manager"),
            IMenuTypeExtension.create { syncId, _, buf -> RecipeManagerMenu(syncId, RecipeManagerOpenData.STREAM_CODEC.decode(buf).pos) },
        )
        ADVANCED_TRANSFER_CARD = Registry.register(
            BuiltInRegistries.MENU, id("advanced_transfer_card"),
            IMenuTypeExtension.create { syncId, inv, buf ->
                AdvancedTransferCardMenu(ADVANCED_TRANSFER_CARD, syncId, inv, InteractionHand.MAIN_HAND, TransferCardOpenData.STREAM_CODEC.decode(buf))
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
                    output.accept(AnBlocks.ADVANCED_INTERFACE_HANDLER)
                    output.accept(AnBlocks.ADVANCED_PROCESSING_STORAGE)
                    output.accept(AnItems.ADVANCED_PROCESSING_SET)
                    output.accept(AnItems.ADVANCED_UPGRADE)
                    output.accept(AnBlocks.ADVANCED_INSTRUCTION_STORAGE)
                    AnBlocks.CRAFTING_BUFFERS.forEach { (tier, block) -> if (tier.enabled) output.accept(block) }
                    output.accept(AnBlocks.ADVANCED_TERMINAL)
                    output.accept(AnItems.ADVANCED_WIRELESS_TERMINAL)
                    output.accept(AnBlocks.ADVANCED_NODE)
                    output.accept(AnBlocks.STOCK_MANAGER)
                    output.accept(AnBlocks.RECIPE_MANAGER)
                    output.accept(AnBlocks.ADVANCED_BROADCAST_ANTENNA)
                    output.accept(AnBlocks.ADVANCED_STORAGE_METER)
                    output.accept(AnBlocks.MICRO_STAR_STORAGE)
                    output.accept(AnItems.ADVANCED_NETWORK_TOOL)
                    output.accept(AnItems.ADVANCED_BUILDING_TOOL)
                    output.accept(AnItems.CRAFTING_CARD)
                    output.accept(AnItems.ADVANCED_CRAFTING_CARD)
                    output.accept(AnItems.ADVANCED_TRANSFER_CARD)
                }
                .build(),
        )
    }
}
