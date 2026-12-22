package alsderda.advancednodes.smoke

import net.neoforged.fml.common.Mod
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStartedEvent
import org.slf4j.LoggerFactory

/** Runs [SmokeScenarios] once the server is up, then stops it. Only `./gradlew runSmokeServer` loads it. */
@Mod("advanced_nodes_smoke")
class SmokeMod {
    init {
        NeoForge.EVENT_BUS.addListener(::onServerStarted)
    }

    private fun onServerStarted(event: ServerStartedEvent) {
        val ok = SmokeScenarios.run(event.server)
        LoggerFactory.getLogger("advanced_nodes-smoke").info("Smoke check: scenarios {}, stopping", if (ok) "passed" else "FAILED")
        event.server.halt(false)
    }
}
