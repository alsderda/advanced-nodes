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

// The built Nodeworks fork jar this add-on compiles and runs against, see docs/DEVELOPMENT.md.
// Set with -Pnodeworks_fork_jar=<path>, the NODEWORKS_FORK_JAR environment variable, or
// nodeworks_fork_jar in gradle.properties. A relative path is relative to this project.
val nodeworksForkJar: File = run {
    val configured = providers.environmentVariable("NODEWORKS_FORK_JAR").orNull
        ?: providers.gradleProperty("nodeworks_fork_jar").get()
    val jar = file(configured)
    if (!jar.isFile) {
        throw GradleException(
            "Nodeworks fork jar not found at $jar. Build the fork (`sh ./gradlew :neoforge:build` in the " +
                "alsderda/nodeworks checkout) and point -Pnodeworks_fork_jar or NODEWORKS_FORK_JAR at " +
                "neoforge/build/libs/nodeworks-<version>.jar, see docs/DEVELOPMENT.md."
        )
    }
    jar
}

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
    // AE2. Scoped so Gradle asks it for nothing else.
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

    runs {
        register("client") {
            client()
        }
        register("server") {
            server()
            programArgument("--nogui")
        }
        // Boots a dedicated server, waits for it to finish loading and stops it. Used by
        // the startup check in docs/DEVELOPMENT.md, with and without Advanced Nodes on the classpath.
        register("smokeServer") {
            server()
            programArgument("--nogui")
            systemProperty("advanced_nodes.smoke", "true")
            // Writes every class a Mixin changed to run/smoke/.mixin.out, to inspect what applied.
            systemProperty("mixin.debug.export", "true")
            gameDirectory = layout.projectDirectory.dir("run/smoke")
        }
        // The Nodeworks fork jar alone, without Advanced Nodes or its Mixins, on its own
        // throwaway world in run/fork-smoke. scripts/fork-only-smoke.sh starts and stops it.
        register("forkOnlySmokeServer") {
            server()
            programArgument("--nogui")
            gameDirectory = layout.projectDirectory.dir("run/fork-smoke")
            loadedMods.set(emptySet())
        }
    }

    mods {
        register(modId) {
            sourceSet(sourceSets.main.get())
        }
    }
}

dependencies {
    // Kotlin runtime, as Nodeworks uses it.
    implementation("thedarkcolour:kotlinforforge-neoforge:${providers.gradleProperty("kotlinforforge_version").get()}")

    // The Nodeworks fork, from its built jar. Never bundled: players install it as a
    // required dependency. On the runtime classpath too, so dev runs load it as a mod.
    implementation(files(nodeworksForkJar))

    // Nodeworks' own required client dependency, for dev runs.
    implementation("org.appliedenergistics:guideme:${providers.gradleProperty("guideme_version").get()}")

    // JEI's API only, for the Mixins on Nodeworks' own JEI plugin. Players may run without JEI.
    compileOnly("mezz.jei:jei-${providers.gradleProperty("minecraft_version").get()}-common-api:${providers.gradleProperty("jei_version").get()}")

    // AE2, for the Advanced Broadcast Antenna's compatibility. Players may run without it. Dev
    // and smoke runs load it with -Pae2.
    val ae2 = "maven.modrinth:ae2:${providers.gradleProperty("ae2_version").get()}"
    compileOnly(ae2)
    if (providers.gradleProperty("ae2").isPresent) runtimeOnly(ae2)

    val junitVersion = providers.gradleProperty("junit_version").get()
    testImplementation("org.junit.jupiter:junit-jupiter-api:$junitVersion")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:$junitVersion")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// The fork-only server waits for a console; scripts/fork-only-smoke.sh stops it with SIGTERM,
// which runs the normal save-and-quit shutdown hook.
tasks.matching { it.name == "runForkOnlySmokeServer" }.configureEach {
    this as JavaExec
    val dir = layout.projectDirectory.dir("run/fork-smoke").asFile
    doFirst {
        dir.mkdirs()
        dir.resolve("eula.txt").writeText("eula=true\n")
    }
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
        "nodeworks_fork_version" to providers.gradleProperty("nodeworks_fork_version").get(),
        "nodeworks_fork_revision" to providers.gradleProperty("nodeworks_fork_revision").get(),
    )
    inputs.properties(props)
    filesMatching("META-INF/neoforge.mods.toml") {
        expand(props)
    }
}
