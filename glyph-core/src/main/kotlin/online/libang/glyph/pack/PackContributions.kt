package online.libang.glyph.pack

import net.kyori.adventure.key.Key
import online.libang.glyph.api.pack.*
import java.util.*

/** A diagnostic about one contribution, or about the contribution step as a whole when [owner] is null. */
data class PackDiagnostic(val level: Level, val owner: Key?, val message: String) {
    enum class Level { INFO, WARNING, ERROR }

    override fun toString() = "[${level.name.lowercase()}] ${owner?.asString()?.let { "$it: " } ?: ""}$message"
}

/** One file a contribution added in a build. */
class ContributedFile(val owner: Key, val path: String, val bytes: ByteArray, val policy: PackPolicy) {
    val origin get() = "contribution ${owner.asString()}"
}

/** Files and overlays the accepted contributions produced in one build. */
class CollectedContributions(
    val files: List<ContributedFile>,
    val overlays: List<PackMeta.OverlayEntry>,
    val diagnostics: List<PackDiagnostic>,
    /** Every contribution the build considered, in collection order. */
    val contributions: List<PackContribution> = emptyList(),
    /** Keys of contributions skipped as a whole. */
    val skipped: Set<Key> = emptySet(),
) {
    companion object {
        val EMPTY = CollectedContributions(emptyList(), emptyList(), emptyList())
    }
}

/**
 * Thread-safe registry. Pairwise ownership overlaps are rejected at registration, so the caller learns immediately;
 * the build re-checks what is only known then (the configured Glyph namespace, overlays of merged folders).
 */
class PackContributionRegistry : GlyphPacks {
    private val entries = TreeMap<Key, PackContribution>(KEY_ORDER)
    private val staged = IdentityHashMap<PackContribution, PackContributionResult>()
    private val published = IdentityHashMap<PackContribution, PackContributionResult>()

    /** Records what the build in progress did with each contribution; visible once the build completed. */
    fun stage(collected: CollectedContributions) {
        val results = IdentityHashMap<PackContribution, PackContributionResult>()
        for (contribution in collected.contributions) {
            val key = contribution.key()
            val files = collected.files.count { it.owner == key }
            val messages = collected.diagnostics.filter { it.owner == key }.map { it.message }
            results[contribution] = PackContributionResult(key !in collected.skipped, files, messages)
        }
        synchronized(entries) { staged.clear(); staged.putAll(results) }
    }

    fun publish() = synchronized(entries) {
        published.keys.retainAll(entries.values.toSet())
        published.putAll(staged.filterKeys { entries[it.key()] === it })
        staged.clear()
    }

    fun discard() = synchronized(entries) { staged.clear() }

    override fun register(contribution: PackContribution): PackContributionHandle {
        synchronized(entries) {
            check(contribution.key() !in entries) { "Pack contribution ${contribution.key().asString()} is already registered" }
            for (other in entries.values) conflict(contribution, other)?.let { throw IllegalStateException(it) }
            entries[contribution.key()] = contribution
        }
        return Handle(contribution)
    }

    override fun contributions(): List<PackContribution> = synchronized(entries) { entries.values.toList() }

    override fun contribution(key: Key): Optional<PackContribution> = synchronized(entries) { Optional.ofNullable(entries[key]) }

    private inner class Handle(private val contribution: PackContribution) : PackContributionHandle {
        override fun key(): Key = contribution.key()
        override fun active(): Boolean = synchronized(entries) { entries[contribution.key()] === contribution }
        override fun lastBuild(): Optional<PackContributionResult> = synchronized(entries) { Optional.ofNullable(published[contribution]) }
        override fun close() {
            synchronized(entries) {
                if (entries[contribution.key()] === contribution) entries.remove(contribution.key())
                published.remove(contribution)
            }
        }
    }

    companion object {
        val KEY_ORDER: Comparator<Key> = Comparator.comparing(Key::asString)
        private val assetPath = Regex("(?:[^/]+/)?assets/([^/]+)/.+")

        /** @return a description of the ownership overlap between two contributions, or null */
        fun conflict(a: PackContribution, b: PackContribution): String? {
            val names = "${a.key().asString()} and ${b.key().asString()}"
            a.namespaces().firstOrNull(b.namespaces()::contains)?.let { return "$names both own namespace '$it'" }
            val bDirectories = b.overlays().map { it.directory() }.toSet()
            a.overlays().firstOrNull { it.directory() in bDirectories }?.let { return "$names both own overlay '${it.directory()}'" }
            a.claims().firstOrNull(b::owns)?.let { return "$names both own '$it'" }
            b.claims().firstOrNull(a::owns)?.let { return "$names both own '$it'" }
            return null
        }

        /**
         * Runs every contributor once, in key order, and checks each file against its ownership. A contribution whose
         * contributor throws, writes outside what it owns, or declares an overlay that clashes with an existing one is
         * skipped as a whole, so a build never ships half of one.
         *
         * @param glyphNamespace the server's configured Glyph namespace, reserved in addition to the default
         * @param existingOverlays overlays already in the generated metadata (Glyph's and merged folders')
         */
        fun collect(
            contributions: List<PackContribution>,
            glyphNamespace: String,
            existingOverlays: List<PackMeta.OverlayEntry>
        ): CollectedContributions {
            val files = ArrayList<ContributedFile>()
            val overlays = ArrayList<PackMeta.OverlayEntry>()
            val diagnostics = ArrayList<PackDiagnostic>()
            val skipped = HashSet<Key>()
            val knownOverlays = existingOverlays.associateByTo(HashMap()) { it.directory }
            val sorted = contributions.sortedWith(Comparator.comparing(PackContribution::key, KEY_ORDER))
            for (contribution in sorted) {
                val key = contribution.key()
                fun skip(reason: String) {
                    skipped += key
                    diagnostics.add(PackDiagnostic(PackDiagnostic.Level.ERROR, key, "skipped for this build: $reason"))
                }
                if (glyphNamespace in contribution.namespaces()) {
                    skip("namespace '$glyphNamespace' is Glyph's configured namespace")
                    continue
                }
                val entries = contribution.overlays().map { it.toMeta() }
                val clash = entries.firstOrNull { entry ->
                    knownOverlays[entry.directory]?.let { it.minFormat != entry.minFormat || it.maxFormat != entry.maxFormat } == true
                }
                if (clash != null) {
                    skip("overlay '${clash.directory}' is already declared with a different format range")
                    continue
                }
                val sink = Sink(contribution, glyphNamespace)
                val failure = runCatching { contribution.contributor().contribute(sink) }.exceptionOrNull()
                if (failure != null) {
                    skip(failure.message ?: failure.javaClass.name)
                    continue
                }
                for (entry in entries) if (knownOverlays.putIfAbsent(entry.directory, entry) == null) overlays += entry
                files += sink.files.values
                diagnostics += PackDiagnostic(PackDiagnostic.Level.INFO, key,
                    "${sink.files.size} file(s), ${entries.size} overlay(s)")
            }
            return CollectedContributions(files, overlays, diagnostics, sorted, skipped)
        }

        private fun PackOverlayEntry.toMeta() = PackMeta.OverlayEntry(
            PackMeta.VersionRange(min().major(), max().major()),
            directory(),
            PackMeta.VersionFormat(min().major(), min().minor()),
            PackMeta.VersionFormat(max().major(), max().minor())
        )
    }

    private class Sink(private val contribution: PackContribution, private val glyphNamespace: String) : PackSink {
        val files = LinkedHashMap<String, ContributedFile>()

        override fun add(path: String, bytes: ByteArray, policy: PackPolicy) {
            PackContribution.validatePath(path)
            CompiledPack.validatePath(path)
            require(assetPath.matchEntire(path)?.groupValues?.get(1) != glyphNamespace) { "'$path' is in Glyph's namespace" }
            require(contribution.owns(path)) { "'$path' is not owned by ${contribution.key().asString()}" }
            require(path !in files) { "'$path' was added twice" }
            files[path] = ContributedFile(contribution.key(), path, bytes.copyOf(), policy)
        }
    }
}
