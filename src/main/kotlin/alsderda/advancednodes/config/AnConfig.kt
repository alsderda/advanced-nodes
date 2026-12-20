package alsderda.advancednodes.config

import net.neoforged.neoforge.common.ModConfigSpec

/** `serverconfig/advanced_nodes-server.toml`. */
object AnConfig {
    private val builder = ModConfigSpec.Builder()

    val SMALLEST_CPU_FIRST: ModConfigSpec.BooleanValue = builder
        .comment(
            "Send each craft to the smallest Crafting CPU that can hold it, the fastest among",
            "CPUs of the same size, so big CPUs stay free for the crafts only they can run.",
            "False keeps Nodeworks' own order (largest first). Nodeworks always decides which",
            "CPUs are eligible.",
        )
        .define("smallestCpuFirst", true)

    val SPEC: ModConfigSpec = builder.build()
}
