package online.libang.glyph.pack

import java.io.File
import java.util.zip.ZipFile

/**
 * Read-only check of a pack that another plugin assembled from Glyph's output (CraftEngine's final pack).
 * It reports whether Glyph's composed core shaders and overlay declarations survived the merge. It never changes,
 * filters or rewrites the inspected pack.
 */
object ExternalPackInspection {
    data class Finding(val level: Level, val message: String) {
        enum class Level { INFO, WARNING }

        override fun toString() = "[${level.name.lowercase()}] $message"
    }

    private val glyphShader = Regex("glyph_[^/]+/assets/minecraft/shaders/core/.+")
    private val coreShader = Regex("(?:([^/]+)/)?assets/minecraft/shaders/core/([^/]+)")

    /** @return the composed core shaders of a Glyph build, the reference for [inspect] */
    fun glyphShaders(files: Map<String, ByteArray>): Map<String, ByteArray> = files.filterKeys(glyphShader::matches)

    /**
     * @param paths every file path in the inspected pack
     * @param read reads one file of the inspected pack, or null if it cannot be read
     * @param expected Glyph's composed core shaders, from [glyphShaders]
     * @param overlays Glyph's overlays and the stable client format each must apply to
     */
    fun inspect(
        paths: Collection<String>,
        read: (String) -> ByteArray?,
        expected: Map<String, ByteArray>,
        overlays: Map<String, PackMeta.VersionFormat>
    ): List<Finding> {
        val findings = ArrayList<Finding>()
        fun warn(message: String) = findings.add(Finding(Finding.Level.WARNING, message))
        val pathSet = paths.toHashSet()

        val meta = if ("pack.mcmeta" in pathSet) read("pack.mcmeta")?.let { runCatching { PackMeta.from(it) }.getOrNull() } else null
        if (meta == null) warn("pack.mcmeta is missing or unreadable; Glyph's overlays cannot be checked.")
        else {
            val declared = meta.overlays?.entries.orEmpty().associateBy { it.directory }
            for ((directory, format) in overlays.toSortedMap()) {
                if (!meta.pack.appliesTo(format)) {
                    warn("pack.mcmeta excludes format ${format.major}.${format.minor} required by '$directory'.")
                }
                val entry = declared[directory]
                when {
                    entry == null -> warn("overlay '$directory' is not declared in pack.mcmeta; its shaders are inactive.")
                    !entry.appliesTo(format) -> warn("overlay '$directory' no longer applies to format ${format.major}.${format.minor}.")
                }
            }
        }

        var intact = 0
        for ((path, bytes) in expected.toSortedMap()) {
            when {
                path !in pathSet -> warn("Glyph's shader '$path' is missing.")
                read(path)?.contentEquals(bytes) != true -> warn("Glyph's shader '$path' was replaced by different content.")
                else -> intact++
            }
        }

        val names = expected.keys.mapNotNull { coreShader.matchEntire(it)?.groupValues?.get(2) }.toSet()
        for (path in pathSet.sorted()) {
            if (path in expected) continue
            val match = coreShader.matchEntire(path) ?: continue
            if (match.groupValues[2] !in names) continue
            val overlay = match.groupValues[1]
            if (overlay.isEmpty()) findings += Finding(Finding.Level.INFO,
                "foreign core shader '$path' at the pack root; Glyph's overlays take precedence where they apply.")
            else warn("foreign core shader '$path' in overlay '$overlay' may take precedence over Glyph's, depending on overlay order.")
        }
        findings.add(0, Finding(Finding.Level.INFO, "$intact of ${expected.size} composed shader file(s) intact."))
        return findings
    }

    /** Glyph's overlays and their stable client formats. The 26.3 client uses 97.1 even though its overlay starts at 97.0. */
    fun glyphOverlays(): Map<String, PackMeta.VersionFormat> =
        PackOverlay.entries.associate {
            it.overlayName to PackMeta.VersionFormat(it.minVersion, if (it == PackOverlay.V26_3) 1 else 0)
        }

    /**
     * Inspects a ZIP file or a pack folder, opened read-only.
     *
     * @return findings, or a single warning if the pack does not exist or cannot be opened
     */
    fun inspect(pack: File, expected: Map<String, ByteArray>, overlays: Map<String, PackMeta.VersionFormat>): List<Finding> = runCatching {
        when {
            pack.isFile -> ZipFile(pack).use { zip ->
                val paths = zip.entries().asSequence().filterNot { it.isDirectory }.map { it.name }.toList()
                inspect(paths, { name -> zip.getEntry(name)?.let { e -> zip.getInputStream(e).use { it.readAllBytes() } } }, expected, overlays)
            }
            pack.isDirectory -> {
                val paths = pack.walkTopDown().filter { it.isFile }.map { it.relativeTo(pack).invariantSeparatorsPath }.toList()
                inspect(paths, { name -> File(pack, name).takeIf { it.isFile }?.readBytes() }, expected, overlays)
            }
            else -> listOf(Finding(Finding.Level.WARNING, "${pack.path} does not exist."))
        }
    }.getOrElse { listOf(Finding(Finding.Level.WARNING, "unable to read ${pack.path}: ${it.message ?: it.javaClass.name}")) }
}
