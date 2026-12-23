package alsderda.advancednodes.smoke

import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.common.Mod
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStartedEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import org.apache.logging.log4j.LogManager
import org.slf4j.LoggerFactory

/** Runs [SmokeScenarios] once the server is up, then stops it. Only `./gradlew runSmokeServer` loads it. */
@Mod("advanced_nodes_smoke")
class SmokeMod(modBus: IEventBus) {
    init {
        modBus.addListener(TestTanks::register)
        NeoForge.EVENT_BUS.addListener(::onServerStarted)
        NeoForge.EVENT_BUS.addListener(::onServerStopped)
    }

    private var ok = false

    private fun onServerStarted(event: ServerStartedEvent) {
        ok = SmokeScenarios.run(event.server)
        LoggerFactory.getLogger("advanced_nodes-smoke").info("Smoke check: scenarios {}, stopping", if (ok) "passed" else "FAILED")
        event.server.halt(false)
    }

    /** Makes Gradle report a failure, once the world is saved. An ordinary exit would wait for the server
     *  thread, which is the one this runs on. */
    private fun onServerStopped(event: ServerStoppedEvent) {
        if (ok) return
        LogManager.shutdown()
        Runtime.getRuntime().halt(1)
    }
}
