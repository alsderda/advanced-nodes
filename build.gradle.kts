import java.time.Duration

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.3.10"
    id("net.neoforged.moddev")
}

val modId: String = providers.gradleProperty("mod_id").get()
version = providers.gradleProperty("mod_version").get()
group = providers.gradleProperty("maven_group").get()

base {
    archivesName = providers.gradleProperty("archives_base_name")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 25
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_25
    }
}

/** In-game checks, a mod of its own that only the smoke server and the client check load. */
val smoke: SourceSet by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output
    runtimeClasspath += sourceSets.main.get().output
}
kotlin.target.compilations.named("smoke") { associateWith(kotlin.target.compilations.getByName("main")) }
configurations.named(smoke.compileOnlyConfigurationName) { extendsFrom(configurations.compileOnly.get()) }
configurations.named(smoke.implementationConfigurationName) { extendsFrom(configurations.implementation.get()) }
configurations.named(smoke.runtimeOnlyConfigurationName) { extendsFrom(configurations.runtimeOnly.get()) }

/** The classpath of the client check: the smoke checks, and JEI for the Mixins on its plugin. */
val clientCheck: SourceSet by sourceSets.creating {
    runtimeClasspath += smoke.output + sourceSets.main.get().output
}
configurations.named(clientCheck.implementationConfigurationName) { extendsFrom(configurations[smoke.implementationConfigurationName]) }
configurations.named(clientCheck.runtimeOnlyConfigurationName) { extendsFrom(configurations[smoke.runtimeOnlyConfigurationName]) }

// Only the test harness is a development mod. Neither main's output nor the standalone
// patch library may be on this classpath, or a broken distribution could still pass.
val packaged: SourceSet by sourceSets.creating {
    runtimeClasspath += smoke.output
}
// Kotlin for Forge supplies both stdlib and reflection in the same class loader.
configurations.named(packaged.runtimeClasspathConfigurationName) { exclude(group = "org.jetbrains.kotlin") }
val serverMods: Configuration by configurations.creating { isTransitive = false }
val clientMods: Configuration by configurations.creating {
    isTransitive = false
    extendsFrom(serverMods)
}

/** Nodeworks with the patches of :nodeworks-patches applied, see there. */
val patchedNodeworks: Configuration by configurations.creating { isTransitive = false }
/** The Nodeworks texts and guide pages those patches change. */
val patchedResources: Configuration by configurations.creating { isTransitive = false }

repositories {
    maven {
        name = "KotlinForForge"
        url = uri("https://thedarkcolour.github.io/KotlinForForge/")
    }
    maven {
        name = "Jared"
        url = uri("https://maven.blamejared.com/")
    }
    maven {
        name = "Central Snapshots"
        url = uri("https://central.sonatype.com/repository/maven-snapshots/")
    }
    // AE2 and Nodeworks. Scoped so Gradle asks it for nothing else.
    maven {
        name = "Modrinth"
        url = uri("https://api.modrinth.com/maven")
        content { includeGroup("maven.modrinth") }
    }
    mavenCentral()
}

neoForge {
    version = providers.gradleProperty("neoforge_version").get()

    // Minecraft on the unit-test classpath too, the tests use vanilla types.
    addModdingDependenciesTo(sourceSets.test.get())
    addModdingDependenciesTo(smoke)
    addModdingDependenciesTo(clientCheck)
    addModdingDependenciesTo(packaged)

    val addon = mods.register(modId) {
        sourceSet(sourceSets.main.get())
    }
    val smokeChecks = mods.register("${modId}_smoke") {
        sourceSet(smoke)
    }

    runs {
        configureEach {
            loadedMods = listOf(addon.get())
        }
        register("packagedServer") {
            server()
            programArgument("--nogui")
            sourceSet = packaged
            loadedMods = listOf(smokeChecks.get())
            gameDirectory = layout.buildDirectory.dir("packaged-server")
        }
        register("packagedClient") {
            client()
            sourceSet = packaged
            loadedMods = listOf(smokeChecks.get())
            gameDirectory = layout.buildDirectory.dir("packaged-client")
        }
        register("client") {
            client()
        }
        // Opens the guide at startup, with the add-on's pages live from guidebook/.
        register("guide") {
            client()
            systemProperty("guideme.nodeworks.guide.sources", layout.projectDirectory.dir("guidebook").asFile.absolutePath)
            systemProperty("guideme.showOnStartup", providers.gradleProperty("page").map { "nodeworks:guide!$it" }.getOrElse("nodeworks:guide!advanced_nodes/index.md"))
        }
        register("server") {
            server()
            programArgument("--nogui")
        }
        // Boots a dedicated server, runs the checks in src/smoke and stops it, see
        // docs/DEVELOPMENT.md.
        register("smokeServer") {
            server()
            programArgument("--nogui")
            sourceSet = smoke
            loadedMods.add(smokeChecks)
            // Writes every class a Mixin changed to run/smoke/.mixin.out, to inspect what applied.
            systemProperty("mixin.debug.export", "true")
            for (name in listOf("random", "seed")) providers.gradleProperty(name).orNull?.let { systemProperty("advanced_nodes.$name", it) }
            gameDirectory = layout.projectDirectory.dir("run/smoke")
        }
        // Starts a client, loads every class the Mixins and patches change and stops it.
        register("clientCheck") {
            client()
            sourceSet = clientCheck
            loadedMods.add(smokeChecks)
            gameDirectory = layout.projectDirectory.dir("run/client-check")
        }
    }
}

dependencies {
    serverMods("maven.modrinth:kotlin-for-forge:${providers.gradleProperty("kotlinforforge_version").get()}")
    serverMods("maven.modrinth:nodeworks:${providers.gradleProperty("nodeworks_version").get()}")
    clientMods("org.appliedenergistics:guideme:${providers.gradleProperty("guideme_version").get()}")

    // Kotlin runtime, as Nodeworks uses it.
    implementation("thedarkcolour:kotlinforforge-neoforge:${providers.gradleProperty("kotlinforforge_version").get()}")

    // The add-on compiles against the patched Nodeworks and runs on the official jar, which the
    // nested patches change as it loads, as for players. Never bundled: it's a required dependency.
    patchedNodeworks(project(":nodeworks-patches", "patchedNodeworks"))
    patchedResources(project(":nodeworks-patches", "patchedResources"))
    compileOnly(files(patchedNodeworks))
    testImplementation(files(patchedNodeworks))
    runtimeOnly("maven.modrinth:nodeworks:${providers.gradleProperty("nodeworks_version").get()}")
    runtimeOnly(project(":nodeworks-patches"))
    jarJar(project(":nodeworks-patches"))

    // Nodeworks' own required client dependency, for dev runs.
    implementation("org.appliedenergistics:guideme:${providers.gradleProperty("guideme_version").get()}")

    // JEI's API only, for the Mixins on Nodeworks' own JEI plugin. Players may run without JEI.
    compileOnly("mezz.jei:jei-${providers.gradleProperty("minecraft_version").get()}-common-api:${providers.gradleProperty("jei_version").get()}")
    val jei = "mezz.jei:jei-${providers.gradleProperty("minecraft_version").get()}-neoforge:${providers.gradleProperty("jei_version").get()}"
    add(clientCheck.runtimeOnlyConfigurationName, jei)
    clientMods(jei)

    // AE2, for the Advanced Broadcast Antenna's compatibility. Players may run without it. Dev
    // and smoke runs load it with -Pae2.
    val ae2 = "maven.modrinth:ae2:${providers.gradleProperty("ae2_version").get()}"
    compileOnly(ae2)
    if (providers.gradleProperty("ae2").isPresent) runtimeOnly(ae2)

    // Iris' API only, so shader packs draw the light in Micro Star Storages right. Players may run without it.
    compileOnly("maven.modrinth:iris:${providers.gradleProperty("iris_version").get()}")

    val junitVersion = providers.gradleProperty("junit_version").get()
    testImplementation("org.junit.jupiter:junit-jupiter-api:$junitVersion")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:$junitVersion")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// Unit tests run without the mod loader, so they get the patched classes directly.
configurations.testRuntimeClasspath {
    exclude(group = "maven.modrinth", module = "nodeworks")
}

tasks.named<Test>("test") {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
    }
}

tasks.processResources {
    val props = mapOf(
        "version" to project.version,
        "nodeworks_version" to providers.gradleProperty("nodeworks_version").get(),
        "neoforge_version" to providers.gradleProperty("neoforge_version").get(),
    )
    inputs.properties(props)
    filesMatching("META-INF/neoforge.mods.toml") {
        expand(props)
    }
    from(patchedResources)
    from("guidebook/advanced_nodes") { into("assets/nodeworks/nodeworksguide/advanced_nodes") }
}

// A game that can't load stays open on its error screen.
tasks.matching { it.name == "runClientCheck" }.configureEach { timeout = Duration.ofMinutes(3) }

/** The commit in the jar's name tells builds of one version apart, `-dirty` when something isn't committed. */
val commit = providers.exec {
    commandLine("git", "describe", "--always", "--dirty", "--exclude=*", "--abbrev=7")
    // Nothing is added outside a git checkout.
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim() }

tasks.jar {
    archiveClassifier = commit
    from("LICENSE")
}

for ((side, mods) in mapOf("Server" to serverMods, "Client" to clientMods)) {
    val prepare = tasks.register<Sync>("preparePackaged$side") {
        into(layout.buildDirectory.dir("packaged-${side.lowercase()}/mods"))
        from(mods)
        from(providers.gradleProperty("checkJar").map { file(it) }.orElse(tasks.jar.flatMap { it.archiveFile }.map { it.asFile }))
    }
    tasks.named("runPackaged$side") {
        dependsOn(prepare)
        timeout = Duration.ofMinutes(3)
    }
}
