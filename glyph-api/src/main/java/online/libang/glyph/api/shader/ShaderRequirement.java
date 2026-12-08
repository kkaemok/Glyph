package online.libang.glyph.api.shader;

/**
 * Shader resources an extension needs beyond the vanilla text shader. The compositor declares each once, guarded
 * by the extension's variants, so unrelated variants keep their minimal uniform set (on 26.3 a declared uniform
 * block must be bound by every pass that draws the variant, even if unused).
 */
public enum ShaderRequirement {
    /** {@code Globals} (GameTime, ScreenSize, camera position, ...) in the vertex shader. */
    VERTEX_GLOBALS,
    /** {@code Globals} in the fragment shader. */
    FRAGMENT_GLOBALS,
    /** {@code uniform sampler2D Sampler0} in the vertex shader, guarded by {@code DW_SAMPLER0_DECLARED}. */
    VERTEX_SAMPLER0
}
