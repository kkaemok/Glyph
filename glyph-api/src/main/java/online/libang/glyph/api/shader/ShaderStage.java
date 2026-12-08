package online.libang.glyph.api.shader;

/**
 * Insertion points of a structured extension. Every stage is optional; a claim needs at least one of
 * {@link #VERTEX_TRANSFORM}, {@link #FRAGMENT_SHADE} or {@link FogPolicy#EXEMPT_CLAIMED}, and those need a claim.
 */
public enum ShaderStage {
    /** File-scope vertex declarations (functions, constants). Symbols must use the extension's prefix. */
    VERTEX_DECLARATIONS(true),
    /**
     * Body of {@code bool claim()}: return {@code true} to own the current vertex. Claims run after Glyph's own HUD
     * processing, in extension order; the first claim wins. Vertex inputs and uniforms are readable.
     */
    VERTEX_CLAIM(true),
    /**
     * Body of {@code void transform(vec3 pos)}, run only for claimed vertices at the end of {@code main}, after
     * {@code vertexColor}, {@code texCoord0} and {@code gl_Position} are written. It may overwrite any output.
     */
    VERTEX_TRANSFORM(true),
    /** File-scope fragment declarations. Symbols must use the extension's prefix. */
    FRAGMENT_DECLARATIONS(false),
    /**
     * Body of {@code vec4 shade(vec4 color)}, run only for fragments of claimed vertices, before Glyph's discard,
     * fog and order-independent-transparency handling. It must return the new colour.
     */
    FRAGMENT_SHADE(false);

    private final boolean vertex;

    ShaderStage(boolean vertex) {
        this.vertex = vertex;
    }

    /** @return whether this stage is inserted into the vertex shader */
    public boolean vertex() {
        return vertex;
    }
}
