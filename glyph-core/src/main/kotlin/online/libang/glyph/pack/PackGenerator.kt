package online.libang.glyph.pack

import kr.toxicity.hud.api.plugin.ReloadInfo
import online.libang.glyph.api.pack.PackPolicy
import online.libang.glyph.manager.ConfigManagerImpl
import online.libang.glyph.shader.compose.PackIncludeSource
import online.libang.glyph.shader.compose.ShaderIncludeSource
import online.libang.glyph.util.*
import online.libang.glyph.util.forEach
import java.io.File
import java.util.*
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

object PackGenerator {
    private val tasks = TreeMap<String, MutableList<Pair<String, PackFile>>>()

    /** Plugin contributions, collected once per build after the operator's merge-other-folders. */
    val contributions = PackContributionRegistry()

    /** Diagnostics of the last build's contribution step. */
    @Volatile
    var lastContributionDiagnostics: List<PackDiagnostic> = emptyList()
        private set

    /** Composed core shaders of the last successful build, the reference for [ExternalPackInspection]. */
    @Volatile
    var lastGlyphShaders: Map<String, ByteArray> = emptyMap()
        private set

    /** Contributions collected for the build in progress; collected at most once per build. */
    @Volatile
    private var prepared: CollectedContributions? = null

    /** Starts a reload: forgets what a previous, possibly failed build collected. */
    fun beginBuild() {
        prepared = null
    }

    /**
     * Runs every contributor once for the build in progress and keeps the result, so shader composition can read
     * contributed includes and [generate] adds exactly the same files.
     */
    fun prepareContributions(): CollectedContributions = synchronized(this) {
        prepared ?: run {
            var meta = PackMeta.default
            ConfigManagerImpl.mergeOtherFolders.forEach { name ->
                val target = DATA_FOLDER.parentFile.subFolder(name)
                runCatching {
                    when {
                        target.isDirectory -> File(target, "pack.mcmeta").takeIf { it.isFile }?.let { meta += it.toMcmeta() }
                        target.extension == "zip" -> java.util.zip.ZipFile(target).use { zip ->
                            zip.getEntry("pack.mcmeta")?.let { e -> meta += zip.getInputStream(e).use { it.readAllBytes() }.toMcmeta() }
                        }
                    }
                }
            }
            PackContributionRegistry.collect(contributions.contributions(), ConfigManagerImpl.namespace,
                meta.overlays?.entries.orEmpty()).also {
                prepared = it
                contributions.stage(it)
            }
        }
    }

    /**
     * Every shader include the build in progress can see: the operator's merged folders, plugin contributions and
     * the includes Glyph itself has queued so far. Used to validate shader extensions and legacy snippets.
     */
    fun includeSource(): ShaderIncludeSource {
        val merged = PackIncludeSource(ConfigManagerImpl.mergeOtherFolders.map { File(DATA_FOLDER.parentFile, it) })
        val contributed = PackIncludeSource.ofFiles(prepareContributions().files.map { file -> file.path to { file.bytes } })
        val own = PackIncludeSource.ofFiles(synchronized(tasks) { tasks.values.flatMap { it.toList() } }.map { (_, file) -> file.path to file })
        return PackIncludeSource.combine(merged, contributed, own)
    }

    internal fun generate(info: ReloadInfo): CompiledPack {
        val sender = info.sender
        val resourcePack = runCatching {
            var meta = PackMeta.default
            ConfigManagerImpl.mergeOtherFolders.forEach {
                val mergeTarget = DATA_FOLDER.parentFile.subFolder(it)
                when {
                    mergeTarget.isDirectory -> mergeFolder(mergeTarget) { subMeta ->
                        meta += subMeta
                    }
                    mergeTarget.extension == "zip" -> mergeZip(mergeTarget) { subMeta ->
                        meta += subMeta
                    }
                }
            }
            PackOverlay.entries.forEach {
                it.loadAssets()
            }
            val collected = prepareContributions()
            lastContributionDiagnostics = collected.diagnostics
            collected.diagnostics.forEach {
                if (it.level == PackDiagnostic.Level.INFO) info("Pack contribution $it") else warn("Pack contribution $it")
            }
            for (file in collected.files) addTask(file.path, file.origin, file.policy) { file.bytes }
            if (collected.overlays.isNotEmpty()) meta = meta.copy(overlays = (meta.overlays ?: PackMeta.Overlay()) + PackMeta.Overlay(collected.overlays))
            addTask(listOf("pack.mcmeta")) {
                meta.toByteArray()
            }
            BOOTSTRAP.resource("icon.png")?.buffered()?.use {
                val read = it.readAllBytes()
                addTask(listOf("pack.png")) {
                    read
                }
            }
            val compiler = CompiledPack.Builder()
            val snapshot = synchronized(tasks) { tasks.values.flatMap { it.toList() } }
            for ((origin, task) in snapshot) compiler.add(task.path, task(), origin, task.policy)
            compiler.build().also { lastGlyphShaders = ExternalPackInspection.glyphShaders(it.files) }
        }.getOrElse {
            it.handle(sender, "Unable to make a resource pack.")
            synchronized(tasks) { tasks.clear() }
            prepared = null
            throw it
        }
        synchronized(tasks) { tasks.clear() }
        prepared = null
        return resourcePack
    }

    private fun mergeFolder(mergeTarget: File, metaBlock: (PackMeta) -> Unit) {
        val mergeLength = mergeTarget.path.length + 1
        fun addFile(target: File) {
            if (target.isDirectory) target.forEach { t ->
                addFile(t)
            } else {
                addTask(target.path.substring(mergeLength).split(File.separatorChar), mergeTarget.path) {
                    target.inputStream().buffered().use { stream ->
                        stream.readAllBytes()
                    }
                }
            }
        }
        mergeTarget.forEach { target ->
            if (target.name == "pack.mcmeta") {
                runCatching {
                    metaBlock(target.toMcmeta())
                }.getOrElse { e ->
                    e.handle("Invalid pack.mcmeta: ${target.path}")
                }
            } else addFile(target)
        }
    }

    private fun mergeZip(mergeTarget: File, metaBlock: (PackMeta) -> Unit) {
        ZipInputStream(mergeTarget.inputStream().buffered()).use {
            var entry: ZipEntry?
            do {
                entry = it.nextEntry
                entry?.let { e ->
                    if (e.isDirectory) { it.closeEntry(); return@let }
                    val read = it.readAllBytes()
                    if (e.name == "pack.mcmeta") {
                        runCatching {
                            metaBlock(read.toMcmeta())
                        }.getOrElse { e ->
                            e.handle("Invalid pack.mcmeta: ${mergeTarget.path}")
                        }
                    } else {
                        addTask(e.name.split('/'), mergeTarget.path) {
                            read
                        }
                    }
                    it.closeEntry()
                }
            } while (entry != null)
        }
    }

    fun addTask(dir: Iterable<String>, origin: String = "Glyph", policy: PackPolicy = PackPolicy.IDENTICAL_OK, byteArray: () -> ByteArray) =
        addTask(dir.joinToString("/"), origin, policy, byteArray)

    internal fun addTask(path: String, origin: String, policy: PackPolicy, byteArray: () -> ByteArray) {
        CompiledPack.validatePath(path)
        synchronized(tasks) {
            tasks.getOrPut(path) { ArrayList() }.add(origin to PackFile(path, byteArray, policy))
        }
    }
}
