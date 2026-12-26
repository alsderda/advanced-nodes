package alsderda.advancednodes.config

import damien.nodeworks.script.ServerPolicy
import damien.nodeworks.script.ServerSafetySettings
import net.neoforged.fml.event.config.ModConfigEvent
import net.neoforged.neoforge.common.ModConfigSpec

/** `config/advanced_nodes-server.toml`: the limits our patches add to [ServerSafetySettings], which Nodeworks' own
 *  config doesn't have. */
object AnServerConfig {
    private val defaults = ServerSafetySettings.Defaults
    private val builder = ModConfigSpec.Builder()

    private val storageCheckInterval = builder
        .comment(
            " How often, in ticks, a network that is in use reads all its storage again. 20",
            " ticks is one second. Stock counts, automatic crafts and monitors decide from",
            " what was read last. Nodeworks' own moves count at once, this is how late changes",
            " by players, hoppers and other mods are noticed. The work is spread over the",
            " interval, and storage too big for that takes longer.",
        )
        .defineInRange("storageCheckIntervalTicks", defaults.storageCheckIntervalTicks, 1, 1200)

    private val storageCheckIntervalTerminalOpen = builder
        .comment(
            " The same for a network a player has a terminal open on, so the numbers on",
            " screen keep up. 0 means no faster than storageCheckIntervalTicks.",
        )
        .defineInRange("storageCheckIntervalTerminalOpenTicks", defaults.storageCheckIntervalTerminalOpenTicks, 0, 1200)

    val refusedItemRetry: ModConfigSpec.IntValue = builder
        .comment(
            " The longest a Transfer Card waits, in ticks, before it offers its block an item",
            " the block has kept refusing. 600 ticks is 30 seconds. This is how late it can",
            " notice a new drawer for such an item. Lower values cost more time when a rule",
            " matches many items the block never takes. 0 offers everything on each run.",
        )
        .defineInRange("refusedItemRetryTicks", defaults.refusedItemRetryTicks, 0, 72_000)

    private val transferCardSearch = builder
        .comment(
            " Microseconds a tick one Transfer Card may spend looking for items its block takes.",
            " 1000 is one millisecond. A card that isn't through goes on in the next tick, so",
            " with a lower value it takes longer to find something among a great many items.",
            " Moving what it found isn't counted, maxItemMoveMsPerTickPerNetwork in the",
            " Nodeworks server config limits that.",
        )
        .defineInRange("transferCardSearchMicrosPerTick", defaults.transferCardSearchMicrosPerTick, 10, 50_000)

    val SPEC: ModConfigSpec = builder.build()

    /** [settings] with the values of this config. Nodeworks may load its config first, then they are still the defaults
     *  and [onConfigEvent] fills them in. */
    @JvmStatic
    fun applyTo(settings: ServerSafetySettings): ServerSafetySettings =
        if (!SPEC.isLoaded) settings
        else settings.copy(
            storageCheckIntervalTicks = storageCheckInterval.get(),
            storageCheckIntervalTerminalOpenTicks = storageCheckIntervalTerminalOpen.get(),
            refusedItemRetryTicks = refusedItemRetry.get(),
            transferCardSearchMicrosPerTick = transferCardSearch.get(),
        )

    fun onConfigEvent(event: ModConfigEvent) {
        if (event is ModConfigEvent.Unloading || event.config.spec !== SPEC) return
        ServerPolicy.update(applyTo(ServerPolicy.current))
    }
}
