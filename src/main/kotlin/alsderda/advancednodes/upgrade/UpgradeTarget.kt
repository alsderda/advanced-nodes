package alsderda.advancednodes.upgrade

import alsderda.advancednodes.registry.AnBlocks
import damien.nodeworks.registry.ModBlocks
import net.minecraft.world.level.block.Block

/** The Nodeworks blocks an Advanced Upgrade Kit works on, what each becomes and the message for it. */
enum class UpgradeTarget(val from: Block, val to: Block, val message: String) {
    MULTI_PROCESSING_HANDLER(ModBlocks.MULTI_PROCESSING_HANDLER, AnBlocks.ADVANCED_MULTI_PROCESSING_HANDLER, "message.advanced_nodes.upgraded_handler"),
    PROCESSING_STORAGE(ModBlocks.PROCESSING_STORAGE, AnBlocks.ADVANCED_PROCESSING_STORAGE, "message.advanced_nodes.upgraded_storage"),
    INSTRUCTION_STORAGE(ModBlocks.INSTRUCTION_STORAGE, AnBlocks.ADVANCED_INSTRUCTION_STORAGE, "message.advanced_nodes.upgraded_instruction_storage"),
    INVENTORY_TERMINAL(ModBlocks.INVENTORY_TERMINAL, AnBlocks.ADVANCED_TERMINAL, "message.advanced_nodes.upgraded_terminal"),
    NODE(ModBlocks.NODE, AnBlocks.ADVANCED_NODE, "message.advanced_nodes.upgraded_node"),
    BROADCAST_ANTENNA(ModBlocks.BROADCAST_ANTENNA, AnBlocks.ADVANCED_BROADCAST_ANTENNA, "message.advanced_nodes.upgraded_antenna"),
    STORAGE_METER(ModBlocks.STORAGE_METER, AnBlocks.ADVANCED_STORAGE_METER, "message.advanced_nodes.upgraded_storage_meter");

    companion object {
        /** Null for a block with no Advanced version, and for one that is Advanced already. */
        fun of(block: Block): UpgradeTarget? = entries.firstOrNull { it.from === block }
    }
}
