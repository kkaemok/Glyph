package online.libang.glyph.shader.compose

import kr.toxicity.hud.api.manager.ShaderManager.ShaderType
import online.libang.glyph.api.shader.*
import online.libang.glyph.shader.compose.Fixtures.extension
import kotlin.test.*

class ShaderComposerTest {
    private val template = listOf(
        "#version 330",
        "#CreateConstant",
        "#GlyphDeclarations",
        "#GenerateOtherDefinedMethod",
        "void main() {",
        "    #GlyphVertexBegin",
        "    vec3 pos = Position; // keep this comment",
        "//HideExp    vertexColor = vec4(0);",
        "    #GenerateOtherMainMethod",
        "    gl_Position = vec4(pos, 1.0);",
        "    #GlyphVertexEnd",
        "}",
    )
    private val fragment = listOf("#version 330", "#GlyphDeclarations", "#GenerateOtherDefinedMethod", "void main() {",
        "    vec4 color = vertexColor;", "    #GlyphFragmentShade", "    #GenerateOtherMainMethod",
        "    #GlyphFragmentFog", "    fragColor = apply_fog(color);", "}")

    private fun plan(vararg extensions: ShaderExtension, client: ShaderClient = ShaderClient.V26_3) =
        ShaderPlanner.plan(ShaderExtensionRegistry.order(extensions.toList()), ShaderProfile.of(client))

    private fun compose(plan: ShaderPlan, legacy: Map<String, List<String>> = emptyMap(), uncomment: Set<String> = emptySet(),
                        type: ShaderType = ShaderType.TEXT_VERTEX) =
        ShaderComposer.compose(if (type == ShaderType.TEXT_VERTEX) template else fragment, type, plan,
            mapOf("CreateConstant" to { listOf("#define HEIGHT_BIT 12") }), { (emptyTags + legacy)[it] }, uncomment)

    // ShaderManagerImpl always registers EMPTY_SUPPLIER, so both legacy tags exist (and vanish) by default.
    private val emptyTags = mapOf("GenerateOtherDefinedMethod" to emptyList<String>(), "GenerateOtherMainMethod" to emptyList())

    @Test fun `without extensions template lines are kept verbatim and anchors vanish`() {
        val text = compose(plan()).text.lines()
        assertEquals(listOf("#version 330", "#define HEIGHT_BIT 12", "void main() {", "    vec3 pos = Position; // keep this comment",
            "//HideExp    vertexColor = vec4(0);", "    gl_Position = vec4(pos, 1.0);", "}", ""), text)
    }

    @Test fun `HideExp markers are still uncommented on request`() {
        assertContains(compose(plan(), uncomment = setOf("HideExp")).text, "\n    vertexColor = vec4(0);\n")
    }

    @Test fun `legacy snippets are inserted verbatim with whitespace and comments intact`() {
        val snippet = listOf("float  tcSpaced(float  x) {  return x;  }", "// a comment line", "", "#ifdef VULKAN", "#endif")
        val shader = compose(plan(client = ShaderClient.V26_1), mapOf("GenerateOtherDefinedMethod" to snippet))
        assertContains(shader.text, snippet.joinToString("\n"))
        assertEquals(LineOrigin("legacy:GenerateOtherDefinedMethod", 1), shader.explain(shader.text.lines().indexOf(snippet[0]) + 1))
    }

    @Test fun `on 26_3 named line directives attribute legacy and inline code and restore numbering`() {
        val ext = extension { stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.inline("float txValue;")) }
        val shader = compose(plan(ext), mapOf("GenerateOtherDefinedMethod" to listOf("float tcA;")))
        val lines = shader.text.lines()
        val declaration = lines.indexOf("float txValue;")
        assertEquals("#line 1 \"test:ext/vertex_declarations\"", lines[declaration - 1])
        val restore = lines[declaration + 1]
        assertEquals("#line ${declaration + 3} \"minecraft:core/text\"", restore)
        assertEquals("#line 1 \"legacy:GenerateOtherDefinedMethod\"", lines[lines.indexOf("float tcA;") - 1])
        assertEquals(LineOrigin("test:ext/vertex_declarations", 1), shader.explain(declaration + 1))
        assertEquals(LineOrigin("template:text.vsh", 5), shader.explain(lines.indexOf("void main() {") + 1))
    }

    @Test fun `legacy clients use moj_import, name-bound varyings and no line directives`() {
        val ext = extension {
            requires(ShaderRequirement.VERTEX_GLOBALS, ShaderRequirement.VERTEX_SAMPLER0, ShaderRequirement.FRAGMENT_GLOBALS)
            varying(ShaderVarying("txUv", GlslType.VEC2, Interpolation.SMOOTH, ShaderVarying.AUTO))
            stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.include("test:defs.glsl"))
        }
        val vertex = compose(plan(ext, client = ShaderClient.V26_2)).text
        assertFalse("#line" in vertex)
        assertFalse("layout(location" in vertex)
        assertFalse("globals.glsl" in vertex, "the legacy vertex template already has Globals")
        assertFalse("uniform sampler2D Sampler0" in vertex, "the legacy vertex template already has Sampler0")
        assertContains(vertex, "#moj_import <test:defs.glsl>")
        assertContains(vertex, "flat out int glyphOwner;")
        assertContains(vertex, "out vec2 txUv;")
        val fragment = compose(plan(ext, client = ShaderClient.V26_2), type = ShaderType.TEXT_FRAGMENT).text
        assertContains(fragment, "#moj_import <minecraft:globals.glsl>")
        assertContains(fragment, "flat in int glyphOwner;")
    }

    @Test fun `requirements are guarded by the requesting extensions' variants only`() {
        val world = extension("a:a", "aa") { variants(TextVariant.WORLD); requires(ShaderRequirement.VERTEX_GLOBALS, ShaderRequirement.VERTEX_SAMPLER0) }
        val gui = extension("b:b", "bb") { variants(TextVariant.GUI) }
        val lines = compose(plan(world, gui)).text.lines()
        val include = lines.indexOf("#include <minecraft:globals.glsl>")
        assertEquals("#if ${TextVariant.WORLD.condition()}", lines[include - 1])
        assertEquals(1, lines.count { "globals.glsl" in it })
        val sampler = lines.indexOf("uniform sampler2D Sampler0;")
        assertEquals(listOf("#if ${TextVariant.WORLD.condition()}", "#ifndef DW_SAMPLER0_DECLARED", "#define DW_SAMPLER0_DECLARED"),
            lines.subList(sampler - 3, sampler))
    }

    @Test fun `claims transforms fog and shading are dispatched by owner in order`() {
        val first = extension("a:a", "aa") { variants(TextVariant.WORLD); fog(FogPolicy.EXEMPT_CLAIMED)
            stage(ShaderStage.FRAGMENT_SHADE, ShaderSource.inline("    return color * 0.5;")) }
        val second = extension("b:b", "bb")
        val p = plan(first, second)
        val vertex = compose(p).text
        val begin = vertex.indexOf("    glyphOwner = 0;")
        val claim1 = vertex.indexOf("if (glyphOwner == 0 && glyph_claim_1()) glyphOwner = 1;")
        val claim2 = vertex.indexOf("if (glyphOwner == 0 && glyph_claim_2()) glyphOwner = 2;")
        val transform = vertex.indexOf("if (glyphOwner == 1) glyph_transform_1(pos);")
        val position = vertex.indexOf("    gl_Position = vec4(pos, 1.0);")
        assertTrue(begin in 0 until position && position < claim1 && claim1 < claim2 && claim2 < transform, vertex)
        // Fog exemption no longer rewrites the vertex fog distances.
        assertFalse("VertexDistance" in vertex)
        assertContains(vertex, "layout(location = 15) flat out int glyphOwner;")
        val shade = compose(p, type = ShaderType.TEXT_FRAGMENT).text
        assertContains(shade, "layout(location = 15) flat in int glyphOwner;")
        assertContains(shade, "vec4 glyph_shade_1(vec4 color) {")
        val skip = shade.indexOf("    if (glyphOwner == 1) return color;")
        assertTrue(shade.indexOf("if (glyphOwner == 1) color = glyph_shade_1(color);") < skip, shade)
        assertTrue(skip < shade.indexOf("    fragColor = apply_fog(color);"), shade)
        assertEquals("#if ${TextVariant.WORLD.condition()}", shade.lines()[shade.lines().indexOf("    if (glyphOwner == 1) return color;") - 1])
        assertFalse("glyphOwner == 2) return" in shade)
        assertFalse("glyph_shade_2" in shade)
        // 26.1/26.2 apply fog in main, so the exempt fragment writes its colour and returns there.
        val legacy = compose(plan(first, second, client = ShaderClient.V26_2), type = ShaderType.TEXT_FRAGMENT).text
        assertContains(legacy, "    if (glyphOwner == 1) { fragColor = color; return; }")
    }

    @Test fun `missing anchors are detected per stage`() {
        assertEquals(setOf(ShaderComposer.VERTEX_END), ShaderComposer.missingAnchors(ShaderType.TEXT_VERTEX, template.filterNot { "GlyphVertexEnd" in it }))
        assertTrue(ShaderComposer.missingAnchors(ShaderType.TEXT_FRAGMENT, fragment).isEmpty())
    }

    @Test fun `composition is deterministic`() {
        val p = plan(extension("b:b", "bb"), extension("a:a", "aa"))
        assertEquals(compose(p).text, compose(plan(extension("a:a", "aa"), extension("b:b", "bb"))).text)
    }
}
