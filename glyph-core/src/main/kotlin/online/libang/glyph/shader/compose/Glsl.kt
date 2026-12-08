package online.libang.glyph.shader.compose

/** Read-only GLSL text helpers. Nothing here rewrites source; it only finds facts used for planning and checks. */
internal object Glsl {
    /** Members of 26.x `Globals`, plus Glyph's `uiScreen`, which only exists when static scaling is compiled in. */
    val GLOBALS_MEMBERS = setOf("CameraBlockPos", "GlintAlpha", "CameraOffset", "GameTime", "ScreenSize", "MenuBlurRadius", "UseRgss")
    val GLYPH_FEATURE_LOCALS = setOf("uiScreen")

    private val includeLine = Regex("""^\s*#\s*(?:include|moj_import)\s*[<"]([^>"]+)[>"]""")
    private val globalsBlock = Regex("""\buniform\s+Globals\b""")
    private val identifier = Regex("""\b[A-Za-z_][A-Za-z0-9_]*\b""")
    private val location = Regex("""layout\s*\(\s*location\s*=\s*(\d+)\s*\)\s*(?:(?:flat|smooth|noperspective|centroid)\s+)*(?:in|out)\b""")
    private val define = Regex("""^\s*#\s*define\s+([A-Za-z_][A-Za-z0-9_]*)""")

    /** Removes comments while keeping line structure, so results map back to source lines. */
    fun stripComments(lines: List<String>): List<String> {
        var block = false
        return lines.map { line ->
            val out = StringBuilder()
            var i = 0
            while (i < line.length) {
                if (block) {
                    val end = line.indexOf("*/", i)
                    if (end < 0) { i = line.length } else { block = false; i = end + 2 }
                    continue
                }
                if (line.startsWith("//", i)) break
                if (line.startsWith("/*", i)) { block = true; i += 2; out.append(' '); continue }
                out.append(line[i++])
            }
            out.toString()
        }
    }

    fun includes(lines: List<String>): List<String> = stripComments(lines).mapNotNull { includeLine.find(it)?.groupValues?.get(1) }

    fun identifiers(lines: List<String>): Set<String> = stripComments(lines).flatMapTo(HashSet()) { line ->
        identifier.findAll(line).map { it.value }.asIterable()
    }

    fun declaresGlobals(lines: List<String>): Boolean = stripComments(lines).any { globalsBlock.containsMatchIn(it) }

    fun interfaceLocations(lines: List<String>): Set<Int> = stripComments(lines).flatMapTo(HashSet()) { line ->
        location.findAll(line).map { it.groupValues[1].toInt() }.asIterable()
    }

    /**
     * Names declared at file scope: functions, global variables and macros. A heuristic statement scan (no full
     * parser): good enough to detect two contributors defining the same symbol, which would fail compilation.
     */
    fun fileScopeSymbols(lines: List<String>): Set<String> {
        val result = HashSet<String>()
        var depth = 0
        val statement = StringBuilder()
        for (line in stripComments(lines)) {
            define.find(line)?.let { result += it.groupValues[1]; return@let }
            if (line.trimStart().startsWith("#")) continue
            for (c in line) {
                when (c) {
                    '{' -> { if (depth == 0) declared(statement)?.let(result::add); statement.clear(); depth++ }
                    '}' -> { depth = (depth - 1).coerceAtLeast(0); statement.clear() }
                    ';' -> { if (depth == 0) declaredVariables(statement).let(result::addAll); statement.clear() }
                    else -> if (depth == 0) statement.append(c)
                }
            }
            if (depth == 0) statement.append(' ')
        }
        return result
    }

    private val keywords = setOf("const", "uniform", "in", "out", "flat", "smooth", "noperspective", "layout", "struct",
        "highp", "mediump", "lowp", "precision", "invariant", "centroid", "if", "for", "while", "return")

    private fun declared(statement: CharSequence): String? {
        val text = statement.toString().substringBefore('(').trim()
        if (text.isEmpty() || !statement.contains('(')) {
            // `struct Name {` declares a type name.
            val tokens = identifier.findAll(text).map { it.value }.toList()
            return if (tokens.size >= 2 && tokens[tokens.size - 2] == "struct") tokens.last() else null
        }
        val tokens = identifier.findAll(text).map { it.value }.toList()
        return tokens.lastOrNull()?.takeIf { tokens.size >= 2 && it !in keywords }
    }

    private fun splitTopLevel(text: String): List<String> {
        val parts = ArrayList<String>()
        var depth = 0
        var start = 0
        text.forEachIndexed { index, c ->
            when (c) {
                '(', '[' -> depth++
                ')', ']' -> depth--
                ',' -> if (depth == 0) { parts += text.substring(start, index); start = index + 1 }
            }
        }
        parts += text.substring(start)
        return parts
    }

    private fun declaredVariables(statement: CharSequence): List<String> {
        val text = statement.toString().replace(Regex("""layout\s*\([^)]*\)"""), " ").trim()
        if (text.isEmpty() || text.startsWith("precision")) return emptyList()
        // Function prototypes: `float f(int a);`
        if (Regex("""^[^=]*\w\s*\(""").containsMatchIn(text) && !text.contains('=')) {
            return listOfNotNull(declared(text))
        }
        return splitTopLevel(text).mapIndexedNotNull { index, part ->
            val head = part.substringBefore('=').substringBefore('[').trim()
            val tokens = identifier.findAll(head).map { it.value }.toList()
            when {
                tokens.isEmpty() -> null
                index == 0 && tokens.size < 2 -> null
                tokens.last() in keywords -> null
                else -> tokens.last()
            }
        }
    }
}

/** Resolves `namespace:path` include ids to every candidate text visible to Glyph (base pack and overlays). */
fun interface ShaderIncludeSource {
    /** @return all candidate texts, or `null` when the include cannot be found */
    fun read(id: String): List<List<String>>?

    companion object {
        val NONE = ShaderIncludeSource { null }
    }
}

/** What Glyph can learn about legacy `addTagSupplier` snippets without changing them. */
data class LegacyAnalysis(
    val present: Boolean,
    val referencesGlobals: Boolean,
    val declaresGlobals: Boolean,
    val unresolved: Set<String>,
    val locations: Set<Int>,
    val symbols: Set<String>,
) {
    /** The old FULL environment is kept unless the snippet visibly brings its own Globals declaration. */
    val needsFullEnvironment: Boolean get() = present && (unresolved.isNotEmpty() || (referencesGlobals && !declaresGlobals))

    companion object {
        val EMPTY = LegacyAnalysis(false, false, false, emptySet(), emptySet(), emptySet())

        fun of(lines: List<String>, includes: ShaderIncludeSource): LegacyAnalysis {
            val present = lines.any { it.isNotBlank() && !it.trimStart().startsWith("//") }
            if (!present) return EMPTY
            val texts = ArrayList<List<String>>()
            val unresolved = LinkedHashSet<String>()
            var declares = false
            val visited = HashSet<String>()
            fun visit(text: List<String>) {
                texts += text
                for (id in Glsl.includes(text)) {
                    val normalized = if (':' in id) id else "minecraft:$id"
                    if (!visited.add(normalized)) continue
                    if (normalized == "minecraft:globals.glsl") { declares = true; continue }
                    if (normalized.startsWith("minecraft:")) continue
                    val candidates = includes.read(normalized)
                    if (candidates == null) unresolved += normalized else candidates.forEach(::visit)
                }
            }
            visit(lines)
            val identifiers = texts.flatMapTo(HashSet()) { Glsl.identifiers(it) }
            return LegacyAnalysis(
                present = true,
                referencesGlobals = identifiers.any { it in Glsl.GLOBALS_MEMBERS || it in Glsl.GLYPH_FEATURE_LOCALS },
                declaresGlobals = declares || texts.any(Glsl::declaresGlobals),
                unresolved = unresolved,
                locations = texts.flatMapTo(HashSet()) { Glsl.interfaceLocations(it) },
                symbols = texts.flatMapTo(HashSet()) { Glsl.fileScopeSymbols(it) },
            )
        }
    }
}
