package online.libang.glyph.shader.compose

import net.kyori.adventure.key.Key
import online.libang.glyph.api.shader.GlyphShaders
import online.libang.glyph.api.shader.ShaderExtension
import online.libang.glyph.api.shader.ShaderExtensionHandle
import java.util.*

/** A diagnostic about one extension (or the composition as a whole when [extension] is null). */
data class ShaderDiagnostic(val level: Level, val extension: Key?, val message: String) {
    enum class Level { INFO, WARNING, ERROR }

    override fun toString() = "[${level.name.lowercase()}] ${extension?.asString()?.let { "$it: " } ?: ""}$message"
}

/** Registered extensions in composition order, plus those excluded by ordering cycles. */
data class OrderedExtensions(val extensions: List<ShaderExtension>, val diagnostics: List<ShaderDiagnostic>)

/**
 * Thread-safe registry. Pairwise conflicts are rejected at registration so the caller learns immediately; the
 * planner re-checks what can only be known at build time (legacy snippets, resolvable includes, budgets).
 */
class ShaderExtensionRegistry : GlyphShaders {
    private val entries = LinkedHashMap<Key, ShaderExtension>()

    override fun register(extension: ShaderExtension): ShaderExtensionHandle {
        synchronized(entries) {
            check(extension.key() !in entries) { "Shader extension ${extension.key().asString()} is already registered" }
            for (other in entries.values) conflict(extension, other)?.let { throw IllegalStateException(it) }
            entries[extension.key()] = extension
        }
        return Handle(extension)
    }

    override fun extensions(): List<ShaderExtension> = ordered().extensions

    override fun extension(key: Key): Optional<ShaderExtension> = synchronized(entries) { Optional.ofNullable(entries[key]) }

    /** Topological order on `after`/`before`, ties broken by key; members of a cycle are excluded. */
    fun ordered(): OrderedExtensions {
        val snapshot = synchronized(entries) { entries.values.toList() }
        return order(snapshot)
    }

    private inner class Handle(private val extension: ShaderExtension) : ShaderExtensionHandle {
        override fun key(): Key = extension.key()
        override fun active(): Boolean = synchronized(entries) { entries[extension.key()] === extension }
        override fun close() {
            synchronized(entries) { if (entries[extension.key()] === extension) entries.remove(extension.key()) }
        }
    }

    companion object {
        private fun intersects(a: ShaderExtension, b: ShaderExtension) =
            a.clients().any(b.clients()::contains) && a.variants().any(b.variants()::contains)

        /** @return a description of the conflict between two extensions, or null */
        fun conflict(a: ShaderExtension, b: ShaderExtension): String? {
            val names = "${a.key().asString()} and ${b.key().asString()}"
            if (a.key().namespace() != b.key().namespace()) {
                for (p in a.symbolPrefixes()) for (q in b.symbolPrefixes()) {
                    val x = p.lowercase(); val y = q.lowercase()
                    if (x.startsWith(y) || y.startsWith(x)) return "$names claim overlapping symbol prefixes '$p' and '$q'"
                }
            }
            // Locations and varying names are allocated per client, across all variants (conservative, simple).
            if (a.clients().any(b.clients()::contains)) for (v in a.varyings()) for (w in b.varyings()) {
                if (!v.automatic() && v.location() == w.location())
                    return "$names both pin varying location ${v.location()} (${v.name()}, ${w.name()})"
                if (v.name() == w.name()) return "$names both declare varying ${v.name()}"
            }
            if (!intersects(a, b)) return null
            for (m in a.markers()) for (n in b.markers()) {
                if (m.overlaps(n)) return "$names reserve overlapping markers: $m / $n"
            }
            return null
        }

        fun order(extensions: List<ShaderExtension>): OrderedExtensions {
            val byKey = extensions.associateBy { it.key() }
            val successors = HashMap<Key, MutableSet<Key>>()
            val indegree = HashMap<Key, Int>()
            extensions.forEach { indegree[it.key()] = 0 }
            fun edge(from: Key, to: Key) {
                if (from !in byKey || to !in byKey) return
                if (successors.getOrPut(from) { HashSet() }.add(to)) indegree[to] = indegree.getValue(to) + 1
            }
            for (e in extensions) {
                e.after().forEach { edge(it, e.key()) }
                e.before().forEach { edge(e.key(), it) }
            }
            val ready = PriorityQueue<Key>(compareBy { it.asString() })
            indegree.filterValues { it == 0 }.keys.forEach(ready::add)
            val result = ArrayList<ShaderExtension>()
            while (ready.isNotEmpty()) {
                val key = ready.poll()
                result += byKey.getValue(key)
                successors[key]?.forEach { next ->
                    indegree[next] = indegree.getValue(next) - 1
                    if (indegree.getValue(next) == 0) ready += next
                }
            }
            val diagnostics = extensions.filter { it !in result }.sortedBy { it.key().asString() }.map {
                ShaderDiagnostic(ShaderDiagnostic.Level.ERROR, it.key(), "excluded: its after/before constraints form a cycle")
            }
            return OrderedExtensions(result, diagnostics)
        }
    }
}
