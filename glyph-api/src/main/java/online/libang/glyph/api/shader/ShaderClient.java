package online.libang.glyph.api.shader;

/** Client shader generations for which Glyph emits a core text shader overlay. */
public enum ShaderClient {
    /** Minecraft 26.1 clients: OpenGL-compiled, {@code #moj_import}, name-bound varyings. */
    V26_1,
    /** Minecraft 26.2 clients: OpenGL-compiled, {@code #moj_import}, name-bound varyings. */
    V26_2,
    /** Minecraft 26.3 clients: ShaderC-compiled on both backends, {@code #include}, explicit locations. */
    V26_3
}
