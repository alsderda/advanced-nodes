package alsderda.advancednodes.smoke

import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.common.Mod
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent
import net.neoforged.fml.loading.FMLEnvironment
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.server.ServerStartedEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import org.apache.logging.log4j.LogManager
import org.slf4j.LoggerFactory

/** Runs [SmokeScenarios] once the server is up, or [ClassChecks] once the client is loaded, then stops the game.
 *  Only `./gradlew runSmokeServer` and `runClientCheck` load it. */
@Mod("advanced_nodes_smoke")
class SmokeMod(modBus: IEventBus) {
    init {
        modBus.addListener(TestTanks::register)
        modBus.addListener(ScriptChecks::register)
        modBus.addListener(TestInventories::register)
        modBus.addListener(StarChecks::register)
        modBus.addListener(TestData::register)
        if (FMLEnvironment.getDist() == Dist.CLIENT) modBus.addListener(::onClientLoaded)
        NeoForge.EVENT_BUS.addListener(::onServerStarted)
        NeoForge.EVENT_BUS.addListener(::onServerStopped)
    }

    private var ok = false

    /** A screen or JEI class only links on a client, and only a client applies the Mixins on them. */
    private fun onClientLoaded(event: FMLLoadCompleteEvent) {
        val logger = LoggerFactory.getLogger("advanced_nodes-smoke")
        var ok = true
        ClassChecks.run(absent = listOf("appeng", "top/theillusivec4")) { what, passed, detail ->
            ok = ok && passed
            if (passed) logger.info("SMOKE PASS {}", what) else logger.error("SMOKE FAIL {} ({})", what, detail())
        }
        logger.info("Client check: {}", if (ok) "passed" else "FAILED")
        LogManager.shutdown()
        // The window is open and the game would go on to the title screen.
        Runtime.getRuntime().halt(if (ok) 0 else 1)
    }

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
