package online.libang.glyph.api.shader;

/** How world fog treats the fragments of vertices an extension claimed. */
public enum FogPolicy {
    /** Vanilla fog applies. */
    APPLY,
    /**
     * Fragments of claimed world vertices receive no fog: the fragment shader returns their colour before fog is
     * applied, after Glyph's discard and order-independent-transparency handling. Fog distances are not modified.
     */
    EXEMPT_CLAIMED
}
