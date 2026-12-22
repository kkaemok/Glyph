package online.libang.glyph.minimap

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import net.kyori.adventure.key.Key
import online.libang.glyph.api.shader.FogPolicy
import online.libang.glyph.api.shader.GlslType
import online.libang.glyph.api.shader.Interpolation
import online.libang.glyph.api.shader.MarkerClaim
import online.libang.glyph.api.shader.ShaderExtension
import online.libang.glyph.api.shader.ShaderRequirement
import online.libang.glyph.api.shader.ShaderSource
import online.libang.glyph.api.shader.ShaderStage
import online.libang.glyph.api.shader.ShaderVarying
import online.libang.glyph.api.shader.TextVariant
import online.libang.glyph.pack.PackOverlay
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.Locale
import javax.imageio.ImageIO

/**
 * The minimap's resource pack files and shader extension, generated from its definitions. Pure functions of their
 * arguments (jar resources are read through a function), so the output is unit-tested without a server.
 */
object MinimapPack {
    /** Pack task owner of every minimap file; nothing else may write them. */
    const val ORIGIN = "glyph:minimap"
    val EXTENSION_KEY: Key = Key.key("glyph", "minimap")
    /** The standalone DongwonMinimap plugin's extension: both draw the same carriers, so only one may run. */
    val STANDALONE_KEY: Key = Key.key("dongwon_minimap", "minimap")
    private val overlays = PackOverlay.entries
    val INCLUDES = listOf("config.glsl", "palette.glsl", "vsh_core.glsl", "fsh_core.glsl")
    const val FONT = "minimap_markers"
    /** Marker art bundled with Glyph; also copied to `assets/minimap/markers.png` on first run. */
    const val DEFAULT_MARKERS = "default/assets/minimap/markers.png"
    val MAGIC = intArrayOf(233, 17, 201)

    fun fontKey(namespace: String): Key = Key.key(namespace, FONT)

    private fun includePath(overlay: PackOverlay, namespace: String, name: String) =
        "${overlay.overlayName}/assets/$namespace/shaders/include/minimap/$name"

    /**
     * Every file of the minimap by pack path: shader includes in each targeted overlay, the per-definition layout
     * table, one stamped marker sheet per definition and the marker font. [resource] reads a jar resource;
     * [markers] reads a definition's own marker image.
     */
    fun files(
        namespace: String,
        definitions: List<MinimapDefinition>,
        resource: (String) -> ByteArray?,
        markers: (MinimapDefinition) -> BufferedImage? = { d -> d.markers?.let(ImageIO::read) },
    ): Map<String, ByteArray> {
        require(definitions.isNotEmpty() && definitions.size <= MapCodec.MAX_DEFINITIONS) {
            "1 to ${MapCodec.MAX_DEFINITIONS} minimap definitions are supported, got ${definitions.size}"
        }
        require(definitions.withIndex().all { (i, d) -> d.index == i }) { "definition indices must be 0 until ${definitions.size}" }
        val out = LinkedHashMap<String, ByteArray>()
        for (name in INCLUDES) {
            val text = resource("minimap/shaders/$name")?.toString(Charsets.UTF_8) ?: error("Glyph's jar has no minimap/shaders/$name")
            val source = text.replace("<NS:", "<$namespace:")
            val modern = source.toByteArray()
            // Mojang preprocesses nested imports as well as the outer declaration.
            val legacy = source.replace("#include <", "#moj_import <").toByteArray()
            for (overlay in overlays) {
                out[includePath(overlay, namespace, name)] = when (overlay) {
                    // 26.1 tests LESS_OR_EQUAL, 26.2+ use reversed depth. Keep marker offsets
                    // on the near side of the map in both conventions.
                    PackOverlay.V26_1 -> if (name == "config.glsl")
                        "#define MM_FORWARD_DEPTH\n".toByteArray() + legacy else legacy
                    PackOverlay.V26_2 -> legacy
                    else -> modern
                }
            }
        }
        val layout = layoutGlsl(definitions).toByteArray()
        for (overlay in overlays) out[includePath(overlay, namespace, "layout.glsl")] = layout
        val builtIn by lazy {
            ImageIO.read((resource(DEFAULT_MARKERS) ?: error("Glyph's jar has no $DEFAULT_MARKERS")).inputStream())
        }
        for (d in definitions) {
            val art = markers(d) ?: builtIn
            out["assets/$namespace/textures/minimap/markers_${d.index}.png"] =
                ByteArrayOutputStream().also { ImageIO.write(stampMarkers(art, d.index), "png", it) }.toByteArray()
        }
        out["assets/$namespace/font/$FONT.json"] = fontJson(namespace, definitions.size)
        return out
    }

    /** Layout constants per definition, indexed by the definition index the carriers send. */
    fun layoutGlsl(definitions: List<MinimapDefinition>): String {
        fun f(v: Double) = "%.4f".format(Locale.ROOT, v)
        fun <T> row(type: String, name: String, value: (MinimapLayout) -> T) =
            "const $type $name[MM_DEFS] = $type[](${definitions.joinToString(", ") { value(it.layout).toString() }});"
        return buildString {
            appendLine("// Glyph minimap: layout of each definition in the minimaps folder, generated by Glyph at every pack")
            appendLine("// build. Do not edit; change the definitions and run /glyph reload.")
            appendLine("// ${definitions.joinToString { "${it.index}: ${it.name}" }}")
            appendLine("#ifndef MM_LAYOUT_GUARD")
            appendLine("#define MM_LAYOUT_GUARD")
            appendLine("#define MM_DEFS ${definitions.size}")
            appendLine(row("float", "MM_SIZE_FRAC") { f(it.size) })
            appendLine(row("int", "MM_ANCHOR") { it.anchor.code })
            appendLine(row("float", "MM_MARGIN_X") { f(it.marginX) })
            appendLine(row("float", "MM_MARGIN_Y") { f(it.marginY) })
            appendLine(row("int", "MM_SHAPE") { it.shape.code })
            appendLine(row("float", "MM_RADIUS") { "${it.radiusCells}.0" })
            appendLine(row("float", "MM_BORDER_PX") { "${it.borderPx}.0" })
            appendLine(row("vec3", "MM_BORDER_RGB") { it.borderColor.glsl() })
            appendLine(row("vec3", "MM_BG_RGB") { it.backgroundColor.glsl() })
            appendLine(row("vec3", "MM_UNLOADED_RGB") { it.unloadedColor.glsl() })
            appendLine(row("float", "MM_MARKER_FRAC") { f(it.markerSize) })
            appendLine(row("int", "MM_PLAYER_STYLE") { it.playerStyle.code })
            appendLine(row("vec3", "MM_PLAYER_RGB") { it.playerColor.glsl() })
            appendLine(row("vec3", "MM_PLAYER_OUTLINE_RGB") { it.playerOutline.glsl() })
            appendLine(row("float", "MM_PLAYER_FRAC") { f(it.playerSize) })
            appendLine("#endif")
        }
    }

    /**
     * Row 0 of every 16x16 sprite is data the shader reads: magic at (0,0) and (15,0) - the latter also makes the
     * font measure every glyph as 16 px wide - and (icon, scaleExp, rotate | definition << 1) at (1,0). The rest of
     * row 0 is cleared. Art in rows 1..15 is kept.
     */
    fun stampMarkers(src: BufferedImage, definition: Int): BufferedImage {
        require(src.width == 128 && src.height == 128) { "marker images must be 128x128, got ${src.width}x${src.height}" }
        require(definition in 0 until MapCodec.MAX_DEFINITIONS) { "definition index $definition" }
        val img = BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until 128) for (x in 0 until 128) img.setRGB(x, y, src.getRGB(x, y))
        val magic = (0xFF shl 24) or (MAGIC[0] shl 16) or (MAGIC[1] shl 8) or MAGIC[2]
        for (icon in 0 until 8) for (v in 0 until 8) {
            val ox = v * 16
            val oy = icon * 16
            for (x in 0 until 16) img.setRGB(ox + x, oy, 0)
            img.setRGB(ox, oy, magic)
            img.setRGB(ox + 1, oy, (0xFF shl 24) or (icon shl 16) or ((v / 2) shl 8) or ((v % 2) or (definition shl 1)))
            img.setRGB(ox + 15, oy, magic)
        }
        return img
    }

    /** One bitmap provider per definition, each covering its 64 code points from [MapCodec.markerChar]. */
    fun fontJson(namespace: String, count: Int): ByteArray {
        val providers = JsonArray()
        for (d in 0 until count) {
            val chars = JsonArray()
            for (row in 0 until 8) chars.add(String(CharArray(8) { MapCodec.markerChar(row, 0, false, d) + it }))
            providers.add(JsonObject().apply {
                addProperty("type", "bitmap")
                addProperty("file", "$namespace:minimap/markers_$d.png")
                addProperty("ascent", 8)
                addProperty("height", 16)
                add("chars", chars)
            })
        }
        return JsonObject().apply { add("providers", providers) }.toString().toByteArray()
    }

    /**
     * The minimap's structured shader extension. World variants only: the minimap never draws in GUI or
     * see-through text, so neither receives Globals or Sampler0 in the vertex shader. The varyings keep locations
     * 4..8 of the shader contract. Fog is skipped for claimed fragments; vanilla underwater darkening is unchanged.
     */
    fun extension(namespace: String): ShaderExtension = ShaderExtension.builder(EXTENSION_KEY)
        .symbolPrefixes("mm")
        .clients(*overlays.map { it.client }.toTypedArray())
        .variants(TextVariant.WORLD)
        .requires(ShaderRequirement.VERTEX_GLOBALS, ShaderRequirement.VERTEX_SAMPLER0)
        .varying(ShaderVarying("mmA", GlslType.IVEC4, Interpolation.FLAT, 4))
        .varying(ShaderVarying("mmB", GlslType.IVEC4, Interpolation.FLAT, 5))
        .varying(ShaderVarying("mmLocal", GlslType.VEC2, Interpolation.SMOOTH, 6))
        .varying(ShaderVarying("mmCam", GlslType.VEC4, Interpolation.FLAT, 7))
        .varying(ShaderVarying("mmBasis", GlslType.VEC4, Interpolation.FLAT, 8))
        .marker(MarkerClaim.textureSignature(MAGIC[0], MAGIC[1], MAGIC[2])) // marker sprite signature texel
        .marker(MarkerClaim.textureSignature(0, 217, 58))                   // map header digit A at texel (0, 0)
        .fog(FogPolicy.EXEMPT_CLAIMED)
        .stage(ShaderStage.VERTEX_DECLARATIONS, ShaderSource.include("$namespace:minimap/vsh_core.glsl"))
        .stage(ShaderStage.VERTEX_CLAIM, ShaderSource.inline("    return mm_detect();"))
        .stage(ShaderStage.VERTEX_TRANSFORM, ShaderSource.inline(
            "    gl_Position = mm_place();",
            "    texCoord0 = UV0;",
            "    vertexColor = vec4(1.0);"))
        .stage(ShaderStage.FRAGMENT_DECLARATIONS, ShaderSource.include("$namespace:minimap/fsh_core.glsl"))
        .stage(ShaderStage.FRAGMENT_SHADE, ShaderSource.inline("    return mm_shade(color);"))
        .build()
}
