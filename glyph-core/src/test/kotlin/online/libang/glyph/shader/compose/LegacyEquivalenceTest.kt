package online.libang.glyph.shader.compose

import kr.toxicity.hud.api.manager.ShaderManager.ShaderType
import online.libang.glyph.api.shader.ShaderClient
import java.util.regex.Pattern
import kotlin.test.*

/**
 * The 2.0 composer keeps line structure and copies legacy snippets verbatim; Glyph 1.x joined lines and deleted
 * double spaces. Without structured extensions the token streams must be identical, so legacy consumers and the
 * GL-compiled 26.1/26.2 overlays see exactly the same program.
 */
class LegacyEquivalenceTest {
    private val tagPattern = Pattern.compile("#(?<name>[a-zA-Z]+)")
    private val builtins: Map<String, () -> List<String>> = mapOf(
        "CreateConstant" to { listOf("#define HEIGHT_BIT 12", "#define LAYOUT_COUNT 1", "#define GLYPH_SHADER_PROPERTIES 7") },
        "CreateLayout" to { listOf("case 1:", "    property = 3;", "    pos.x = (pos.x - (0)) * 2.0 + (0);", "    break;") },
    )

    /** ShaderManagerImpl.loadShaders' line assembly as of 00c532f, unchanged. */
    private fun glyph1(args: List<String>, tag: (String) -> List<String>?, replaceSet: Set<String>): String = buildString {
        args.forEach write@ { string ->
            var s = string
            if (s.startsWith("//")) {
                val get = s.substringBefore(' ')
                if (replaceSet.contains(get.substring(2))) s = s.substring(get.length)
            }
            if (s.isEmpty()) return@write
            val tagMatcher = tagPattern.matcher(s)
            if (tagMatcher.find()) {
                val group = tagMatcher.group("name")
                (builtins[group]?.invoke() ?: tag(group))?.let {
                    it.forEach apply@ { methodString ->
                        if (methodString.isEmpty() || methodString.startsWith("//")) return@apply
                        val appendEnter = methodString.first() == '#'
                        if (appendEnter && (isEmpty() || last() != '\n')) append('\n')
                        append(methodString.replace("  ", ""))
                        if (appendEnter) append('\n')
                    }
                    return@write
                }
            }
            var tr = s.trim()
            if (tr.isNotEmpty()) {
                if (isNotEmpty() && tr.first() == '#') {
                    if (last() != '\n') tr = '\n' + tr
                    tr += '\n'
                }
                append(tr.substringBeforeLast("//"))
            }
        }
    }

    /** Preprocessor lines stay whole (their line boundaries matter); everything else is split into tokens. */
    private fun tokens(source: String): List<String> {
        val result = ArrayList<String>()
        val code = StringBuilder()
        fun flush() {
            Regex("""[A-Za-z_][A-Za-z0-9_]*|\d+\.\d*(?:[eE][-+]?\d+)?|\.\d+|\d+|&&|\|\||==|!=|<=|>=|<<|>>|\+=|-=|\*=|/=|\+\+|--|\S""")
                .findAll(code).forEach { result += it.value }
            code.clear()
        }
        for (line in Glsl.stripComments(source.lines())) {
            val trimmed = line.trim()
            if (trimmed.startsWith("#line")) continue
            if (trimmed.startsWith("#")) { flush(); result += trimmed.replace(Regex("\\s+"), " ") } else code.append(line).append('\n')
        }
        flush()
        return result
    }

    private val emptyTags = mapOf("GenerateOtherDefinedMethod" to emptyList<String>(), "GenerateOtherMainMethod" to emptyList())

    private fun assertEquivalent(client: ShaderClient, legacy: Map<String, Map<String, List<String>>>, hideExp: Boolean) {
        val replace = if (hideExp) setOf("HideExp") else emptySet()
        for (type in ShaderType.entries) {
            val template = Fixtures.lines(if (client == ShaderClient.V26_3) "shader/26.3/${type.fileName}" else type.fileName)
            val stage = if (type == ShaderType.TEXT_VERTEX) "vertex" else "fragment"
            val tags = emptyTags + legacy[stage].orEmpty()
            // Glyph 1.x templates had no 2.0 anchors.
            val anchors = (ShaderComposer.requiredAnchors(type) + ShaderComposer.FRAGMENT_FOG).map { "#$it" }
            val old = glyph1(template.filterNot { it.trim() in anchors }, { tags[it] }, replace)
            val plan = ShaderPlan.empty(ShaderProfile.of(client))
            val new = ShaderComposer.compose(template, type, plan, builtins, { tags[it] }, replace).text
            assertEquals(tokens(old), tokens(new), "$client ${type.fileName} legacy=${legacy.keys} hideExp=$hideExp")
        }
    }

    @Test fun `stock templates are token-identical to Glyph 1_x on every client`() {
        for (client in ShaderClient.entries) for (hide in listOf(false, true)) assertEquivalent(client, emptyMap(), hide)
    }

    @Test fun `TunaCan snippets produce the same program as Glyph 1_x`() {
        for (client in ShaderClient.entries) assertEquivalent(client, Fixtures.tunacan, false)
    }

    @Test fun `DongwonMinimap registrations produce the same program as Glyph 1_x`() {
        for (client in ShaderClient.entries) assertEquivalent(client, Fixtures.minimap, true)
    }
}
