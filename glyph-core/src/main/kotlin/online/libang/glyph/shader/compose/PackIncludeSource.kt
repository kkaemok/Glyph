package online.libang.glyph.shader.compose

import java.io.File
import java.util.zip.ZipFile

/**
 * Read-only view of shader includes in packs Glyph merges (`merge-other-folders`). Every base and overlay
 * candidate of an include is returned, so analysis covers what any client generation could load.
 */
class PackIncludeSource(roots: List<File>) : ShaderIncludeSource {
    private val index: Map<String, List<List<String>>> = buildMap<String, MutableList<List<String>>> {
        fun add(path: String, text: () -> String) {
            val id = includeId(path) ?: return
            getOrPut(id) { ArrayList() } += text().lines()
        }
        for (root in roots) runCatching {
            when {
                root.isDirectory -> root.walkTopDown().filter { it.isFile && it.extension == "glsl" }.forEach { file ->
                    add(file.relativeTo(root).invariantSeparatorsPath) { file.readText() }
                }
                root.isFile && root.extension == "zip" -> ZipFile(root).use { zip ->
                    zip.entries().asSequence().filter { !it.isDirectory && it.name.endsWith(".glsl") }.forEach { entry ->
                        add(entry.name) { zip.getInputStream(entry).use { it.readAllBytes().toString(Charsets.UTF_8) } }
                    }
                }
            }
        }
    }

    override fun read(id: String): List<List<String>>? = index[id]

    companion object {
        /** Includes among in-memory pack files (path to bytes), such as plugin contributions or Glyph's own files. */
        fun ofFiles(files: Iterable<Pair<String, () -> ByteArray>>): ShaderIncludeSource {
            val index = HashMap<String, MutableList<List<String>>>()
            for ((path, bytes) in files) {
                if (!path.endsWith(".glsl")) continue
                val id = includeId(path) ?: continue
                index.getOrPut(id) { ArrayList() } += bytes().toString(Charsets.UTF_8).lines()
            }
            return ShaderIncludeSource { index[it] }
        }

        /** Every candidate any of [sources] has for an include, or null when none has it. */
        fun combine(vararg sources: ShaderIncludeSource) = ShaderIncludeSource { id ->
            val found = sources.mapNotNull { it.read(id) }
            if (found.isEmpty()) null else found.flatten()
        }

        private val includePath = Regex("""^(?:[^/]+/)?assets/([^/]+)/shaders/include/(.+\.glsl)$""")

        /** `assets/ns/shaders/include/p.glsl` or `<overlay>/assets/...` to `ns:p.glsl`. */
        fun includeId(path: String): String? = includePath.matchEntire(path)?.let { "${it.groupValues[1]}:${it.groupValues[2]}" }
    }
}
