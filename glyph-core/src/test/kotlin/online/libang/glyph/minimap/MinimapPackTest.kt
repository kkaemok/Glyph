package online.libang.glyph.minimap

import com.google.gson.JsonParser
import kr.toxicity.hud.api.manager.ShaderManager.ShaderType
import online.libang.glyph.api.shader.ShaderClient
import online.libang.glyph.shader.compose.PackIncludeSource
import online.libang.glyph.shader.compose.ShaderComposer
import online.libang.glyph.shader.compose.ShaderDiagnostic
import online.libang.glyph.shader.compose.ShaderExtensionRegistry
import online.libang.glyph.shader.compose.ShaderProfile
import online.libang.glyph.shader.compose.TextShaderBuild
import online.libang.glyph.util.toYaml
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.*

/**
 * The built-in minimap's pack files and shader extension, composed with Glyph's real 26.3 templates and TunaCan's
 * legacy snippets. The composed shaders and the overlay go to build/composed-shaders and build/minimap-pack for the
 * offline ShaderC check (tools/shaders/ReflectVariants.java).
 */
class MinimapPackTest {
    private fun resource(path: String): ByteArray? = javaClass.getResourceAsStream("/$path")?.use { it.readAllBytes() }
    private fun lines(path: String) = resource(path)!!.toString(Charsets.UTF_8).lines()

    private fun definition(name: String, index: Int, yaml: String = "{}"): MinimapDefinition {
        val warnings = ArrayList<String>()
        return MinimapDefinition.parse(name, index, yaml.byteInputStream().toYaml(), null) { warnings += it }
            .also { assertEquals(emptyList(), warnings, "warnings of $name") }
    }

    private val single = listOf(definition("default_minimap", 0))
    private val several = listOf(
        definition("compact", 0, "{size: 0.18, shape: circle, position: {anchor: bottom-left, margin-x: 0.01, margin-y: 0.04}, player-marker: {style: dot}}"),
        definition("default_minimap", 1),
        definition("large", 2, "{size: 0.4, radius-cells: 63, border: {width-px: 0}, player-marker: {style: none, color: '#FF0000'}}"),
    )

    @Test fun `the default definition file parses without warnings and matches the built-in layout`() {
        val yaml = resource("default/minimaps/default_minimap.yml")!!.inputStream().toYaml()
        val section = yaml["default_minimap"]!!.asObject()
        val d = MinimapDefinition.parse("default_minimap", 0, section, null) { fail("warning: $it") }
        assertEquals(MinimapLayout(), d.layout)
        assertTrue(d.default)
    }

    @Test fun `minimap yml defaults to disabled and parses without warnings`() {
        val s = MinimapSettings.parse(resource("minimap.yml")!!.inputStream().toYaml()) { fail("warning: $it") }
        assertFalse(s.enabled)
        assertEquals(PackWait.GLYPH, s.waitForPack)
        assertEquals(MinimapSettings.DISABLED, s)
    }

    @Test fun `out of range values are clamped and unknown values reported`() {
        val warnings = ArrayList<String>()
        val d = MinimapDefinition.parse("x", 0, "{size: 2.0, radius-cells: 3, shape: hexagon, border: {color: red}, position: {anchor: middle}}"
            .byteInputStream().toYaml(), null) { warnings += it }
        assertEquals(0.9, d.layout.size)
        assertEquals(8, d.layout.radiusCells)
        assertEquals(MinimapShape.SQUARE, d.layout.shape)
        assertEquals(MinimapAnchor.TOP_RIGHT, d.layout.anchor)
        assertEquals(5, warnings.size, warnings.joinToString("\n"))
        assertFailsWith<IllegalArgumentException> { MinimapDefinition.parse("Bad Name", 0, "{}".byteInputStream().toYaml(), null) {} }
    }

    @Test fun `layout arrays hold one entry per definition in index order`() {
        val glsl = MinimapPack.layoutGlsl(several)
        assertContains(glsl, "#define MM_DEFS 3")
        assertContains(glsl, "const float MM_SIZE_FRAC[MM_DEFS] = float[](0.1800, 0.2600, 0.4000);")
        assertContains(glsl, "const int MM_ANCHOR[MM_DEFS] = int[](3, 0, 0);")
        assertContains(glsl, "const int MM_SHAPE[MM_DEFS] = int[](1, 0, 0);")
        assertContains(glsl, "const float MM_RADIUS[MM_DEFS] = float[](44.0, 44.0, 63.0);")
        assertContains(glsl, "const int MM_PLAYER_STYLE[MM_DEFS] = int[](2, 1, 0);")
        assertContains(glsl, "vec3(1.0000, 0.0000, 0.0000)")
    }

    @Test fun `marker sheets carry the definition index next to the rotation bit`() {
        val art = ImageIO.read(resource(MinimapPack.DEFAULT_MARKERS)!!.inputStream())
        val img = MinimapPack.stampMarkers(art, 5)
        for (icon in 0 until 8) for (v in 0 until 8) {
            val data = img.getRGB(v * 16 + 1, icon * 16)
            assertEquals(icon, (data shr 16) and 255)
            assertEquals(v / 2, (data shr 8) and 255)
            assertEquals((v % 2) or (5 shl 1), data and 255)
            assertEquals(0xFFE911C9.toInt(), img.getRGB(v * 16, icon * 16))
            assertEquals(0xFFE911C9.toInt(), img.getRGB(v * 16 + 15, icon * 16))
        }
        assertEquals(art.getRGB(20, 40), img.getRGB(20, 40), "art below the data row is kept")
        assertFailsWith<IllegalArgumentException> { MinimapPack.stampMarkers(BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB), 0) }
    }

    @Test fun `the font maps each definition's code points to its own sheet`() {
        val json = JsonParser.parseString(MinimapPack.fontJson("glyph", 3).toString(Charsets.UTF_8)).asJsonObject
        val providers = json.getAsJsonArray("providers")
        assertEquals(3, providers.size())
        for (d in 0 until 3) {
            val p = providers[d].asJsonObject
            assertEquals("glyph:minimap/markers_$d.png", p["file"].asString)
            val rows = p.getAsJsonArray("chars").map { it.asString }
            for (icon in 0 until 8) for (v in 0 until 8)
                assertEquals(MapCodec.markerChar(icon, v / 2, v % 2 == 1, d), rows[icon][v])
        }
    }

    @Test fun `pack files live in the 26_3 overlay and the configured namespace`() {
        val files = MinimapPack.files("hudns", several, ::resource)
        assertEquals(setOf(
            "glyph_26_3/assets/hudns/shaders/include/minimap/config.glsl",
            "glyph_26_3/assets/hudns/shaders/include/minimap/palette.glsl",
            "glyph_26_3/assets/hudns/shaders/include/minimap/vsh_core.glsl",
            "glyph_26_3/assets/hudns/shaders/include/minimap/fsh_core.glsl",
            "glyph_26_3/assets/hudns/shaders/include/minimap/layout.glsl",
            "assets/hudns/textures/minimap/markers_0.png",
            "assets/hudns/textures/minimap/markers_1.png",
            "assets/hudns/textures/minimap/markers_2.png",
            "assets/hudns/font/minimap_markers.json",
        ), files.keys)
        for ((path, bytes) in files) if (path.endsWith(".glsl")) {
            val text = bytes.toString(Charsets.UTF_8)
            assertFalse("<NS:" in text, path)
            Regex("#include <([^>]+)>").findAll(text).forEach { assertTrue(it.groupValues[1].startsWith("hudns:minimap/"), it.value) }
        }
        assertFailsWith<IllegalArgumentException> { MinimapPack.files("glyph", emptyList(), ::resource) }
        assertFailsWith<IllegalArgumentException> { MinimapPack.files("glyph", listOf(definition("a", 1)), ::resource) }
    }

    @Test fun `the extension composes with TunaCan's legacy snippets on 26_3 only`() {
        val tunacan = mapOf(
            ShaderType.TEXT_VERTEX to mapOf(
                "GenerateOtherDefinedMethod" to lines("fixtures/consumers/tunacan/vertex-defined.glsl"),
                "GenerateOtherMainMethod" to lines("fixtures/consumers/tunacan/vertex-main.glsl")),
            ShaderType.TEXT_FRAGMENT to mapOf(
                "GenerateOtherDefinedMethod" to lines("fixtures/consumers/tunacan/fragment-defined.glsl"),
                "GenerateOtherMainMethod" to lines("fixtures/consumers/tunacan/fragment-main.glsl")),
        )
        val legacy: (ShaderType, String) -> List<String>? = { type, tag -> tunacan.getValue(type)[tag] }
        for ((name, definitions) in listOf("glyph-minimap" to single, "glyph-minimap-3defs" to several)) {
            val files = MinimapPack.files("glyph", definitions, ::resource)
            val includes = PackIncludeSource.ofFiles(files.map { (path, bytes) -> path to { bytes } })
            val ordered = ShaderExtensionRegistry.order(listOf(MinimapPack.extension("glyph")))
            fun prepare(client: ShaderClient) = TextShaderBuild.prepare(ShaderProfile.of(client), templates(client), legacy,
                setOf("CreateConstant", "CreateLayout"), ordered, includes, false)
            val build = prepare(ShaderClient.V26_3)
            assertEquals(emptyList(), build.plan.diagnostics.filter { it.level != ShaderDiagnostic.Level.INFO }, "diagnostics")
            assertEquals(listOf(4, 5, 6, 7, 8), build.plan.extensions.single().varyings.map { it.location })
            assertTrue(prepare(ShaderClient.V26_2).plan.extensions.isEmpty())
            val out = File("build/composed-shaders/tunacan-$name/V26_3").apply { mkdirs() }
            for (type in ShaderType.entries) {
                val constants = mapOf("HEIGHT_BIT" to "12", "MAX_BIT" to "8", "ADD_OFFSET" to "0", "DEFAULT_OFFSET" to "10",
                    "LAYOUT_COUNT" to "1", "SHADER_VERSION" to "4", "GLYPH_SHADER_PROPERTIES" to "0", "GLYPH_STATIC_SCALE" to "0")
                val text = ShaderComposer.compose(templates(ShaderClient.V26_3).getValue(type), type, build.plan, mapOf(
                    "CreateConstant" to { constants.map { "#define ${it.key} ${it.value}" } },
                    "CreateLayout" to { listOf("case 1:", "    break;") },
                ), { legacy(type, it) }).text
                for (lines in tunacan.getValue(type).values) assertContains(text, lines.joinToString("\n"))
                File(out, type.fileName).writeText(text)
            }
            // The overlay the client would load, for the offline compile check.
            val pack = File("build/minimap-pack/$name").apply { deleteRecursively(); mkdirs() }
            for ((path, bytes) in files) if (path.startsWith("glyph_26_3/")) File(pack, path).apply { parentFile.mkdirs() }.writeBytes(bytes)
        }
    }

    private fun templates(client: ShaderClient) = ShaderType.entries.associateWith {
        lines(if (client == ShaderClient.V26_3) "shader/26.3/${it.fileName}" else it.fileName)
    }
}
