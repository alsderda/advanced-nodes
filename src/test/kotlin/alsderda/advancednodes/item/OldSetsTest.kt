package alsderda.advancednodes.item

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class OldSetsTest {

    private fun world(vararg mods: String) = CompoundTag().apply {
        put("fml", CompoundTag().apply {
            put("LoadingModList", ListTag().apply { mods.forEach { id -> add(CompoundTag().apply { putString("ModId", id) }) } })
        })
    }

    @Test
    fun `only a world with Nodeworks and never Advanced Nodes has sets older than the setting`() {
        assertEquals(true, OldSets.olderThanSetting(world("minecraft", "nodeworks")))
        assertEquals(false, OldSets.olderThanSetting(world("minecraft", "nodeworks", "advanced_nodes")))
        assertEquals(false, OldSets.olderThanSetting(world("minecraft")))
        assertEquals(false, OldSets.olderThanSetting(CompoundTag()))
    }
}
