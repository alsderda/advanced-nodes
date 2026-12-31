package alsderda.advancednodes.smoke

import org.spongepowered.asm.mixin.MixinEnvironment
import org.spongepowered.asm.mixin.transformer.throwables.IllegalClassLoadError

/** Loads every class this mod changes, so one that can't apply shows here and not when a player gets to it. */
internal object ClassChecks {

    /** A patched class that needs one of the [absent] packages is passed over. */
    fun run(absent: List<String>, check: (what: String, ok: Boolean, detail: () -> Any?) -> Unit) {
        val audit = runCatching { MixinEnvironment.getCurrentEnvironment().audit() }
        check("every Mixin target loads", audit.isSuccess) { audit.exceptionOrNull() }

        val index = Class.forName("alsderda.advancednodes.patches.NodeworksPatches").getResourceAsStream("/nodeworks-patches/index.txt")!!
        val names = index.bufferedReader().readLines().filter { !it.startsWith("package ") }.map { it.substringAfter(' ') }
        var verified = 0
        val broken = names.mapNotNull { name ->
            // Reading the methods links the class, with the JVM's checks.
            val problem = runCatching { Class.forName(name, false, javaClass.classLoader).declaredMethods; verified++ }.exceptionOrNull()
            // Mixins the patches add are never loaded by name. The audit above covers those whose mod is installed.
            if (problem == null || problem is IllegalClassLoadError || absent.any { it in problem.toString() }) null else "$name: $problem"
        }
        check("$verified of ${names.size} patched Nodeworks classes load here", broken.isEmpty() && verified > names.size / 2) { broken }
    }
}
