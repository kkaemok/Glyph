package online.libang.glyph.minimap

import kr.toxicity.hud.api.yaml.YamlElement
import kr.toxicity.hud.api.yaml.YamlObject
import java.io.File
import java.util.Locale

/**
 * Looks up a dotted path one section at a time. [YamlObject.get] with a dotted path falls back to keys of the outer
 * section when an inner section is missing (`player-marker.size` would read `size`), which this avoids.
 */
internal fun YamlObject.at(path: String): YamlElement? {
    var section: YamlObject = this
    val parts = path.split('.')
    for ((i, part) in parts.withIndex()) {
        val element = section[part] ?: return null
        if (i == parts.lastIndex) return element
        section = runCatching { element.asObject() }.getOrNull() ?: return null
    }
    return null
}

enum class PlayerMarkerStyle(val code: Int) { NONE(0), ARROW(1), DOT(2) }

enum class MinimapShape(val code: Int) { SQUARE(0), CIRCLE(1) }

/** Screen corner the minimap is measured from. Bit 0: left edge, bit 1: bottom edge (the shader's MM_ANCHOR). */
enum class MinimapAnchor(val code: Int) { TOP_RIGHT(0), TOP_LEFT(1), BOTTOM_RIGHT(2), BOTTOM_LEFT(3) }

/** RGB colour parsed from '#RRGGBB'. */
@JvmInline
value class Rgb(val value: Int) {
    val r get() = (value shr 16) and 255
    val g get() = (value shr 8) and 255
    val b get() = value and 255
    fun glsl() = "vec3(%.4f, %.4f, %.4f)".format(Locale.ROOT, r / 255.0, g / 255.0, b / 255.0)

    companion object {
        fun parse(s: String?): Rgb? {
            val t = s?.trim()?.removePrefix("#") ?: return null
            return t.toIntOrNull(16)?.takeIf { t.length == 6 }?.let(::Rgb)
        }
    }
}

/** Shader-side appearance of one definition; written to the generated include `minimap/layout.glsl`. */
data class MinimapLayout(
    val size: Double = 0.26,
    val anchor: MinimapAnchor = MinimapAnchor.TOP_RIGHT,
    val marginX: Double = 0.025,
    val marginY: Double = 0.025,
    val shape: MinimapShape = MinimapShape.SQUARE,
    val radiusCells: Int = 44,
    val borderPx: Int = 2,
    val borderColor: Rgb = Rgb(0x0D0D10),
    val backgroundColor: Rgb = Rgb(0x1A1A1F),
    val unloadedColor: Rgb = Rgb(0x292930),
    val markerSize: Double = 0.08,
    val playerStyle: PlayerMarkerStyle = PlayerMarkerStyle.ARROW,
    val playerColor: Rgb = Rgb(0xFFFFFF),
    val playerOutline: Rgb = Rgb(0x000000),
    val playerSize: Double = 0.07,
)

/**
 * A configured minimap from the `minimaps` folder, like a compass definition. [index] is assigned per pack build
 * (0 until [MapCodec.MAX_DEFINITIONS]) and travels in the map header and the marker sprites, so the shader knows
 * which layout to draw. [markers] is the 128x128 marker sheet, or null for the built-in one.
 */
data class MinimapDefinition(
    val name: String,
    val index: Int,
    val layout: MinimapLayout,
    val markers: File?,
    val default: Boolean,
) {
    companion object {
        private val NAME = Regex("[a-z0-9_.-]+")

        /**
         * Reads one definition. Out-of-range numbers are clamped and unknown values replaced by defaults; each such
         * correction is reported through [warn]. [assets] resolves the `markers` image like compass images.
         */
        fun parse(name: String, index: Int, section: YamlObject, assets: File?, warn: (String) -> Unit): MinimapDefinition {
            require(NAME.matches(name)) { "minimap names may use a-z, 0-9, '_', '-' and '.' only: $name" }
            val base = MinimapLayout()
            fun d(path: String, def: Double, min: Double, max: Double): Double {
                val v = section.at(path)?.asDouble() ?: return def
                if (v < min || v > max) { warn("$name: $path=$v outside [$min, $max]; clamped"); return v.coerceIn(min, max) }
                return v
            }
            fun i(path: String, def: Int, min: Int, max: Int): Int {
                val v = section.at(path)?.asInt() ?: return def
                if (v < min || v > max) { warn("$name: $path=$v outside [$min, $max]; clamped"); return v.coerceIn(min, max) }
                return v
            }
            fun c(path: String, def: Rgb): Rgb {
                val raw = section.at(path)?.asString() ?: return def
                return Rgb.parse(raw) ?: run { warn("$name: $path='$raw' is not #RRGGBB; using default"); def }
            }
            fun <E : Enum<E>> e(path: String, def: E, values: Array<E>): E {
                val raw = section.at(path)?.asString() ?: return def
                return values.firstOrNull { it.name.equals(raw.replace('-', '_'), true) }
                    ?: run { warn("$name: $path=$raw unknown; using ${def.name.lowercase().replace('_', '-')}"); def }
            }
            val layout = MinimapLayout(
                size = d("size", base.size, 0.05, 0.9),
                anchor = e("position.anchor", base.anchor, MinimapAnchor.entries.toTypedArray()),
                marginX = d("position.margin-x", base.marginX, 0.0, 0.5),
                marginY = d("position.margin-y", base.marginY, 0.0, 0.5),
                shape = e("shape", base.shape, MinimapShape.entries.toTypedArray()),
                radiusCells = i("radius-cells", base.radiusCells, 8, 63),
                borderPx = i("border.width-px", base.borderPx, 0, 16),
                borderColor = c("border.color", base.borderColor),
                backgroundColor = c("background-color", base.backgroundColor),
                unloadedColor = c("unloaded-color", base.unloadedColor),
                markerSize = d("marker-size", base.markerSize, 0.02, 0.3),
                playerStyle = e("player-marker.style", base.playerStyle, PlayerMarkerStyle.entries.toTypedArray()),
                playerColor = c("player-marker.color", base.playerColor),
                playerOutline = c("player-marker.outline-color", base.playerOutline),
                playerSize = d("player-marker.size", base.playerSize, 0.02, 0.3),
            )
            val markers = section.at("markers")?.asString()?.let { path ->
                val file = assets?.let { File(it, path.replace('/', File.separatorChar)) }
                if (file == null || !file.isFile) { warn("$name: marker image '$path' not found in assets; using the built-in markers"); null } else file
            }
            return MinimapDefinition(name, index, layout, markers, section.getAsBoolean("default", false))
        }
    }
}
