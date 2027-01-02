package alsderda.advancednodes.network

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.card.CraftingCardSettings
import alsderda.advancednodes.card.TransferSettings
import alsderda.advancednodes.craft.CraftTarget
import alsderda.advancednodes.craft.Problem
import alsderda.advancednodes.handler.ParallelMode
import alsderda.advancednodes.handler.RefillMode
import alsderda.advancednodes.manager.SetPlace
import alsderda.advancednodes.meter.MeterSettings
import alsderda.advancednodes.screen.RecipeTagSuggestions
import alsderda.advancednodes.screen.AdvancedHandlerOpenData
import alsderda.advancednodes.star.StarEntry
import alsderda.advancednodes.star.StarSettings
import alsderda.advancednodes.star.StarSuggestion
import alsderda.advancednodes.star.StarView
import alsderda.advancednodes.stock.StockAction
import alsderda.advancednodes.stock.StockRules
import alsderda.advancednodes.stock.StockView
import alsderda.advancednodes.tag.RecipeTags
import alsderda.advancednodes.terminal.EncodeRules
import alsderda.advancednodes.terminal.RecipeSettings
import damien.nodeworks.network.SetCardNamePayload
import damien.nodeworks.script.RecipeIngredient
import net.minecraft.core.BlockPos
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.ComponentSerialization
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack

private fun <T : CustomPacketPayload> type(path: String): CustomPacketPayload.Type<T> =
    CustomPacketPayload.Type(Identifier.fromNamespaceAndPath(AdvancedNodes.MOD_ID, path))

/** Room for untrimmed typing, the server normalizes to [RecipeTags.MAX_LENGTH]. */
private const val MAX_TAG_WIRE = 64

/** C2S: bind or unbind one recipe tag on an Advanced Multi-Processing Handler in Tags mode. */
data class ToggleTagPayload(val pos: BlockPos, val recipeTag: String, val selected: Boolean) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<ToggleTagPayload> = type("handler_toggle_tag")
        val CODEC: StreamCodec<FriendlyByteBuf, ToggleTagPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeBlockPos(p.pos); buf.writeUtf(p.recipeTag.take(MAX_TAG_WIRE), MAX_TAG_WIRE); buf.writeBoolean(p.selected) },
            { buf -> ToggleTagPayload(buf.readBlockPos(), buf.readUtf(MAX_TAG_WIRE), buf.readBoolean()) },
        )
    }
    override fun type() = TYPE
}

/** C2S: switch an Advanced Multi-Processing Handler between Recipes and Tags mode. */
data class SetTagModePayload(val pos: BlockPos, val tagMode: Boolean) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<SetTagModePayload> = type("handler_set_mode")
        val CODEC: StreamCodec<FriendlyByteBuf, SetTagModePayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeBlockPos(p.pos); buf.writeBoolean(p.tagMode) },
            { buf -> SetTagModePayload(buf.readBlockPos(), buf.readBoolean()) },
        )
    }
    override fun type() = TYPE
}

/** C2S: share an Advanced Multi-Processing Handler's batches over its machines, or fill one at a time. */
data class SetDistributedPayload(val pos: BlockPos, val enabled: Boolean) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<SetDistributedPayload> = type("handler_set_distributed")
        val CODEC: StreamCodec<FriendlyByteBuf, SetDistributedPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeBlockPos(p.pos); buf.writeBoolean(p.enabled) },
            { buf -> SetDistributedPayload(buf.readBlockPos(), buf.readBoolean()) },
        )
    }
    override fun type() = TYPE
}

/** C2S: switch the Shared Timeout of an Advanced Multi-Processing Handler. */
data class SetSharedTimeoutPayload(val pos: BlockPos, val enabled: Boolean) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<SetSharedTimeoutPayload> = type("handler_set_shared_timeout")
        val CODEC: StreamCodec<FriendlyByteBuf, SetSharedTimeoutPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeBlockPos(p.pos); buf.writeBoolean(p.enabled) },
            { buf -> SetSharedTimeoutPayload(buf.readBlockPos(), buf.readBoolean()) },
        )
    }
    override fun type() = TYPE
}

/** C2S: set how many recipes an Advanced Multi-Processing Handler runs at once, by [ParallelMode.id]. */
data class SetParallelModePayload(val pos: BlockPos, val modeId: Int) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<SetParallelModePayload> = type("handler_set_parallel_mode")
        val CODEC: StreamCodec<FriendlyByteBuf, SetParallelModePayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeBlockPos(p.pos); buf.writeVarInt(p.modeId) },
            { buf -> SetParallelModePayload(buf.readBlockPos(), buf.readVarInt()) },
        )
    }
    override fun type() = TYPE
}

/** C2S: set when an Advanced Multi-Processing Handler refills its machines, by [RefillMode.id]. */
data class SetRefillModePayload(val pos: BlockPos, val modeId: Int) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<SetRefillModePayload> = type("handler_set_refill")
        val CODEC: StreamCodec<FriendlyByteBuf, SetRefillModePayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeBlockPos(p.pos); buf.writeVarInt(p.modeId) },
            { buf -> SetRefillModePayload(buf.readBlockPos(), buf.readVarInt()) },
        )
    }
    override fun type() = TYPE
}

/** S2C: refresh the open Advanced Multi-Processing Handler menu after a change. */
data class AdvancedHandlerStateSyncPayload(val data: AdvancedHandlerOpenData) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<AdvancedHandlerStateSyncPayload> = type("handler_state_sync")
        val CODEC: StreamCodec<FriendlyByteBuf, AdvancedHandlerStateSyncPayload> = CustomPacketPayload.codec(
            { p, buf -> AdvancedHandlerOpenData.STREAM_CODEC.encode(buf, p.data) },
            { buf -> AdvancedHandlerStateSyncPayload(AdvancedHandlerOpenData.STREAM_CODEC.decode(buf)) },
        )
    }
    override fun type() = TYPE
}

/** C2S: set the tag of the Advanced Processing Set the open tag editor belongs to. */
data class SetRecipeTagPayload(val containerId: Int, val recipeTag: String) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<SetRecipeTagPayload> = type("set_recipe_tag")
        val CODEC: StreamCodec<FriendlyByteBuf, SetRecipeTagPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); buf.writeUtf(p.recipeTag.take(MAX_TAG_WIRE), MAX_TAG_WIRE) },
            { buf -> SetRecipeTagPayload(buf.readVarInt(), buf.readUtf(MAX_TAG_WIRE)) },
        )
    }
    override fun type() = TYPE
}

/** Sent after the normal recipe menu opens. Only advanced sets get the extra row. */
data class RecipeTagsPayload(val containerId: Int, val recipeTag: String, val suggestions: RecipeTagSuggestions) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<RecipeTagsPayload> = type("recipe_tags")
        val CODEC: StreamCodec<FriendlyByteBuf, RecipeTagsPayload> = CustomPacketPayload.codec(
            { p, buf ->
                buf.writeVarInt(p.containerId)
                buf.writeUtf(p.recipeTag, RecipeTags.MAX_LENGTH)
                RecipeTagSuggestions.encode(buf, p.suggestions)
            },
            { buf -> RecipeTagsPayload(buf.readVarInt(), buf.readUtf(RecipeTags.MAX_LENGTH), RecipeTagSuggestions.decode(buf)) },
        )
    }
    override fun type() = TYPE
}

/** S2C on login: what the world's undecided Processing Sets are, for their tooltips. See [alsderda.advancednodes.item.OldSets]. */
data class OldSetsPayload(val older: Boolean) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<OldSetsPayload> = type("old_sets")
        val CODEC: StreamCodec<FriendlyByteBuf, OldSetsPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeBoolean(p.older) },
            { buf -> OldSetsPayload(buf.readBoolean()) },
        )
    }
    override fun type() = TYPE
}

// ---- Advanced Terminal -------------------------------------------------------

/** S2C: the Inventory Terminal menu [containerId] belongs to an Advanced Terminal (or not). */
data class AdvancedTerminalStatePayload(val containerId: Int, val advanced: Boolean, val reportsFailedCrafts: Boolean) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<AdvancedTerminalStatePayload> = type("terminal_state")
        val CODEC: StreamCodec<FriendlyByteBuf, AdvancedTerminalStatePayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); buf.writeBoolean(p.advanced); buf.writeBoolean(p.reportsFailedCrafts) },
            { buf -> AdvancedTerminalStatePayload(buf.readVarInt(), buf.readBoolean(), buf.readBoolean()) },
        )
    }
    override fun type() = TYPE
}

/** C2S: whether the open Advanced Wireless Terminal reports failed crafts in the chat. */
data class SetFailedCraftReportsPayload(val containerId: Int, val on: Boolean) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<SetFailedCraftReportsPayload> = type("terminal_report_failed_crafts")
        val CODEC: StreamCodec<FriendlyByteBuf, SetFailedCraftReportsPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); buf.writeBoolean(p.on) },
            { buf -> SetFailedCraftReportsPayload(buf.readVarInt(), buf.readBoolean()) },
        )
    }
    override fun type() = TYPE
}

/** C2S: the tag field of the open Advanced Terminal was opened, it wants the tags in use. */
data class RequestTerminalTagsPayload(val containerId: Int) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<RequestTerminalTagsPayload> = type("terminal_request_tags")
        val CODEC: StreamCodec<FriendlyByteBuf, RequestTerminalTagsPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId) },
            { buf -> RequestTerminalTagsPayload(buf.readVarInt()) },
        )
    }
    override fun type() = TYPE
}

/** S2C: the recipe tags in use, for the tag field of the Advanced Terminal menu [containerId]. */
data class TerminalTagsPayload(val containerId: Int, val tags: List<String>) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<TerminalTagsPayload> = type("terminal_tags")
        private val TAGS = ByteBufCodecs.stringUtf8(RecipeTags.MAX_LENGTH)
            .apply(ByteBufCodecs.list(RecipeTags.MAX_SUGGESTIONS))
        val CODEC: StreamCodec<FriendlyByteBuf, TerminalTagsPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); TAGS.encode(buf, p.tags) },
            { buf -> TerminalTagsPayload(buf.readVarInt(), TAGS.decode(buf)) },
        )
    }
    override fun type() = TYPE
}

/** C2S: the [recipe] JEI is about to fill the crafting grid of the open Advanced Terminal with, and the nine [stacks] it shows. */
data class AnnounceRecipePayload(val containerId: Int, val recipe: Identifier, val stacks: List<ItemStack>, val preferred: Int) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<AnnounceRecipePayload> = type("terminal_announce_recipe")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, AnnounceRecipePayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); buf.writeIdentifier(p.recipe); GRID.encode(buf, p.stacks); buf.writeVarInt(p.preferred) },
            { buf -> AnnounceRecipePayload(buf.readVarInt(), buf.readIdentifier(), GRID.decode(buf), buf.readVarInt()) },
        )
    }
    override fun type() = TYPE
}

/** S2C: the ghosts in the crafting grid of the Advanced Terminal menu [containerId], by slot, and what the grid makes with them.
 *  [missing] has a bit for each slot whose item the network doesn't have either. */
data class GridGhostsPayload(val containerId: Int, val ghosts: List<ItemStack>, val missing: Int, val result: ItemStack) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<GridGhostsPayload> = type("terminal_grid_ghosts")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, GridGhostsPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); GRID.encode(buf, p.ghosts); buf.writeVarInt(p.missing); ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, p.result) },
            { buf -> GridGhostsPayload(buf.readVarInt(), GRID.decode(buf), buf.readVarInt(), ItemStack.OPTIONAL_STREAM_CODEC.decode(buf)) },
        )
    }
    override fun type() = TYPE
}

/** The stacks of a crafting grid, at most nine. */
private val GRID: StreamCodec<RegistryFriendlyByteBuf, List<ItemStack>> = ItemStack.OPTIONAL_STREAM_CODEC.apply(ByteBufCodecs.list(9))

private fun writeSettings(buf: FriendlyByteBuf, settings: RecipeSettings) {
    buf.writeBoolean(settings.substitutions)
    buf.writeBoolean(settings.metadataAny)
}

private fun readSettings(buf: FriendlyByteBuf) = RecipeSettings(buf.readBoolean(), buf.readBoolean())

/** C2S: save the crafting grid of the open Advanced Terminal as an Instruction Set. */
data class EncodeCraftingPayload(val containerId: Int, val settings: RecipeSettings) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<EncodeCraftingPayload> = type("terminal_encode_crafting")
        val CODEC: StreamCodec<FriendlyByteBuf, EncodeCraftingPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); writeSettings(buf, p.settings) },
            { buf -> EncodeCraftingPayload(buf.readVarInt(), readSettings(buf)) },
        )
    }
    override fun type() = TYPE
}

/** C2S: save the Processing tab's recipe as an Advanced Processing Set. Each stack's count
 *  is the recipe's count for that slot, sent apart since it may exceed a stack. */
data class EncodeProcessingPayload(
    val containerId: Int,
    val inputs: List<RecipeIngredient>,
    val outputs: List<RecipeIngredient>,
    /** Which outputs the machine only sometimes makes, by slot. */
    val optional: BooleanArray,
    val recipeTag: String,
    val settings: RecipeSettings,
) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<EncodeProcessingPayload> = type("terminal_encode_processing")

        private fun writeSlots(buf: RegistryFriendlyByteBuf, slots: List<RecipeIngredient>) {
            buf.writeVarInt(slots.size)
            for (slot in slots) {
                RecipeIngredient.writeKind(buf, slot)
                buf.writeVarInt(if (slot.isEmpty) 0 else slot.count)
                buf.writeNullable(slot.tag, FriendlyByteBuf::writeUtf)
            }
        }

        private fun readSlots(buf: RegistryFriendlyByteBuf, max: Int): List<RecipeIngredient> {
            val n = buf.readVarInt()
            if (n < 0 || n > max) throw IllegalArgumentException("too many slots: $n")
            return List(n) {
                val slot = RecipeIngredient.readKind(buf).copy(count = buf.readVarInt(), tag = buf.readNullable(FriendlyByteBuf::readUtf))
                if (slot.count > 0) slot else RecipeIngredient(ItemStack.EMPTY, 0)
            }
        }

        val CODEC: StreamCodec<RegistryFriendlyByteBuf, EncodeProcessingPayload> = CustomPacketPayload.codec(
            { p, buf ->
                buf.writeVarInt(p.containerId)
                writeSlots(buf, p.inputs)
                writeSlots(buf, p.outputs)
                var mask = 0
                p.optional.forEachIndexed { i, on -> if (on) mask = mask or (1 shl i) }
                buf.writeVarInt(mask)
                buf.writeUtf(p.recipeTag.take(MAX_TAG_WIRE), MAX_TAG_WIRE)
                writeSettings(buf, p.settings)
            },
            { buf ->
                EncodeProcessingPayload(
                    buf.readVarInt(),
                    readSlots(buf, EncodeRules.INPUTS),
                    readSlots(buf, EncodeRules.OUTPUTS),
                    buf.readVarInt().let { mask -> BooleanArray(EncodeRules.OUTPUTS) { mask and (1 shl it) != 0 } },
                    buf.readUtf(MAX_TAG_WIRE),
                    readSettings(buf),
                )
            },
        )
    }
    override fun type() = TYPE
}

// ---- Advanced Node -----------------------------------------------------------

/** C2S: open the settings of the card in [slot] of the Advanced Node screen [containerId]. */
data class OpenNodeCardPayload(val containerId: Int, val slot: Int) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<OpenNodeCardPayload> = type("node_open_card")
        val CODEC: StreamCodec<FriendlyByteBuf, OpenNodeCardPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); buf.writeVarInt(p.slot) },
            { buf -> OpenNodeCardPayload(buf.readVarInt(), buf.readVarInt()) },
        )
    }
    override fun type() = TYPE
}

/** C2S: all settings of the Crafting Card whose screen [containerId] is open. */
data class SetCraftingCardPayload(val containerId: Int, val settings: CraftingCardSettings) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<SetCraftingCardPayload> = type("crafting_card_settings")
        val CODEC: StreamCodec<FriendlyByteBuf, SetCraftingCardPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); CraftingCardSettings.STREAM_CODEC.encode(buf, p.settings) },
            { buf -> SetCraftingCardPayload(buf.readVarInt(), CraftingCardSettings.STREAM_CODEC.decode(buf)) },
        )
    }
    override fun type() = TYPE
}

/** Name the add-on card whose screen [containerId] is open. Nodeworks' own payload only takes its own cards. */
data class NameCardPayload(val containerId: Int, val name: String) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<NameCardPayload> = type("name_card")
        val CODEC: StreamCodec<FriendlyByteBuf, NameCardPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); buf.writeUtf(p.name, SetCardNamePayload.MAX_NAME_LENGTH) },
            { buf -> NameCardPayload(buf.readVarInt(), buf.readUtf(SetCardNamePayload.MAX_NAME_LENGTH)) },
        )
    }
    override fun type() = TYPE
}

/** C2S: all settings of the Advanced Transfer Card whose screen [containerId] is open. */
data class SetTransferCardPayload(val containerId: Int, val settings: TransferSettings, val channel: Int) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<SetTransferCardPayload> = type("transfer_card_settings")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, SetTransferCardPayload> = CustomPacketPayload.codec(
            { p, buf ->
                buf.writeVarInt(p.containerId)
                TransferSettings.STREAM_CODEC.encode(buf, p.settings)
                buf.writeVarInt(p.channel + 1)
            },
            { buf -> SetTransferCardPayload(buf.readVarInt(), TransferSettings.STREAM_CODEC.decode(buf), buf.readVarInt() - 1) },
        )
    }
    override fun type() = TYPE
}

/** C2S: the Auto-detect button of the Advanced Transfer Card's screen [containerId] was pressed. */
data class DetectRulesPayload(val containerId: Int) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<DetectRulesPayload> = type("transfer_card_detect")
        val CODEC: StreamCodec<FriendlyByteBuf, DetectRulesPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId) },
            { buf -> DetectRulesPayload(buf.readVarInt()) },
        )
    }
    override fun type() = TYPE
}

/** S2C: the answer, the [rules] the server added, for that screen to add too. Null if it didn't look. */
data class DetectedRulesPayload(val containerId: Int, val rules: List<TransferSettings.Entry>?) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<DetectedRulesPayload> = type("transfer_card_detected")
        private val RULES = TransferSettings.Entry.STREAM_CODEC.apply(ByteBufCodecs.list(TransferSettings.MAX_RULES))
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, DetectedRulesPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); buf.writeBoolean(p.rules != null); p.rules?.let { RULES.encode(buf, it) } },
            { buf -> DetectedRulesPayload(buf.readVarInt(), if (buf.readBoolean()) RULES.decode(buf) else null) },
        )
    }
    override fun type() = TYPE
}

// ---- Advanced Storage Meter ---------------------------------------------------

/** C2S: the settings of the Advanced Storage Meter whose screen is [containerId]. */
data class SetStorageMeterPayload(val containerId: Int, val settings: MeterSettings) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<SetStorageMeterPayload> = type("storage_meter_settings")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, SetStorageMeterPayload> = CustomPacketPayload.codec(
            { p, buf ->
                buf.writeVarInt(p.containerId)
                MeterSettings.STREAM_CODEC.encode(buf, p.settings)
            },
            { buf -> SetStorageMeterPayload(buf.readVarInt(), MeterSettings.STREAM_CODEC.decode(buf)) },
        )
    }
    override fun type() = TYPE
}

// ---- Advanced Node -----------------------------------------------------------

/** S2C: the cards in the open Advanced Node menu [containerId] that don't work, by slot. */
data class NodeWarningsPayload(val containerId: Int, val problems: Map<Int, Problem>) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<NodeWarningsPayload> = type("node_warnings")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, NodeWarningsPayload> = CustomPacketPayload.codec(
            { p, buf ->
                buf.writeVarInt(p.containerId)
                buf.writeVarInt(p.problems.size)
                for ((slot, problem) in p.problems) {
                    buf.writeVarInt(slot)
                    Problem.STREAM_CODEC.encode(buf, problem)
                }
            },
            { buf ->
                val id = buf.readVarInt()
                NodeWarningsPayload(id, buildMap { repeat(buf.readVarInt()) { put(buf.readVarInt(), Problem.STREAM_CODEC.decode(buf)) } })
            },
        )
    }
    override fun type() = TYPE
}

// ---- Stock Manager -----------------------------------------------------------

/** S2C: the groups of the Stock Manager screen [containerId], when they or their stock changed. */
data class StockViewPayload(val containerId: Int, val view: StockView) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<StockViewPayload> = type("stock_view")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, StockViewPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); StockView.STREAM_CODEC.encode(buf, p.view) },
            { buf -> StockViewPayload(buf.readVarInt(), StockView.STREAM_CODEC.decode(buf)) },
        )
    }
    override fun type() = TYPE
}

/** C2S: a change made in the Stock Manager screen [containerId], see [StockAction].
 *  [number] is the stock amount, the batch size, the number of CPUs, or the channel. */
data class StockActionPayload(
    val containerId: Int,
    val action: StockAction,
    val group: Int = 0,
    val name: String = "",
    val number: Int = 0,
    val items: List<CraftTarget> = emptyList(),
) : CustomPacketPayload {
    companion object {
        private const val MAX_NAME = 64
        private val ITEMS = CraftTarget.STREAM_CODEC.apply(
            ByteBufCodecs.list(StockRules.MAX_ITEMS),
        )
        val TYPE: CustomPacketPayload.Type<StockActionPayload> = type("stock_action")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, StockActionPayload> = CustomPacketPayload.codec(
            { p, buf ->
                buf.writeVarInt(p.containerId)
                buf.writeEnum(p.action)
                buf.writeVarInt(p.group)
                buf.writeUtf(p.name.take(MAX_NAME), MAX_NAME)
                buf.writeVarInt(p.number)
                ITEMS.encode(buf, p.items)
            },
            { buf ->
                StockActionPayload(
                    buf.readVarInt(), buf.readEnum(StockAction::class.java), buf.readVarInt(), buf.readUtf(MAX_NAME),
                    buf.readVarInt(), ITEMS.decode(buf),
                )
            },
        )
    }
    override fun type() = TYPE
}

// ---- Nodeworks' own Handlers --------------------------------------------------

/** C2S: whether the Handler whose screen [containerId] is open works in batches. */
data class SetWorkInBatchesPayload(val containerId: Int, val on: Boolean) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<SetWorkInBatchesPayload> = type("handler_work_in_batches")
        val CODEC: StreamCodec<FriendlyByteBuf, SetWorkInBatchesPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); buf.writeBoolean(p.on) },
            { buf -> SetWorkInBatchesPayload(buf.readVarInt(), buf.readBoolean()) },
        )
    }
    override fun type() = TYPE
}

// ---- Network Controller -------------------------------------------------------

/** C2S: whether the network of the Controller whose screen [containerId] is open sends crafts to the smallest CPU first. */
data class SetCpuOrderPayload(val containerId: Int, val smallestFirst: Boolean) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<SetCpuOrderPayload> = type("controller_cpu_order")
        val CODEC: StreamCodec<FriendlyByteBuf, SetCpuOrderPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); buf.writeBoolean(p.smallestFirst) },
            { buf -> SetCpuOrderPayload(buf.readVarInt(), buf.readBoolean()) },
        )
    }
    override fun type() = TYPE
}

// ---- Micro Star Storage ------------------------------------------------------

/** C2S: the player changed the settings of the Micro Star Storage in the open menu, from what was [shown] to [settings]. */
data class SetStarPayload(val containerId: Int, val shown: StarSettings, val settings: StarSettings) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<SetStarPayload> = type("micro_star_settings")
        val CODEC: StreamCodec<FriendlyByteBuf, SetStarPayload> = CustomPacketPayload.codec(
            { p, buf ->
                buf.writeVarInt(p.containerId)
                StarSettings.STREAM_CODEC.encode(buf, p.shown)
                StarSettings.STREAM_CODEC.encode(buf, p.settings)
            },
            { buf -> SetStarPayload(buf.readVarInt(), StarSettings.STREAM_CODEC.decode(buf), StarSettings.STREAM_CODEC.decode(buf)) },
        )
    }
    override fun type() = TYPE
}

/** C2S: the slot at [index] of the Micro Star Storage in the open menu should be for what [entry] is, or free of it when not [listed].
 *  Without a slot in mind, [index] is -1. */
data class ListInStarPayload(val containerId: Int, val index: Int, val entry: StarEntry, val listed: Boolean) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<ListInStarPayload> = type("micro_star_list_change")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, ListInStarPayload> = CustomPacketPayload.codec(
            { p, buf ->
                buf.writeVarInt(p.containerId)
                buf.writeVarInt(p.index)
                StarEntry.STREAM_CODEC.encode(buf, p.entry)
                buf.writeBoolean(p.listed)
            },
            { buf -> ListInStarPayload(buf.readVarInt(), buf.readVarInt(), StarEntry.STREAM_CODEC.decode(buf), buf.readBoolean()) },
        )
    }
    override fun type() = TYPE
}

/** C2S: what could go on the list of the Micro Star Storage in the open menu? */
data class AskStarPayload(val containerId: Int) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<AskStarPayload> = type("micro_star_ask")
        val CODEC: StreamCodec<FriendlyByteBuf, AskStarPayload> = CustomPacketPayload.codec({ p, buf -> buf.writeVarInt(p.containerId) }, { buf -> AskStarPayload(buf.readVarInt()) })
    }
    override fun type() = TYPE
}

/** S2C: the answer to [AskStarPayload], in parts. */
data class StarSuggestionsPayload(val containerId: Int, val isFirst: Boolean, val isLast: Boolean, val part: List<StarSuggestion>) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<StarSuggestionsPayload> = type("micro_star_suggestions")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, StarSuggestionsPayload> = CustomPacketPayload.codec(
            { p, buf ->
                buf.writeVarInt(p.containerId)
                buf.writeBoolean(p.isFirst)
                buf.writeBoolean(p.isLast)
                buf.writeVarInt(p.part.size)
                for (suggestion in p.part) StarSuggestion.STREAM_CODEC.encode(buf, suggestion)
            },
            { buf -> StarSuggestionsPayload(buf.readVarInt(), buf.readBoolean(), buf.readBoolean(), List(buf.readVarInt()) { StarSuggestion.STREAM_CODEC.decode(buf) }) },
        )
    }
    override fun type() = TYPE
}

/** S2C: the slots of the open menu's Micro Star Storage that [changed], by their index, and how many there are. */
data class StarListPayload(val containerId: Int, val size: Int, val changed: Map<Int, StarEntry>) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<StarListPayload> = type("micro_star_list")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, StarListPayload> = CustomPacketPayload.codec(
            { p, buf ->
                buf.writeVarInt(p.containerId)
                buf.writeVarInt(p.size)
                buf.writeVarInt(p.changed.size)
                for ((index, entry) in p.changed) {
                    buf.writeVarInt(index)
                    StarEntry.STREAM_CODEC.encode(buf, entry)
                }
            },
            { buf -> StarListPayload(buf.readVarInt(), buf.readVarInt(), (0 until buf.readVarInt()).associate { buf.readVarInt() to StarEntry.STREAM_CODEC.decode(buf) }) },
        )
    }
    override fun type() = TYPE
}

/** S2C: what the open menu [containerId] shows of its Micro Star Storage, and its [settings] when they changed. */
data class StarViewPayload(val containerId: Int, val view: StarView, val settings: StarSettings?) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<StarViewPayload> = type("micro_star_view")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, StarViewPayload> = CustomPacketPayload.codec(
            { p, buf ->
                buf.writeVarInt(p.containerId)
                StarView.STREAM_CODEC.encode(buf, p.view)
                buf.writeBoolean(p.settings != null)
                p.settings?.let { StarSettings.STREAM_CODEC.encode(buf, it) }
            },
            { buf -> StarViewPayload(buf.readVarInt(), StarView.STREAM_CODEC.decode(buf), if (buf.readBoolean()) StarSettings.STREAM_CODEC.decode(buf) else null) },
        )
    }
    override fun type() = TYPE
}

// ---- Recipe Manager ----------------------------------------------------------

/** S2C: sets that are new or changed in the open Recipe Manager, and places without one now. */
data class RecipeManagerSetsPayload(val containerId: Int, val removed: List<SetPlace>, val changed: Map<SetPlace, ItemStack>, val isLast: Boolean) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<RecipeManagerSetsPayload> = type("recipe_manager_sets")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, RecipeManagerSetsPayload> = CustomPacketPayload.codec(
            { p, buf ->
                buf.writeVarInt(p.containerId)
                buf.writeVarInt(p.removed.size)
                for (place in p.removed) SetPlace.STREAM_CODEC.encode(buf, place)
                buf.writeVarInt(p.changed.size)
                for ((place, set) in p.changed) {
                    SetPlace.STREAM_CODEC.encode(buf, place)
                    ItemStack.STREAM_CODEC.encode(buf, set)
                }
                buf.writeBoolean(p.isLast)
            },
            { buf ->
                RecipeManagerSetsPayload(
                    buf.readVarInt(), List(buf.readVarInt()) { SetPlace.STREAM_CODEC.decode(buf) },
                    List(buf.readVarInt()) { SetPlace.STREAM_CODEC.decode(buf) to ItemStack.STREAM_CODEC.decode(buf) }.toMap(), buf.readBoolean(),
                )
            },
        )
    }
    override fun type() = TYPE
}

/** S2C: what came of something the player did in the open Recipe Manager. */
data class RecipeManagerNotePayload(val containerId: Int, val note: Component) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<RecipeManagerNotePayload> = type("recipe_manager_note")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, RecipeManagerNotePayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); ComponentSerialization.STREAM_CODEC.encode(buf, p.note) },
            { buf -> RecipeManagerNotePayload(buf.readVarInt(), ComponentSerialization.STREAM_CODEC.decode(buf)) },
        )
    }
    override fun type() = TYPE
}

/** S2C: the [items] the network can craft, for the editor [containerId] of one of its stored sets. */
data class EditorCraftablesPayload(val containerId: Int, val items: List<CraftTarget>) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<EditorCraftablesPayload> = type("editor_craftables")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, EditorCraftablesPayload> = CustomPacketPayload.codec(
            { p, buf ->
                buf.writeVarInt(p.containerId)
                buf.writeVarInt(p.items.size)
                for (item in p.items) CraftTarget.STREAM_CODEC.encode(buf, item)
            },
            { buf -> EditorCraftablesPayload(buf.readVarInt(), List(buf.readVarInt()) { CraftTarget.STREAM_CODEC.decode(buf) }) },
        )
    }
    override fun type() = TYPE
}

/** S2C: when the menu [containerId] closes, the one it was opened from comes back, see [alsderda.advancednodes.screen.ScreenReturn]. */
data class ReturnsPayload(val containerId: Int) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<ReturnsPayload> = type("returns")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, ReturnsPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId) },
            { buf -> ReturnsPayload(buf.readVarInt()) },
        )
    }
    override fun type() = TYPE
}

/** C2S: edit a set listed in the open Recipe Manager, or [take] it out of its storage. */
data class OpenStoredSetPayload(val containerId: Int, val place: SetPlace, val version: Int, val take: Boolean) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<OpenStoredSetPayload> = type("open_stored_set")
        val CODEC: StreamCodec<RegistryFriendlyByteBuf, OpenStoredSetPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); SetPlace.STREAM_CODEC.encode(buf, p.place); buf.writeVarInt(p.version); buf.writeBoolean(p.take) },
            { buf -> OpenStoredSetPayload(buf.readVarInt(), SetPlace.STREAM_CODEC.decode(buf), buf.readVarInt(), buf.readBoolean()) },
        )
    }
    override fun type() = TYPE
}

/** C2S: give every recipe with the label [from] the label [to], in the open Recipe Manager. */
data class RenameLabelPayload(val containerId: Int, val from: String, val to: String) : CustomPacketPayload {
    companion object {
        val TYPE: CustomPacketPayload.Type<RenameLabelPayload> = type("rename_label")
        val CODEC: StreamCodec<FriendlyByteBuf, RenameLabelPayload> = CustomPacketPayload.codec(
            { p, buf -> buf.writeVarInt(p.containerId); buf.writeUtf(p.from, MAX_TAG_WIRE); buf.writeUtf(p.to.take(MAX_TAG_WIRE), MAX_TAG_WIRE) },
            { buf -> RenameLabelPayload(buf.readVarInt(), buf.readUtf(MAX_TAG_WIRE), buf.readUtf(MAX_TAG_WIRE)) },
        )
    }
    override fun type() = TYPE
}
