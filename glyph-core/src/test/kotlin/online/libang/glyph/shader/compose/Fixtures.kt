package online.libang.glyph.shader.compose

import net.kyori.adventure.key.Key
import online.libang.glyph.api.shader.*
import java.io.File

internal object Fixtures {
    fun resource(path: String): String = requireNotNull(javaClass.getResourceAsStream("/$path")) { "missing $path" }
        .use { it.readAllBytes().toString(Charsets.UTF_8) }

    fun lines(path: String) = resource(path).lines()

    fun file(path: String) = File(requireNotNull(javaClass.getResource("/$path")) { "missing $path" }.toURI())

    /** A minimal valid claiming extension; [configure] adjusts it. */
    fun extension(
        key: String = "test:ext",
        prefix: String = "tx",
        configure: ShaderExtension.Builder.() -> Unit = {},
    ): ShaderExtension = ShaderExtension.builder(Key.key(key)).symbolPrefixes(prefix)
        .marker(key.hashCode().let { MarkerClaim.textureSignature(it and 255, (it shr 8) and 255, (it shr 16) and 255) })
        .stage(ShaderStage.VERTEX_CLAIM, ShaderSource.inline("    return Color.r == 1.0 / 255.0;"))
        .stage(ShaderStage.VERTEX_TRANSFORM, ShaderSource.inline("    gl_Position.z = 0.0;"))
        .apply(configure).build()

    // TunaCan registers each resource's lines at both tags, for vertex and fragment.
    val tunacan: Map<String, Map<String, List<String>>> = mapOf(
        "vertex" to mapOf(
            "GenerateOtherDefinedMethod" to lines("fixtures/consumers/tunacan/vertex-defined.glsl"),
            "GenerateOtherMainMethod" to lines("fixtures/consumers/tunacan/vertex-main.glsl")),
        "fragment" to mapOf(
            "GenerateOtherDefinedMethod" to lines("fixtures/consumers/tunacan/fragment-defined.glsl"),
            "GenerateOtherMainMethod" to lines("fixtures/consumers/tunacan/fragment-main.glsl")),
    )

    // DongwonMinimap's GlyphHook registration lines (0.1.0).
    val minimap: Map<String, Map<String, List<String>>> = mapOf(
        "vertex" to mapOf(
            "GenerateOtherDefinedMethod" to listOf("#define MM_HOST_GLYPH", "#include <dongwon_minimap:vsh_defs.glsl>"),
            "GenerateOtherMainMethod" to listOf("#include <dongwon_minimap:vsh_main.glsl>")),
        "fragment" to mapOf(
            "GenerateOtherDefinedMethod" to listOf("#include <dongwon_minimap:fsh_defs.glsl>"),
            "GenerateOtherMainMethod" to listOf("#include <dongwon_minimap:fsh_main.glsl>")),
    )

    val minimapPack get() = PackIncludeSource(listOf(file("fixtures/consumers/dongwon_minimap/pack")))
}
