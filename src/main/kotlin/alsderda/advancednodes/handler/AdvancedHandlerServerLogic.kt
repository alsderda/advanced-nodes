package alsderda.advancednodes.handler

import alsderda.advancednodes.block.AdvancedMultiProcessingHandlerBlockEntity
import alsderda.advancednodes.network.AdvancedHandlerStateSyncPayload
import alsderda.advancednodes.screen.AdvancedHandlerMenu
import alsderda.advancednodes.screen.AdvancedHandlerOpenData
import alsderda.advancednodes.tag.RecipeTags
import alsderda.advancednodes.tag.TagResolution
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.screen.MultiProcessingHandlerServerLogic
import damien.nodeworks.screen.ProcessingHandlerServerLogic
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer

/**
 * Server side of the Advanced Multi-Processing Handler screen. Recipes mode is Nodeworks'
 * own ([MultiProcessingHandlerServerLogic]), Tags mode is here. The claim rule for a set is
 * Nodeworks' ([ProcessingHandlerServerLogic.claimedBy]); a tag has its own: one Handler
 * per tag on a network.
 */
object AdvancedHandlerServerLogic {

    /** Who else owns [tag] on [self]'s parent network, or null. */
    fun tagClaimedBy(self: AdvancedMultiProcessingHandlerBlockEntity, tag: String, snapshot: NetworkSnapshot): String? {
        val owner = AdvancedHandlerTracker.tagOwners(snapshot.networkId ?: self.networkId, tag)
            .firstOrNull { it.blockPos != self.blockPos } ?: return null
        val pos = owner.blockPos
        return "a handler at ${pos.x}, ${pos.y}, ${pos.z}"
    }

    /** Bind the tag in place of the current one, or unbind it. A bind must find the tag
     *  on a set in the parent network's own storage and see no other Handler owning it. */
    fun toggleTag(level: ServerLevel, self: AdvancedMultiProcessingHandlerBlockEntity, rawTag: String, selected: Boolean) {
        val tag = RecipeTags.normalize(rawTag)
        if (tag.isEmpty()) return
        if (!selected) {
            if (self.boundTag == tag) self.setBoundTag("")
            return
        }
        if (self.boundTag == tag) return
        val snapshot = ProcessingHandlerServerLogic.parentSnapshot(level, self)
        if (tag !in NetworkTags.tagByName(level, snapshot).values) return
        if (tagClaimedBy(self, tag, snapshot) != null) return
        self.setBoundTag(tag)
    }

    /** Switch between Recipes and Tags mode. Whatever another Handler or a script took
     *  while the mode was off, a tag or a set, is dropped from the list coming back, so
     *  two owners never share one. */
    fun setTagMode(level: ServerLevel, self: AdvancedMultiProcessingHandlerBlockEntity, enabled: Boolean) {
        if (self.tagMode == enabled) return
        val snapshot = ProcessingHandlerServerLogic.parentSnapshot(level, self)
        if (enabled) {
            val tag = self.boundTag
            if (tag.isNotEmpty() && tagClaimedBy(self, tag, snapshot) != null) self.setBoundTag("")
        } else {
            for (name in self.savedSetNames()) {
                if (ProcessingHandlerServerLogic.claimedBy(level, self, name, snapshot) != null) self.unbindSet(name)
            }
        }
        self.setTagMode(enabled)
    }

    fun buildOpenData(level: ServerLevel, entity: AdvancedMultiProcessingHandlerBlockEntity): AdvancedHandlerOpenData {
        val base = MultiProcessingHandlerServerLogic.buildOpenData(level, entity)
        val snapshot = ProcessingHandlerServerLogic.parentSnapshot(level, entity)
        val tagByName = NetworkTags.tagByName(level, snapshot)
        val tag = entity.boundTag
        // The packet carries a capped number of sets. In Tags mode the picked tag's sets
        // must not be cut off by the Recipes list going first, so they lead.
        val sets = if (!entity.tagMode || tag.isEmpty()) base.sets else {
            base.sets.sortedBy { if (tagByName[it.set.name] == tag) 0 else 1 }
        }
        val counts = TagResolution.counts(tagByName)
        val local = snapshot.processingApis.filter(NetworkTags::isLocal).flatMap { it.apis }.distinctBy { it.name }
        val tagNames = (counts.keys + listOfNotNull(tag.takeIf { it.isNotEmpty() })).distinct().sorted()
            .take(AdvancedHandlerOpenData.MAX_TAGS_ON_WIRE)
        val tags = tagNames.map { name ->
            AdvancedHandlerOpenData.TagEntry(
                tag = name,
                setCount = counts[name] ?: 0,
                icons = local.asSequence()
                    .filter { tagByName[it.name] == name }
                    .mapNotNull { api -> api.outputs.firstOrNull { !it.optional }?.stack }
                    .distinctBy { BuiltInRegistries.ITEM.getKey(it.item) }
                    .take(AdvancedHandlerOpenData.MAX_TAG_ICONS)
                    .map { it.copyWithCount(1) }
                    .toList(),
                claimedBy = tagClaimedBy(entity, name, snapshot) ?: "",
            )
        }
        return AdvancedHandlerOpenData(
            base = base.copy(sets = sets),
            setTags = sets.map { tagByName[it.set.name] ?: "" },
            tagMode = entity.tagMode,
            boundTag = tag,
            tags = tags,
        )
    }

    /** Refreshes the open menu after a change so the lists follow without a reopen. */
    fun pushStateSyncIfOpen(level: ServerLevel, player: ServerPlayer, entity: AdvancedMultiProcessingHandlerBlockEntity) {
        val menu = player.containerMenu as? AdvancedHandlerMenu ?: return
        if (menu.devicePos != entity.blockPos) return
        player.connection.send(
            net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket(
                AdvancedHandlerStateSyncPayload(buildOpenData(level, entity))
            )
        )
    }
}
