package alsderda.advancednodes.item

import alsderda.advancednodes.AdvancedNodes
import damien.nodeworks.card.ProcessingSet
import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import net.minecraft.server.MinecraftServer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.storage.LevelResource
import net.neoforged.neoforge.event.ModMismatchEvent
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

/**
 * Processing Sets that don't say whether they are Metadata: Exact or Any. Until 0.2.1 that meant
 * Exact. In a world from Nodeworks alone it means the set is older than the setting, and then one
 * with substitutions on took any copy of an item.
 *
 * Which of the two a world is gets decided when it is first opened and is kept in the world, since
 * its list of mods has Advanced Nodes in it from then on.
 */
object OldSets {
    private val logger = LoggerFactory.getLogger(AdvancedNodes.MOD_ID)
    private const val KEY = "older_than_setting"

    /** Whether the open world's undecided sets are older than the setting. Clients are told. */
    @JvmStatic
    @Volatile
    var inWorld = false

    @JvmStatic
    fun isAny(stack: ItemStack): Boolean =
        inWorld && stack.get(DataComponents.CUSTOM_DATA)?.copyTag()?.contains("metadataAny") == false && ProcessingSet.isFuzzy(stack)

    /** Whether the world [levelDat] belongs to ran Nodeworks, but never Advanced Nodes. */
    fun olderThanSetting(levelDat: CompoundTag): Boolean {
        val mods = levelDat.getCompoundOrEmpty("fml").getListOrEmpty("LoadingModList")
        val ids = (0 until mods.size).mapTo(HashSet()) { mods.getCompoundOrEmpty(it).getStringOr("ModId", "") }
        return "nodeworks" in ids && AdvancedNodes.MOD_ID !in ids
    }

    /** Fires whenever a world is opened, before the game writes its new list of mods. */
    fun onWorldOpened(event: ModMismatchEvent) {
        val world = event.levelDirectory
        val file = file(world.path())
        if (Files.exists(file)) return
        val levelDat = listOf(world.dataFile(), world.oldDataFile()).firstNotNullOfOrNull { read(it) } ?: return
        try {
            Files.createDirectories(file.parent)
            NbtIo.writeCompressed(CompoundTag().apply { putBoolean(KEY, olderThanSetting(levelDat)) }, file)
        } catch (e: Exception) {
            logger.error("Can't save whether the world's Processing Sets are older than Metadata: Exact/Any, they stay Exact", e)
        }
    }

    fun onServerStarting(server: MinecraftServer) {
        inWorld = read(file(server.getWorldPath(LevelResource.ROOT)))?.getBooleanOr(KEY, false) == true
        if (inWorld) logger.info("Processing Sets from before Metadata: Exact/Any use Any if they have substitutions on")
    }

    private fun file(world: Path): Path = world.resolve("data").resolve(AdvancedNodes.MOD_ID).resolve("old_sets.dat")

    private fun read(file: Path): CompoundTag? = try {
        if (Files.exists(file)) NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()) else null
    } catch (e: Exception) {
        logger.error("Can't read {}", file, e)
        null
    }
}
