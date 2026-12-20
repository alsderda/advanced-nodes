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

repositories {
    // The Nodeworks fork, see gradle.properties. mavenLocal is scoped to its group so
    // nothing else ever resolves from a developer's local repository.
    mavenLocal {
        content { includeGroup("damien.nodeworks") }
    }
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
        // the startup check in README.md, with and without Advanced Nodes on the classpath.
        register("smokeServer") {
            server()
            programArgument("--nogui")
            systemProperty("advanced_nodes.smoke", "true")
            gameDirectory = layout.projectDirectory.dir("run/smoke")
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

    // The Nodeworks fork. Never bundled: players install it as a required dependency.
    implementation("damien.nodeworks:nodeworks-fork:${providers.gradleProperty("nodeworks_fork_version").get()}")

    // Nodeworks' own required client dependency, for dev runs.
    implementation("org.appliedenergistics:guideme:${providers.gradleProperty("guideme_version").get()}")

    val junitVersion = providers.gradleProperty("junit_version").get()
    testImplementation("org.junit.jupiter:junit-jupiter-api:$junitVersion")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:$junitVersion")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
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
        "nodeworks_api_version" to providers.gradleProperty("nodeworks_api_version").get(),
    )
    inputs.properties(props)
    filesMatching("META-INF/neoforge.mods.toml") {
        expand(props)
    }
}
