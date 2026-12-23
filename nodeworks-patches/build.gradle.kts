import org.objectweb.asm.ClassReader
import org.objectweb.asm.tree.ClassNode
import org.objectweb.asm.util.TraceClassVisitor
import java.io.PrintWriter
import java.io.StringWriter
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.ZipFile
import javax.inject.Inject

buildscript {
    repositories { mavenCentral() }
    dependencies { classpath("org.ow2.asm:asm-util:9.9.1") }
}

plugins {
    `java-library`
}

group = providers.gradleProperty("maven_group").get()
version = providers.gradleProperty("mod_version").get()

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

repositories {
    maven {
        name = "NeoForge"
        url = uri("https://maven.neoforged.net/releases")
    }
    // Scoped so Gradle asks it for nothing else.
    maven {
        name = "Modrinth"
        url = uri("https://api.modrinth.com/maven")
        content { includeGroup("maven.modrinth") }
    }
    mavenCentral()
}

/** The Nodeworks jar players install, which the patched classes are compared with. */
val officialNodeworks: Configuration by configurations.creating { isTransitive = false }

dependencies {
    officialNodeworks("maven.modrinth:nodeworks:${providers.gradleProperty("nodeworks_version").get()}")

    compileOnly("net.neoforged.fancymodloader:loader:${providers.gradleProperty("fml_version").get()}") { isTransitive = false }
    compileOnly("org.ow2.asm:asm-tree:9.9.1")
    compileOnly("org.jetbrains:annotations:26.0.2")
}

/** Checks out Nodeworks at the commit of its release, applies the patches and guide changes and runs Nodeworks' own build. */
abstract class BuildPatchedNodeworks : DefaultTask() {
    @get:Input
    abstract val repository: Property<String>

    @get:Input
    abstract val commit: Property<String>

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val patches: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val guideChanges: DirectoryProperty

    @get:Internal
    abstract val checkout: DirectoryProperty

    @get:OutputFile
    abstract val jar: RegularFileProperty

    @get:OutputFile
    abstract val license: RegularFileProperty

    @get:Inject
    abstract val exec: ExecOperations

    private fun run(vararg command: String) {
        exec.exec {
            workingDir = checkout.get().asFile
            commandLine(*command)
        }
    }

    @TaskAction
    fun build() {
        val dir = checkout.get().asFile
        if (!dir.resolve(".git").isDirectory) {
            dir.mkdirs()
            run("git", "init", "--quiet")
        }
        val sha = commit.get()
        val fetched = exec.exec {
            workingDir = dir
            commandLine("git", "rev-parse", "--quiet", "--verify", "$sha^{commit}")
            isIgnoreExitValue = true
        }.exitValue == 0
        if (!fetched) run("git", "fetch", "--quiet", "--depth", "1", repository.get(), sha)
        run("git", "-c", "advice.detachedHead=false", "checkout", "--quiet", "--force", sha)
        // Not -x: Nodeworks' own Gradle caches are ignored files, and keep the next build fast.
        run("git", "clean", "--quiet", "-fd")
        val files = patches.get().asFile.listFiles { f -> f.extension == "patch" }!!.sortedBy { it.name }
        val guide = guideChanges.get().asFile.walk().filter { it.extension == "diff" }.sorted()
        run("git", "apply", "--whitespace=nowarn", *guide.map { it.absolutePath }.toList().toTypedArray())
        run("git", "apply", "--whitespace=nowarn", *files.map { it.absolutePath }.toTypedArray())

        val libs = dir.resolve("neoforge/build/libs")
        libs.deleteRecursively()
        val windows = System.getProperty("os.name").startsWith("Windows")
        val gradlew = if (windows) arrayOf("cmd", "/c", "gradlew.bat") else arrayOf("sh", "./gradlew")
        // Its unit tests cover the patches, the ones they add included.
        run(*gradlew, ":common:test", ":neoforge:shadowJar", "--console=plain", "--warning-mode=none")
        val built = libs.listFiles { f -> f.extension == "jar" && !f.name.endsWith("-slim.jar") }!!.single()
        built.copyTo(jar.get().asFile, overwrite = true)
        dir.resolve("LICENSE").copyTo(license.get().asFile, overwrite = true)
    }
}

/** Keeps what differs from the official jar: classes for the loader, and other files as resources. */
abstract class ExtractPatches : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val patched: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val official: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val classes: DirectoryProperty

    @get:OutputDirectory
    abstract val resources: DirectoryProperty

    /** What a class does, without line numbers, which move when a patch adds lines above it.
     *  Methods are sorted: the compiler doesn't always write the bridges in the same order. */
    private fun normalized(bytes: ByteArray): String {
        val node = ClassNode()
        ClassReader(bytes).accept(node, ClassReader.SKIP_DEBUG)
        node.methods.sortBy { it.name + it.desc }
        val out = StringWriter()
        node.accept(TraceClassVisitor(PrintWriter(out)))
        return out.toString()
    }

    @TaskAction
    fun extract() {
        val classDir = classes.get().asFile.apply { deleteRecursively() }
        val resourceDir = resources.get().asFile.apply { deleteRecursively(); mkdirs() }
        val index = sortedSetOf<String>()
        ZipFile(official.singleFile).use { before ->
            val packages = before.entries().asSequence().filter { it.name.endsWith(".class") }.mapTo(HashSet()) { it.name.substringBeforeLast('/') }
            ZipFile(patched.get().asFile).use { after ->
                for (entry in after.entries().asSequence().filter { !it.isDirectory && !it.name.startsWith("META-INF/") }) {
                    val new = after.getInputStream(entry).use { it.readBytes() }
                    val old = before.getEntry(entry.name)?.let { e -> before.getInputStream(e).use { it.readBytes() } }
                    if (old != null && old.contentEquals(new)) continue
                    if (!entry.name.endsWith(".class")) {
                        resourceDir.resolve(entry.name).apply { parentFile.mkdirs() }.writeBytes(new)
                        continue
                    }
                    if (old != null && normalized(old) == normalized(new)) continue
                    val name = entry.name.removeSuffix(".class").replace('/', '.')
                    index += if (old == null) "added $name"
                        else HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(old)) + " $name"
                    val inPackage = entry.name.substringBeforeLast('/')
                    if (inPackage !in packages) index += "package ${inPackage.replace('/', '.')}"
                    classDir.resolve("nodeworks-patches/classes/${entry.name}").apply { parentFile.mkdirs() }.writeBytes(new)
                }
            }
        }
        classDir.resolve("nodeworks-patches/index.txt").writeText(index.joinToString("\n", postfix = "\n"))
        logger.lifecycle("Nodeworks classes changed: ${index.count { !it.startsWith("added") && !it.startsWith("package") }}, added: ${index.count { it.startsWith("added") }}")
    }
}

val buildPatchedNodeworks by tasks.registering(BuildPatchedNodeworks::class) {
    repository = providers.gradleProperty("nodeworks_repository")
    commit = providers.gradleProperty("nodeworks_commit")
    patches = layout.projectDirectory.dir("patches")
    guideChanges = rootProject.layout.projectDirectory.dir("guidebook/nodeworks")
    checkout = layout.buildDirectory.dir("nodeworks")
    jar = layout.buildDirectory.file("patched/nodeworks-patched.jar")
    license = layout.buildDirectory.file("patched/LICENSE")
}

val extractPatches by tasks.registering(ExtractPatches::class) {
    patched = buildPatchedNodeworks.flatMap { it.jar }
    official.from(officialNodeworks)
    classes = layout.buildDirectory.dir("extracted/classes")
    resources = layout.buildDirectory.dir("extracted/resources")
}

tasks.jar {
    from(extractPatches.flatMap { it.classes })
    from(buildPatchedNodeworks.flatMap { it.license }) {
        into("META-INF")
        rename { "LICENSE-nodeworks" }
    }
    // A plain library to the loader, which is how it finds class processors in time.
    manifest.attributes("FMLModType" to "LIBRARY", "Automatic-Module-Name" to "alsderda.advancednodes.patches")
}

/** Nodeworks as the game sees it, for the add-on to compile and unit test against. */
val patchedNodeworks: Configuration by configurations.creating { isCanBeResolved = false }
/** Nodeworks' changed texts and guide pages, packed with the add-on's own resources. */
val patchedResources: Configuration by configurations.creating { isCanBeResolved = false }

artifacts {
    add(patchedNodeworks.name, buildPatchedNodeworks.flatMap { it.jar }) { builtBy(buildPatchedNodeworks) }
    add(patchedResources.name, extractPatches.flatMap { it.resources }) { builtBy(extractPatches) }
}
