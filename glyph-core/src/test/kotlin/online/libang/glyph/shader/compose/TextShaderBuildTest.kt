package online.libang.glyph.shader.compose

import kr.toxicity.hud.api.manager.ShaderManager.ShaderType
import net.kyori.adventure.key.Key
import online.libang.glyph.api.shader.*
import online.libang.glyph.shader.compose.Fixtures.extension
import java.io.File
import kotlin.test.*

/**
 * Real stock templates, composed with the legacy registrations TunaCan and DongwonMinimap make today and with
 * structured extensions. The outputs are also written to build/composed-shaders for the offline ShaderC check
 * (tools/shaders/ReflectVariants.java).
 */
class TextShaderBuildTest {
    private val builtins = setOf("CreateConstant", "CreateLayout")
    private fun templates(client: ShaderClient) = ShaderType.entries.associateWith {
        Fixtures.lines(if (client == ShaderClient.V26_3) "shader/26.3/${it.fileName}" else it.fileName)
    }

    private fun legacyOf(vararg consumers: Map<String, Map<String, List<String>>>): (ShaderType, String) -> List<String>? = { type, tag ->
        val stage = if (type == ShaderType.TEXT_VERTEX) "vertex" else "fragment"
        if (tag == "GenerateOtherDefinedMethod" || tag == "GenerateOtherMainMethod")
            consumers.flatMap { it[stage]?.get(tag).orEmpty() } else null
    }

    private fun build(client: ShaderClient, legacy: (ShaderType, String) -> List<String>?, vararg extensions: ShaderExtension,
                      includes: ShaderIncludeSource = Fixtures.minimapPack, forceFull: Boolean = false) =
        TextShaderBuild.prepare(ShaderProfile.of(client), templates(client), legacy, builtins,
            ShaderExtensionRegistry.order(extensions.toList()), includes, forceFull)

    private fun compose(name: String, client: ShaderClient, build: TextShaderBuild, legacy: (ShaderType, String) -> List<String>?,
                        properties: Int = 0, static: Boolean = false): Map<ShaderType, String> =
        ShaderType.entries.associateWith { type ->
            val full = build.fullEnvironment.getValue(type)
            val constants = mapOf("HEIGHT_BIT" to "12", "MAX_BIT" to "8", "ADD_OFFSET" to "0", "DEFAULT_OFFSET" to "10",
                "LAYOUT_COUNT" to "1", "SHADER_VERSION" to if (client == ShaderClient.V26_3) "4" else "3",
                "GLYPH_SHADER_PROPERTIES" to (if (full) 7 else properties).toString(),
                "GLYPH_STATIC_SCALE" to if (full || static) "1" else "0")
            ShaderComposer.compose(templates(client).getValue(type), type, build.plan, mapOf(
                "CreateConstant" to { constants.map { "#define ${it.key} ${it.value}" } },
                "CreateLayout" to { listOf("case 1:", "    break;") },
            ), { legacy(type, it) }).text.also {
                val out = File("build/composed-shaders/$name/${client.name}").apply { mkdirs() }
                File(out, type.fileName).writeText(it)
            }
        }

    @Test fun `ordinary HUD on 26_3 declares no Globals and has no extension code`() {
        val legacy = legacyOf()
        val build = build(ShaderClient.V26_3, legacy)
        assertEquals(mapOf(ShaderType.TEXT_VERTEX to false, ShaderType.TEXT_FRAGMENT to false), build.fullEnvironment)
        val shaders = compose("ordinary", ShaderClient.V26_3, build, legacy)
        assertFalse("glyphOwner" in shaders.getValue(ShaderType.TEXT_VERTEX))
        assertContains(shaders.getValue(ShaderType.TEXT_VERTEX), "#define GLYPH_SHADER_PROPERTIES 0")
        // Glyph's own guarded include is the only Globals reference.
        assertEquals(1, shaders.getValue(ShaderType.TEXT_VERTEX).lines().count { "globals.glsl" in it })
    }

    @Test fun `TunaCan legacy snippets keep working unchanged and no longer force FULL on 26_3`() {
        val legacy = legacyOf(Fixtures.tunacan)
        val build = build(ShaderClient.V26_3, legacy)
        val vertex = build.legacy.getValue(ShaderType.TEXT_VERTEX)
        val fragment = build.legacy.getValue(ShaderType.TEXT_FRAGMENT)
        assertTrue(vertex.present && !vertex.referencesGlobals && !vertex.needsFullEnvironment)
        assertTrue(fragment.referencesGlobals && fragment.declaresGlobals && !fragment.needsFullEnvironment)
        assertEquals(setOf(10, 11, 12, 13), vertex.locations)
        assertFalse(build.fullEnvironment.getValue(ShaderType.TEXT_VERTEX))
        val shaders = compose("tunacan", ShaderClient.V26_3, build, legacy)
        for (type in ShaderType.entries) {
            val stage = if (type == ShaderType.TEXT_VERTEX) "vertex" else "fragment"
            for (lines in Fixtures.tunacan.getValue(stage).values)
                assertContains(shaders.getValue(type), lines.joinToString("\n"), message = "$stage snippet must be inserted verbatim")
        }
        // 26.1/26.2 keep the pre-2.0 behaviour exactly: any legacy snippet selects FULL.
        val legacyClient = build(ShaderClient.V26_2, legacy)
        assertTrue(legacyClient.fullEnvironment.getValue(ShaderType.TEXT_VERTEX))
        compose("tunacan", ShaderClient.V26_2, legacyClient, legacy)
    }

    @Test fun `DongwonMinimap legacy includes are analysed through the merged pack`() {
        val legacy = legacyOf(Fixtures.minimap)
        val build = build(ShaderClient.V26_3, legacy)
        val vertex = build.legacy.getValue(ShaderType.TEXT_VERTEX)
        assertTrue(vertex.unresolved.isEmpty(), "unresolved: ${vertex.unresolved}")
        assertTrue(vertex.referencesGlobals && vertex.declaresGlobals)
        assertFalse(build.fullEnvironment.getValue(ShaderType.TEXT_VERTEX))
        assertTrue((4..8).all { it in vertex.locations }, "minimap varyings: ${vertex.locations}")
        compose("minimap", ShaderClient.V26_3, build, legacy)
        compose("tunacan-minimap", ShaderClient.V26_3, build(ShaderClient.V26_3, legacyOf(Fixtures.tunacan, Fixtures.minimap)),
            legacyOf(Fixtures.tunacan, Fixtures.minimap))
    }

    @Test fun `DongwonMinimap's structured extension composes with TunaCan's legacy snippets`() {
        val legacy = legacyOf(Fixtures.tunacan)
        val build = build(ShaderClient.V26_3, legacy, Fixtures.minimapExtension, includes = Fixtures.minimapStructuredPack)
        assertEquals(emptyList(), build.plan.diagnostics.filter { it.level != ShaderDiagnostic.Level.INFO }, "diagnostics")
        val planned = build.plan.extensions.single()
        assertEquals(listOf(4, 5, 6, 7, 8), planned.varyings.map { it.location })
        assertEquals(15, build.plan.ownerLocation, "TunaCan keeps 10-13, glyphOwner takes the highest free location")
        assertEquals(mapOf(ShaderType.TEXT_VERTEX to false, ShaderType.TEXT_FRAGMENT to false), build.fullEnvironment)
        val shaders = compose("tunacan-minimap-structured", ShaderClient.V26_3, build, legacy)
        val vertex = shaders.getValue(ShaderType.TEXT_VERTEX)
        val fragment = shaders.getValue(ShaderType.TEXT_FRAGMENT)
        for (type in ShaderType.entries) {
            val stage = if (type == ShaderType.TEXT_VERTEX) "vertex" else "fragment"
            for (lines in Fixtures.tunacan.getValue(stage).values) assertContains(shaders.getValue(type), lines.joinToString("\n"))
        }
        // No pre-2.0 workarounds: no position rewrite through inverse matrices, no negative fog distances.
        for (gone in listOf("MM_HOST_GLYPH", "inverse(", "1.0e6")) assertFalse(gone in vertex.substringAfter("#include <dongwon_minimap:vsh_core.glsl>"), gone)
        assertContains(vertex, "if (glyphOwner == 0 && glyph_claim_1()) glyphOwner = 1;")
        assertContains(fragment, "    if (glyphOwner == 1) return color;")
        // Globals and Sampler0 for the minimap are guarded to world variants; GUI keeps only Glyph's own include.
        val lines = vertex.lines()
        val include = lines.lastIndexOf("#include <minecraft:globals.glsl>")
        assertEquals("#if ${TextVariant.WORLD.condition()}", lines[include - 1])
        assertEquals(2, lines.count { it == "#include <minecraft:globals.glsl>" })
        assertFalse("globals.glsl" in fragment.substringAfter("#GlyphDeclarations").substringBefore("void main"))
        // Legacy clients are untouched: the extension targets 26.3 only.
        assertTrue(build(ShaderClient.V26_2, legacy, Fixtures.minimapExtension).plan.extensions.isEmpty())
    }

    @Test fun `legacy snippets Glyph cannot see keep the FULL environment`() {
        val legacy = legacyOf(Fixtures.minimap)
        val build = build(ShaderClient.V26_3, legacy, includes = ShaderIncludeSource.NONE)
        assertEquals(setOf("dongwon_minimap:vsh_defs.glsl", "dongwon_minimap:vsh_main.glsl"), build.legacy.getValue(ShaderType.TEXT_VERTEX).unresolved)
        assertTrue(build.fullEnvironment.getValue(ShaderType.TEXT_VERTEX))
        val usesGameTime = legacyOf(mapOf("vertex" to mapOf("GenerateOtherMainMethod" to listOf("vertexColor.a *= fract(GameTime);"))))
        assertTrue(build(ShaderClient.V26_3, usesGameTime).fullEnvironment.getValue(ShaderType.TEXT_VERTEX))
        val usesStaticScale = legacyOf(mapOf("vertex" to mapOf("GenerateOtherMainMethod" to listOf("pos.xy *= uiScreen;"))))
        assertTrue(build(ShaderClient.V26_3, usesStaticScale).fullEnvironment.getValue(ShaderType.TEXT_VERTEX))
        assertTrue(build(ShaderClient.V26_3, legacy, forceFull = true, includes = Fixtures.minimapPack).fullEnvironment.getValue(ShaderType.TEXT_VERTEX))
    }

    @Test fun `a world-only structured extension adds Globals to world variants only`() {
        val legacy = legacyOf()
        val ext = ShaderExtension.builder(Key.key("probe:world")).symbolPrefixes("pw")
            .clients(ShaderClient.V26_3).variants(TextVariant.WORLD)
            .requires(ShaderRequirement.VERTEX_GLOBALS, ShaderRequirement.VERTEX_SAMPLER0)
            .varying(ShaderVarying("pwData", GlslType.IVEC4, Interpolation.FLAT, ShaderVarying.AUTO))
            .marker(MarkerClaim.textureSignature(1, 2, 3)).fog(FogPolicy.EXEMPT_CLAIMED)
            .stage(ShaderStage.VERTEX_CLAIM, ShaderSource.inline("    return texelFetch(Sampler0, ivec2(0), 0).rgb == vec3(1.0, 2.0, 3.0) / 255.0;"))
            .stage(ShaderStage.VERTEX_TRANSFORM, ShaderSource.inline("    pwData = ivec4(int(GameTime * 1000.0));"))
            .stage(ShaderStage.FRAGMENT_SHADE, ShaderSource.inline("    return vec4(color.rgb, float(pwData.x & 1));"))
            .build()
        val build = build(ShaderClient.V26_3, legacy, ext)
        assertEquals(listOf("probe:world"), build.plan.extensions.map { it.extension.key().asString() })
        assertFalse(build.fullEnvironment.getValue(ShaderType.TEXT_VERTEX), "structured extensions never select FULL")
        val vertex = compose("structured-world", ShaderClient.V26_3, build, legacy).getValue(ShaderType.TEXT_VERTEX).lines()
        // The first include is Glyph's own (feature-gated); the compositor's follows, guarded to WORLD only.
        val include = vertex.lastIndexOf("#include <minecraft:globals.glsl>")
        assertEquals("#if ${TextVariant.WORLD.condition()}", vertex[include - 1])
        assertEquals(2, vertex.count { it == "#include <minecraft:globals.glsl>" })
        assertContains(vertex, "#define GLYPH_SHADER_PROPERTIES 0")
        // EXEMPT_CLAIMED skips fog in calculateFinalColor, after OIT handling and before apply_fog.
        val fragment = compose("structured-world", ShaderClient.V26_3, build, legacy).getValue(ShaderType.TEXT_FRAGMENT).lines()
        val skip = fragment.indexOf("    if (glyphOwner == 1) return color;")
        assertTrue(skip > fragment.indexOfFirst { "sampleColorForAccumulation(color)" in it }, "skip after OIT handling")
        assertTrue(skip < fragment.indexOfFirst { "color = apply_fog(" in it }, "skip before fog")
        // Not on legacy clients: the extension targets 26.3 only.
        assertTrue(build(ShaderClient.V26_1, legacy, ext).plan.extensions.isEmpty())
    }

    @Test fun `structured and legacy consumers compose together without location clashes`() {
        val legacy = legacyOf(Fixtures.tunacan, Fixtures.minimap)
        val ext = extension("probe:both", "pb") {
            clients(ShaderClient.V26_3)
            varying(ShaderVarying("pbA", GlslType.VEC4, Interpolation.SMOOTH, ShaderVarying.AUTO))
        }
        val build = build(ShaderClient.V26_3, legacy, ext)
        val planned = build.plan.extensions.single()
        val used = planned.varyings.map { it.location } + build.plan.ownerLocation!!
        assertEquals(listOf(14, 15), used.sorted())
        compose("structured-legacy", ShaderClient.V26_3, build, legacy)
    }

    @Test fun `customised templates without anchors skip structured extensions but keep legacy snippets`() {
        val profile = ShaderProfile.of(ShaderClient.V26_3)
        val old = mapOf(
            ShaderType.TEXT_VERTEX to Fixtures.lines("fixtures/shader/26.3/text-v5.vsh"),
            ShaderType.TEXT_FRAGMENT to Fixtures.lines("fixtures/shader/26.3/text-v5.fsh"))
        val legacy = legacyOf(Fixtures.tunacan)
        val build = TextShaderBuild.prepare(profile, old, legacy, builtins, ShaderExtensionRegistry.order(listOf(extension())), ShaderIncludeSource.NONE)
        assertTrue(build.plan.extensions.isEmpty())
        assertContains(build.plan.diagnostics.single().message, "#GlyphDeclarations")
        val vertex = ShaderComposer.compose(old.getValue(ShaderType.TEXT_VERTEX), ShaderType.TEXT_VERTEX, build.plan, emptyMap(), { legacy(ShaderType.TEXT_VERTEX, it) }).text
        assertContains(vertex, Fixtures.tunacan.getValue("vertex").getValue("GenerateOtherMainMethod").joinToString("\n"))
    }

    @Test fun `a customised fragment template without the fog anchor reports that fog exemption has no effect`() {
        val profile = ShaderProfile.of(ShaderClient.V26_3)
        val custom = templates(ShaderClient.V26_3).mapValues { (_, lines) -> lines.filterNot { "#GlyphFragmentFog" in it } }
        val exempt = extension { fog(FogPolicy.EXEMPT_CLAIMED) }
        val build = TextShaderBuild.prepare(profile, custom, legacyOf(), builtins, ShaderExtensionRegistry.order(listOf(exempt)), ShaderIncludeSource.NONE)
        assertEquals(listOf("test:ext"), build.plan.extensions.map { it.extension.key().asString() })
        assertContains(build.plan.diagnostics.single().message, "#GlyphFragmentFog")
        val plain = TextShaderBuild.prepare(profile, custom, legacyOf(), builtins, ShaderExtensionRegistry.order(listOf(extension())), ShaderIncludeSource.NONE)
        assertTrue(plain.plan.diagnostics.isEmpty())
    }
}
